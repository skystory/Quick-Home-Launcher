package io.github.skystory.quickhomelauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * 런처 메뉴의 "부팅 빠르게(실험)". 세 가지 모두 기본 꺼짐이다.
 *   블루투스 먼저 깨우기, 덜 급한 앱 천천히 시작: 앱은 할 일을 설정 파일에 적기만 한다. 부팅 때 NEMESIS 서비스
 *     (package/bin/boot-service.sh)가 읽어서 실행하고, 앱은 나중에 결과를 로그에 옮긴다.
 *   덜 급한 앱 쉬게 하기: 켜고 끌 때 한 번 바꾸면 순정이 값을 저장한다. 부팅 뒤에는 풀리지 않았는지만 앱 권한으로 확인한다.
 * root 가 필요한 일은 BootBoostRoot 가 한다.
 */
final class BootBoost {
    private static final String BLUETOOTH_FIRST = "boot_bluetooth_first", QUIET_APPS = "boot_quiet_apps", SLOW_APPS = "boot_slow_apps",
            QUIET_APPLIED = "boot_quiet_applied";
    private static final String SCRIPT = RootCommand.PACKAGE_DIR + "/bin/boot-boost.sh", CONFIG_NAME = "boot-boost.conf";
    /** 부팅이 바쁜 때와 미뤄 둔 앱을 깨우는 때를 지나서 한 번 확인한다. */
    private static final long CHECK_AT_MS = 180000L, ROOT_TIMEOUT_MS = 60000L;
    private static final Object QUIET_LOCK = new Object();

    interface Listener { void onResult(String message); }

    private static SharedPreferences settings(Context context) { return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE); }
    static boolean bluetoothFirst(Context context) { return settings(context).getBoolean(BLUETOOTH_FIRST, false); }
    static boolean quietApps(Context context) { return settings(context).getBoolean(QUIET_APPS, false); }
    static boolean slowApps(Context context) { return settings(context).getBoolean(SLOW_APPS, false); }

    static String summary(Context context) {
        return "블루투스 먼저 " + onOff(bluetoothFirst(context)) + "·앱 쉬게 " + onOff(quietApps(context)) + "·앱 천천히 " + onOff(slowApps(context));
    }
    private static String onOff(boolean on) { return on ? "켬" : "끔"; }

    /** 앱 프로세스가 시작될 때 부른다. 모두 꺼져 있으면 아무 일도 하지 않는다. */
    static void start(final Context context) {
        final boolean duringBoot = SystemClock.elapsedRealtime() < CHECK_AT_MS;
        final boolean bootWork = bluetoothFirst(context) || slowApps(context);
        if (!bootWork && !quietApps(context) && !settings(context).getBoolean(QUIET_APPLIED, false)) return;
        background("check", new Runnable() {
            @Override public void run() {
                try { Thread.sleep(Math.max(0L, CHECK_AT_MS - SystemClock.elapsedRealtime())); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return; }
                syncQuietApps(context);
                if (!duringBoot || !bootWork) return;
                log("부팅 빠르게", root("report"));
                if (slowApps(context)) {
                    List<String> found = BootApps.remember(context);
                    if (!found.isEmpty()) EventLog.write("부팅", "부팅 때 뜨는 앱을 새로 찾음: " + TextUtils.join(", ", found));
                    writeConfig(context);                             // 새로 찾은 앱은 다음 부팅부터 늦춘다
                }
            }
        });
    }

    static void save(final Context context, final boolean bluetoothFirst, final boolean quietApps, final boolean slowApps, final Listener listener) {
        settings(context).edit().putBoolean(BLUETOOTH_FIRST, bluetoothFirst).putBoolean(QUIET_APPS, quietApps)
                .putBoolean(SLOW_APPS, slowApps).commit();
        EventLog.write("설정", "부팅 빠르게: " + summary(context));
        final Handler screen = new Handler(Looper.getMainLooper());
        background("save", new Runnable() {
            @Override public void run() {
                if (slowApps) BootApps.remember(context);
                boolean written = writeConfig(context), bootWork = bluetoothFirst || slowApps;
                // 켤 때 미리 한 번 돌려 본다. 실행할 수 없는 차인지 바로 알 수 있고, 다음 부팅에서 준비 시간이 들지 않는다
                boolean ready = !bootWork || log("부팅 빠르게 준비", root("check"));
                boolean applied = syncQuietApps(context);
                final String message = !written || !ready || !applied ? "적용하지 못했습니다. 로그를 확인해 주세요."
                        : bootWork || quietApps ? "10초 뒤에 헤드유닛을 다시 시작하면 적용됩니다." : "껐습니다. 다음 부팅부터 순정대로 동작합니다.";
                screen.post(new Runnable() { @Override public void run() { listener.onResult(message); } });
            }
        });
    }

    /** 목록에서 고른 앱을 다음 부팅에 쓰도록 적는다. */
    static void saveSlowChoice(Context context, Set<String> chosen) {
        BootApps.choose(context, chosen);
        EventLog.write("설정", "천천히 시작할 앱: " + (chosen.isEmpty() ? "(없음)" : TextUtils.join(", ", chosen)) + (writeConfig(context) ? "" : " (저장 실패)"));
    }

    /** 부팅 서비스가 읽을 할 일. 할 일이 없으면 파일을 지워 서비스가 바로 끝나게 한다. */
    private static synchronized boolean writeConfig(Context context) {
        File config = new File(context.getFilesDir(), CONFIG_NAME), temporary = new File(context.getFilesDir(), CONFIG_NAME + ".tmp");
        StringBuilder text = new StringBuilder();
        if (bluetoothFirst(context)) text.append(BootBoostRoot.CONFIG_BLUETOOTH).append('\n');
        if (slowApps(context)) for (String name : BootApps.slow(context)) text.append(BootBoostRoot.CONFIG_SLOW).append(name).append('\n');
        if (text.length() == 0) return !config.exists() || config.delete();
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(text.toString().getBytes("UTF-8"));
            output.getFD().sync();
        } catch (IOException failed) {
            EventLog.error("부팅 빠르게 설정 저장", failed);
            return false;
        }
        return temporary.renameTo(config);
    }

    /** 설정과 실제 상태를 맞춘다. 이미 맞으면 root 명령을 쓰지 않는다. */
    private static boolean syncQuietApps(Context context) {
        synchronized (QUIET_LOCK) {
            SharedPreferences settings = settings(context);
            boolean wanted = quietApps(context), applied = settings.getBoolean(QUIET_APPLIED, false);
            if (wanted ? !someAwake(context.getPackageManager()) : !applied) return true;
            if (wanted) settings.edit().putBoolean(QUIET_APPLIED, true).commit();      // 도중에 꺼져도 나중에 되돌릴 수 있게 먼저 적는다
            boolean done = log("덜 급한 앱 쉬게 하기", root(wanted ? "quiet-on" : "quiet-off"));
            if (!wanted && done) settings.edit().remove(QUIET_APPLIED).commit();
            return done;
        }
    }

    private static boolean someAwake(PackageManager packages) {
        for (String receiver : BootBoostRoot.QUIET_RECEIVERS) {
            ComponentName name = new ComponentName(BootBoostRoot.packageOf(receiver), BootBoostRoot.classOf(receiver));
            try {
                packages.getReceiverInfo(name, PackageManager.GET_DISABLED_COMPONENTS);
                if (!BootBoostRoot.isDisabled(packages.getComponentEnabledSetting(name))) return true;
            } catch (PackageManager.NameNotFoundException | IllegalArgumentException missing) { /* 이 차에 없는 앱 */ }
        }
        return false;
    }

    private static String root(String mode) {
        return result(RootCommand.run("sh " + SCRIPT + " " + mode, ROOT_TIMEOUT_MS));
    }

    /** 출력에서 "result=" 줄만 꺼낸다. 없으면(시간 초과·실행 실패) fail */
    static String result(String output) {
        for (String line : output.split("\n")) if (line.startsWith("result=")) return line.substring("result=".length()).trim();
        return "fail 응답 없음";
    }

    private static boolean log(String title, String result) {
        int space = result.indexOf(' ');
        String status = space < 0 ? result : result.substring(0, space);
        boolean failed = !"done".equals(status) && !"skip".equals(status);
        EventLog.write(failed ? "오류" : "부팅", title + ": " + ("skip".equals(status) ? "하지 않음 — " : failed ? "실패 — " : "") + result.substring(space + 1));
        return !failed;
    }

    private static void background(String name, final Runnable work) {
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
