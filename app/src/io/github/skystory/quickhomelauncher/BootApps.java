package io.github.skystory.quickhomelauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
    private static final String SEEN = "boot_apps_seen", ADDED = "boot_apps_added", REMOVED = "boot_apps_removed";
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

    static boolean isProtected(String packageName) { return packageName.indexOf('.') < 0 || contains(packageName, PROTECTED); }
    static boolean isCasual(String packageName) { return !isProtected(packageName) && contains(packageName, CASUAL); }

    private static boolean contains(String packageName, String[] words) {
        String name = packageName.toLowerCase(Locale.ROOT);
        for (String word : words) if (name.contains(word)) return true;
        return false;
    }

    /** 늦출 앱: 알아서 고른 것과 사용자가 더한 것에서 사용자가 뺀 것을 뺀다. 이름순, 너무 많으면 앞에서부터 */
    static List<String> slow(Set<String> seen, Set<String> added, Set<String> removed) {
        List<String> names = new ArrayList<>();
        for (String name : seen)
            if (!isProtected(name) && !removed.contains(name) && (added.contains(name) || isCasual(name))) names.add(name);
        Collections.sort(names);
        return names.size() > MAX_SLOW ? new ArrayList<>(names.subList(0, MAX_SLOW)) : names;
    }

    static List<String> slow(Context context) {
        return slow(seen(context).keySet(), names(context, ADDED), names(context, REMOVED));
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

        Map<String, Long> seen = seen(context);
        List<String> found = merge(seen, started, bootAware);
        Set<String> stored = new HashSet<>();
        for (Map.Entry<String, Long> app : seen.entrySet()) stored.add(app.getKey() + "|" + app.getValue());
        settings(context).edit().putStringSet(SEEN, stored).commit();
        return found;
    }

    /** seen 에 이번 부팅에 뜬 앱을 더한다. 시각은 가장 이른 것을 남긴다(늦춘 부팅의 시각으로 덮지 않게). */
    static List<String> merge(Map<String, Long> seen, Map<String, Long> started, Set<String> bootAware) {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, Long> app : started.entrySet()) {
            String name = app.getKey();
            if (app.getValue() > BOOT_SECONDS || !bootAware.contains(name) || isProtected(name)) continue;
            Long before = seen.get(name);
            if (before == null) found.add(name);
            if (before == null || app.getValue() < before) seen.put(name, app.getValue());
        }
        Collections.sort(found);
        return found;
    }

    /** 고르는 화면에 보일 목록, 빨리 뜨는 순서 */
    static List<App> list(Context context) {
        PackageManager packages = context.getPackageManager();
        List<String> slow = slow(context);
        List<App> apps = new ArrayList<>();
        for (Map.Entry<String, Long> app : seen(context).entrySet()) {
            String label;
            try { label = String.valueOf(packages.getApplicationLabel(packages.getApplicationInfo(app.getKey(), 0))); }
            catch (PackageManager.NameNotFoundException removed) { continue; }
            apps.add(new App(app.getKey(), label, app.getValue(), slow.contains(app.getKey())));
        }
        Collections.sort(apps, new Comparator<App>() {
            @Override public int compare(App left, App right) {
                return left.startSeconds != right.startSeconds ? Long.compare(left.startSeconds, right.startSeconds) : left.packageName.compareTo(right.packageName);
            }
        });
        return apps;
    }

    /** 사용자가 고른 결과. 다음에 새 앱을 찾아도 여기서 끈 앱은 다시 넣지 않는다. */
    static void choose(Context context, Set<String> chosen) {
        Set<String> added = new LinkedHashSet<>(chosen), removed = new LinkedHashSet<>(seen(context).keySet());
        removed.removeAll(chosen);
        settings(context).edit().putStringSet(ADDED, added).putStringSet(REMOVED, removed).commit();
    }

    private static Map<String, Long> seen(Context context) {
        Map<String, Long> seen = new TreeMap<>();
        for (String line : names(context, SEEN)) {
            int bar = line.lastIndexOf('|');
            try { if (bar > 0 && !isProtected(line.substring(0, bar))) seen.put(line.substring(0, bar), Long.parseLong(line.substring(bar + 1))); }
            catch (NumberFormatException broken) { /* 망가진 줄은 버린다 */ }
        }
        return seen;
    }

    private static Set<String> names(Context context, String key) { return settings(context).getStringSet(key, Collections.<String>emptySet()); }
    private static SharedPreferences settings(Context context) { return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE); }
}
