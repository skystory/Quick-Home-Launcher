package io.github.skystory.quickhomelauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * "부팅 빠르게(실험)". 켜고 끄는 곳은 NEMESIS Manager 의 패키지 설정이고 모두 기본 꺼짐이다.
 *   블루투스 먼저 깨우기, 덜 급한 앱 천천히 시작: 부팅 때 NEMESIS 서비스(package/bin/boot-service.sh)가 설정을 읽어 실행한다.
 *     앱은 부팅 때 뜨는 앱을 찾아 목록에 더하고, 결과를 로그와 설정 화면에 옮긴다.
 *   덜 급한 앱 쉬게 하기: 고른 앱이 바뀔 때 한 번 바꾸면 순정이 값을 저장한다. 그 뒤에는 풀리지 않았는지만 앱 권한으로 확인한다.
 * root 가 필요한 일은 BootBoostRoot 가 한다.
 */
final class BootBoost {
    private static final String QUIET_APPLIED = "boot_quiet_applied";
    private static final String SCRIPT = RootCommand.PACKAGE_DIR + "/bin/boot-boost.sh";
    /** 부팅이 바쁜 때와 미뤄 둔 앱을 깨우는 때를 지나서 한 번 확인한다. */
    private static final long CHECK_AT_MS = 180000L, ROOT_TIMEOUT_MS = 60000L;
    private static final Object QUIET_LOCK = new Object();

    static boolean bluetoothFirst() { return PackageSettings.on(PackageSettings.BOOT_BLUETOOTH); }
    static boolean slowApps() { return PackageSettings.on(PackageSettings.BOOT_SLOW); }
    static List<String> quietApps() { return PackageSettings.words(PackageSettings.value(PackageSettings.BOOT_QUIET)); }

    static String summary() {
        return "블루투스 먼저 " + (bluetoothFirst() ? "켬" : "끔") + "·앱 천천히 " + (slowApps() ? "켬" : "끔") + "·앱 쉬게 " + quietApps().size() + "개";
    }

    /** 앱 프로세스가 시작될 때 부른다. 모두 꺼져 있으면 아무 일도 하지 않는다. */
    static void start(final Context context) {
        final boolean duringBoot = SystemClock.elapsedRealtime() < CHECK_AT_MS;
        final boolean bootWork = bluetoothFirst() || slowApps();
        if (!bootWork && quietApps().isEmpty() && quietApplied(context).isEmpty()) return;
        background("check", new Runnable() {
            @Override public void run() {
                try { Thread.sleep(Math.max(0L, CHECK_AT_MS - SystemClock.elapsedRealtime())); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return; }
                syncQuietApps(context);
                if (!duringBoot || !bootWork) return;
                String result = root("report");
                log("부팅 빠르게", result);
                PackageSettings.info(PackageSettings.BOOT_RESULT,
                        new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date()) + " " + result.replaceAll("(done|skip|fail) ", ""));
                if (slowApps()) findSlowApps(context);
            }
        });
    }

    /** NEMESIS 설정이 바뀌었다. 부팅 때 할 일은 서비스가 설정을 직접 읽으므로 준비만 한다. */
    static void apply(final Context context) {
        background("apply", new Runnable() {
            @Override public void run() {
                // 미리 한 번 돌려 본다. 실행할 수 없는 차인지 로그로 알 수 있고, 다음 부팅에서 준비 시간이 들지 않는다
                if (bluetoothFirst() || slowApps()) log("부팅 빠르게 준비", root("check"));
                if (slowApps()) findSlowApps(context);
                syncQuietApps(context);
            }
        });
    }

    /** 부팅 때 뜬 앱을 목록에 더한다. 새로 찾은 앱은 다음 부팅부터 늦춘다. */
    private static void findSlowApps(Context context) {
        List<String> found = BootApps.remember(context);
        if (!found.isEmpty()) EventLog.write("부팅", "부팅 때 뜨는 앱을 새로 찾음: " + TextUtils.join(", ", found));
        PackageSettings.info(PackageSettings.BOOT_SLOW_LIST, BootApps.summary(context));
    }

    /** 목록에서 고른 앱을 다음 부팅에 쓰도록 적는다. */
    static void saveSlowChoice(final Context context, Set<String> chosen) {
        boolean saved = BootApps.choose(context, chosen);
        EventLog.write("설정", "천천히 시작할 앱: " + (chosen.isEmpty() ? "(없음)" : TextUtils.join(", ", chosen)) + (saved ? "" : " (저장 실패)"));
        background("list", new Runnable() {
            @Override public void run() { PackageSettings.info(PackageSettings.BOOT_SLOW_LIST, BootApps.summary(context)); }
        });
    }

    /** 마지막에 맞춰 둔 설정 값. 아직 쉬게 한 앱이 없으면 빈 문자열 */
    private static String quietApplied(Context context) { return settings(context).getString(QUIET_APPLIED, ""); }
    private static SharedPreferences settings(Context context) { return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE); }

    /** 설정과 실제 상태를 맞춘다. 이미 맞으면 root 명령을 쓰지 않는다. */
    private static void syncQuietApps(Context context) {
        synchronized (QUIET_LOCK) {
            List<String> wanted = quietApps();
            String wantedText = TextUtils.join(",", wanted);
            if (wantedText.equals(quietApplied(context)) && !someAwake(context.getPackageManager(), wanted)) return;
            // 도중에 꺼져도 다음에 다시 맞추도록, 끝나기 전에는 맞춘 것으로 적지 않는다
            settings(context).edit().putString(QUIET_APPLIED, "?").commit();
            if (log("덜 급한 앱 쉬게 하기", root("quiet"))) settings(context).edit().putString(QUIET_APPLIED, wantedText).commit();
        }
    }

    private static boolean someAwake(PackageManager packages, List<String> wanted) {
        for (String receiver : BootBoostRoot.QUIET_RECEIVERS) {
            if (!wanted.contains(BootBoostRoot.quietName(receiver))) continue;
            ComponentName name = new ComponentName(BootBoostRoot.packageOf(receiver), BootBoostRoot.classOf(receiver));
            try {
                packages.getReceiverInfo(name, PackageManager.GET_DISABLED_COMPONENTS);
                if (!BootBoostRoot.isDisabled(packages.getComponentEnabledSetting(name))) return true;
            } catch (PackageManager.NameNotFoundException | IllegalArgumentException missing) { /* 이 차에 없는 앱 */ }
        }
        return false;
    }

    /** boot-boost.sh 를 root 로 돌린다. 화면 스레드에서 부르지 않는다. */
    static String root(String mode) {
        return result(RootCommand.run("sh " + SCRIPT + " " + mode, ROOT_TIMEOUT_MS));
    }

    /** 출력에서 "result=" 줄만 꺼낸다. 없으면(시간 초과·실행 실패) fail */
    static String result(String output) {
        for (String line : output.split("\n")) if (line.startsWith("result=")) return line.substring("result=".length()).trim();
        return "fail 응답 없음";
    }

    static boolean log(String title, String result) {
        int space = result.indexOf(' ');
        String status = space < 0 ? result : result.substring(0, space);
        boolean failed = !"done".equals(status) && !"skip".equals(status);
        EventLog.write(failed ? "오류" : "부팅", title + ": " + ("skip".equals(status) ? "하지 않음 — " : failed ? "실패 — " : "") + result.substring(space + 1));
        return !failed;
    }

    static void background(String name, final Runnable work) {
        Thread thread = new Thread("quick-home-boost-" + name) {
            @Override public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                try { work.run(); } catch (RuntimeException failed) { EventLog.error("부팅 빠르게", failed); }
            }
        };
        thread.setDaemon(true);
        thread.start();
    }
}
