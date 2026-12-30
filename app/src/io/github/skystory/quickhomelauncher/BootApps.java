package io.github.skystory.quickhomelauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * "덜 급한 앱 천천히 시작"의 앱 목록. 부팅 때 뜬 프로세스 가운데 순정 부팅 알림을 받는 앱만 모은다(그런 앱만 늦출 수 있다).
 * 늦추면 안 되는 앱은 목록에 넣지 않고, 급하지 않은 것이 분명한 앱만 알아서 고른다. 나머지는 사용자가 고른다.
 */
final class BootApps {
    /** 앱의 files 폴더에 두는 목록. 한 줄에 "패키지|부팅 뒤 초|선택"이고 선택은 1(늦춤), 0(늦추지 않음), 빈칸(고른 적 없음).
        업데이트할 때는 scripts/preserve-vehicle.sh 가 패키지 폴더로 옮겨 준다. */
    static final String FILE_NAME = "boot-apps.txt";
    private static final int BOOT_SECONDS = 180, MAX_SLOW = 20;

    /** 이 말이 패키지 이름에 있으면 늦추지 않는다: 시스템, 전화·블루투스·폰 연결, 카메라·주차, 공조·차량 제어, 내비, 업데이트, 우리 패키지 */
    private static final String[] PROTECTED = {
        "systemui", "inputmethod", "android.process", "providers", "keyguard", "launcher", "splitscreen", "userprofile",
        "phone", "incallui", "telephony", "telecom", "sms", "bluetooth", "btsettings", "btaudio", "tdmbt", "wifi", "projection", "dipo", "ipod", "iap", "voicehandler",
        "camera", "dvrs", "parking", "avm", "svm", "adas", "safety", "warning", "emergency", "ecall", "sos",
        "climate", "hvac", "hev", "vehicle", "valet", "micom", "hscan", "power", "telematics.service", "telematics.common",
        "navi", "mnsoft", "dmclient", "ota", "uagent", "update", "nemesis", "danpung", "skystory"};
    /** 부팅 직후에 늦게 떠도 되는 것이 분명한 앱 */
    private static final String[] CASUAL = {
        "weather", "sports", "news", "voicememo", "musicstreaming", "naturesound", "usbvideo", "photo", "gallery", "ebook", "game", "manual"};

    static final class App {
        final String packageName, label;
        final long startSeconds;
        final boolean slow;
        App(String packageName, String label, long startSeconds, boolean slow) {
            this.packageName = packageName; this.label = label; this.startSeconds = startSeconds; this.slow = slow;
        }
    }

    /** 목록에 있는 앱 하나 */
    static final class Known {
        long startSeconds;
        String choice;
        Known(long startSeconds, String choice) { this.startSeconds = startSeconds; this.choice = choice; }
    }

    static boolean isProtected(String packageName) { return packageName.indexOf('.') < 0 || contains(packageName, PROTECTED); }
    static boolean isCasual(String packageName) { return !isProtected(packageName) && contains(packageName, CASUAL); }

    private static boolean contains(String packageName, String[] words) {
        String name = packageName.toLowerCase(Locale.ROOT);
        for (String word : words) if (name.contains(word)) return true;
        return false;
    }

    /** 늦출 앱: 사용자가 고른 것과, 고른 적이 없으면 급하지 않은 것이 분명한 것. 이름순, 너무 많으면 앞에서부터 */
    static List<String> slow(Map<String, Known> known) {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, Known> app : known.entrySet())
            if (app.getValue().choice.equals("1") || (app.getValue().choice.isEmpty() && isCasual(app.getKey()))) names.add(app.getKey());
        Collections.sort(names);
        return names.size() > MAX_SLOW ? new ArrayList<>(names.subList(0, MAX_SLOW)) : names;
    }

    /** 보호 앱과 망가진 줄은 버린다. */
    static Map<String, Known> parse(List<String> lines) {
        Map<String, Known> known = new TreeMap<>();
        for (String line : lines) {
            String[] parts = line.split("[|]", -1);
            if (parts.length != 3 || isProtected(parts[0]) || !parts[2].matches("[01]?")) continue;
            try { known.put(parts[0], new Known(Long.parseLong(parts[1]), parts[2])); }
            catch (NumberFormatException broken) { /* 망가진 줄 */ }
        }
        return known;
    }

    static String format(Map<String, Known> known) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Known> app : known.entrySet())
            text.append(app.getKey()).append('|').append(app.getValue().startSeconds).append('|').append(app.getValue().choice).append('\n');
        return text.toString();
    }

    private static Map<String, Known> load(Context context) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        String text = PerformanceStats.read((file.exists() ? file : new File(RootCommand.PACKAGE_DIR, FILE_NAME)).getPath(), false);
        return parse(java.util.Arrays.asList(text.split("\n")));
    }

    private static boolean store(Context context, Map<String, Known> known) {
        File file = new File(context.getFilesDir(), FILE_NAME), temporary = new File(context.getFilesDir(), FILE_NAME + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(format(known).getBytes("UTF-8"));
            output.getFD().sync();
        } catch (IOException failed) {
            EventLog.error("부팅 앱 목록 저장", failed);
            return false;
        }
        return temporary.renameTo(file);
    }

    /** 설정 화면에 보일 글. 앱 이름을 쉼표로 잇는다. */
    static String summary(Context context) {
        StringBuilder names = new StringBuilder();
        for (App app : list(context)) if (app.slow) names.append(names.length() == 0 ? "" : ", ").append(app.label);
        return names.length() == 0 ? "아직 고른 앱이 없습니다." : names.toString();
    }

    /** 지금 떠 있는 프로세스에서 부팅 때 뜬 앱을 찾아 목록에 더한다. 새로 찾은 앱의 이름을 돌려준다. */
    static synchronized List<String> remember(Context context) {
        PackageManager packages = context.getPackageManager();
        Set<String> bootAware = new HashSet<>();
        for (ResolveInfo receiver : packages.queryBroadcastReceivers(new Intent(Intent.ACTION_BOOT_COMPLETED), 0))
            bootAware.add(receiver.activityInfo.packageName);

        Map<Integer, ProcessUsage.Entry> processes = new ProcessUsage(new File("/proc")).read().entries;
        Map<String, Long> started = new HashMap<>();
        List<ActivityManager.RunningAppProcessInfo> running = ((ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE)).getRunningAppProcesses();
        if (running != null) for (ActivityManager.RunningAppProcessInfo process : running) {
            ProcessUsage.Entry entry = processes.get(process.pid);
            if (entry == null || process.pkgList == null) continue;
            for (String name : process.pkgList) {
                Long before = started.get(name);
                if (before == null || entry.startSeconds() < before) started.put(name, entry.startSeconds());
            }
        }

        Map<String, Known> known = load(context);
        List<String> found = merge(known, started, bootAware);
        store(context, known);
        return found;
    }

    /** 목록에 이번 부팅에 뜬 앱을 더한다. 시각은 가장 이른 것을 남긴다(늦춘 부팅의 시각으로 덮지 않게). */
    static List<String> merge(Map<String, Known> known, Map<String, Long> started, Set<String> bootAware) {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, Long> app : started.entrySet()) {
            String name = app.getKey();
            if (app.getValue() > BOOT_SECONDS || !bootAware.contains(name) || isProtected(name)) continue;
            Known before = known.get(name);
            if (before == null) {
                found.add(name);
                known.put(name, new Known(app.getValue(), ""));
            } else if (app.getValue() < before.startSeconds) before.startSeconds = app.getValue();
        }
        Collections.sort(found);
        return found;
    }

    /** 고르는 화면에 보일 목록, 빨리 뜨는 순서 */
    static List<App> list(Context context) {
        PackageManager packages = context.getPackageManager();
        Map<String, Known> known = load(context);
        List<String> slow = slow(known);
        List<App> apps = new ArrayList<>();
        for (Map.Entry<String, Known> app : known.entrySet()) {
            String label;
            try { label = String.valueOf(packages.getApplicationLabel(packages.getApplicationInfo(app.getKey(), 0))); }
            catch (PackageManager.NameNotFoundException removed) { continue; }
            apps.add(new App(app.getKey(), label, app.getValue().startSeconds, slow.contains(app.getKey())));
        }
        Collections.sort(apps, new Comparator<App>() {
            @Override public int compare(App left, App right) {
                return left.startSeconds != right.startSeconds ? Long.compare(left.startSeconds, right.startSeconds) : left.packageName.compareTo(right.packageName);
            }
        });
        return apps;
    }

    /** 사용자가 고른 결과. 화면에 있던 앱은 모두 고른 것으로 적어, 다음에 새 앱을 찾아도 여기서 끈 앱은 다시 넣지 않는다. */
    static synchronized boolean choose(Context context, Set<String> chosen) {
        Map<String, Known> known = load(context);
        for (Map.Entry<String, Known> app : known.entrySet()) app.getValue().choice = chosen.contains(app.getKey()) ? "1" : "0";
        return store(context, known);
    }
}
