package io.github.skystory.quickhomelauncher;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;
import java.io.FileInputStream;
import java.io.InputStream;

/**
 * 런처 메뉴의 "시동 안전 안내 → 자동으로 닫기"(기본 꺼짐).
 *
 * 시동 뒤 Android 가 준비되면 NEMESIS root 채널로 순정 factory 서비스의 82번 요청
 * (`service call com.hkmc.factory 82`)을 한 번 보내 "동의함" 화면을 닫는다. 문서로 공개된 요청은 아니다.
 *
 * 새 부팅(boot_id 변경), QuickBoot 절전 복귀(elapsedRealtime 과 uptimeMillis 의 차이가 크게 벌어짐),
 * BOOT_COMPLETED 를 새 시동으로 본다. 요청 뒤 15초 안의 깨어남과 서비스를 기다리는 동안의 깨어남은 한 번으로 센다.
 * 단풍의 "시동 안내 자동 확인"이 켜져 있으면 단풍에 맡긴다.
 */
final class StartupNotice {
    private static final String KEY = "auto_dismiss_safety";
    private static final String BOOT = "safety_boot_id";
    static final String DANPUNG_DIR = "/data/nemesis/apps/danpung", DANPUNG_CONFIRM = "persist.danpung.boot.confirm";
    static final long RESUME_GAP_MS = 45000L, COOLDOWN_MS = 15000L;

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return settings(context).getBoolean(KEY, false);
    }

    /** Turning it on does not call now: the current boot counts as already started. */
    static boolean save(Context context, boolean on) {
        boolean saved = settings(context).edit().putBoolean(KEY, on).putString(BOOT, bootId()).commit();
        EventLog.write("설정", "시동 안전 안내 " + (on ? "자동으로 닫기" : "직접 누르기") + (saved ? "" : " (저장 실패)"));
        sync(context);
        return saved;
    }

    /** Start the watcher when the option is on, stop it when off. */
    static void sync(Context context) { sync(context, false); }

    private static void sync(Context context, boolean booted) {
        Intent watch = new Intent(context, Watch.class).putExtra(BOOT, booted);
        if (enabled(context)) context.startService(watch);
        else context.stopService(watch);
    }

    /** True when the screen has been asleep long enough to call it a new start (QuickBoot resume). */
    static boolean resumed(long previousSleepMs, long sleepMs) {
        return previousSleepMs >= 0 && sleepMs - previousSleepMs >= RESUME_GAP_MS;
    }

    /** `service call` 응답 판정. Parcel 0 은 요청이 접수됐다는 뜻이며 화면이 닫혔다는 증거는 아니다. */
    static String outcome(String reply) {
        if (reply == null) return "unverified";
        if (reply.contains("skip danpung")) return "delegated";
        if (reply.contains("no service")) return "no-service";
        if (reply.contains("fffffffb 00000026 00610043") || reply.contains("Cannot broadcast before boot completed"))
            return "boot-incomplete";
        if (reply.contains("Parcel(00000000")) return "parcel-zero";
        return "unverified";
    }

    /** 요청 한 번을 보내는 root 셸. 단풍의 같은 기능이 켜져 있으면 보내지 않는다. 기다림과 재시도는 dismiss() 가 맡는다. */
    static String command() {
        return "[ -d " + DANPUNG_DIR + " ] && [ \"$(getprop " + DANPUNG_CONFIRM + ")\" = 1 ] && { echo 'skip danpung'; exit 0; }; "
                + "service call com.hkmc.factory 82 & sender=$!; "
                + "( sleep 3; kill \"$sender\" 2>/dev/null ) >/dev/null 2>&1 & guard=$!; "
                + "wait \"$sender\"; result=$?; kill -9 \"$guard\" 2>/dev/null; "
                + "wait \"$guard\" 2>/dev/null; exit \"$result\"";
    }

    static final long POLL_MS = 200L, RETRY_MS = 500L, DEADLINE_MS = 180000L;
    static final int MAX_ATTEMPTS = 30;

    interface Sender {
        long now();
        boolean active();
        boolean ready();
        String send();
        void pause(long ms) throws InterruptedException;
    }

    /** One bounded startup job. A successful reply ends it immediately; no delayed backup signal. */
    static String dismiss(Sender sender) throws InterruptedException {
        long start = sender.now();
        int attempts = 0;
        while (sender.active() && sender.now() - start < DEADLINE_MS && attempts < MAX_ATTEMPTS) {
            if (!sender.ready()) { sender.pause(POLL_MS); continue; }
            String result = outcome(sender.send());
            attempts++;
            if ("parcel-zero".equals(result) || "delegated".equals(result)) return result;
            // Includes not-ready, missing service, empty reply, transport error and nonzero Parcel.
            sender.pause(RETRY_MS);
        }
        return sender.active() ? "timeout" : "cancelled";
    }

    private static boolean bootCompleted() {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "sys.boot_completed");
            return "1".equals(v);
        } catch (Exception | LinkageError e) {
            return false;
        }
    }

    private static boolean factoryRegistered() {
        try {
            return Class.forName("android.os.ServiceManager").getMethod("checkService", String.class)
                    .invoke(null, "com.hkmc.factory") != null;
        } catch (Exception | LinkageError e) {
            return true;   // can't tell from the app: the call's own reply says
        }
    }

    private static String bootId() {
        try (InputStream in = new FileInputStream("/proc/sys/kernel/random/boot_id")) {
            byte[] buf = new byte[64];
            int n = in.read(buf);
            return n > 0 ? new String(buf, 0, n, "US-ASCII").trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** BOOT_COMPLETED (also sent again if a QuickBoot restarts Android without a new kernel boot). */
    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) { sync(context, true); }
    }

    /** Stays while the option is on: notices starts and sends the call on a background thread. */
    public static final class Watch extends Service {
        private final Handler handler = new Handler();
        private long sleepMs = -1, lastCall = -COOLDOWN_MS;
        private boolean watching;
        private volatile boolean busy, alive;
        private Thread senderThread;
        private final BroadcastReceiver screenOn = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                // A display toggle during the same drive must not send again after acknowledgement.
                long now = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
                if (resumed(sleepMs, now)) start();
                sleepMs = now;
            }
        };
        private final Runnable tick = new Runnable() {
            @Override public void run() {
                long now = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
                if (resumed(sleepMs, now)) start();
                sleepMs = now;
                handler.postDelayed(this, 3000L);
            }
        };

        @Override public int onStartCommand(Intent intent, int flags, int id) {
            if (!enabled(this)) { stopSelf(); return START_NOT_STICKY; }
            if (!watching) {
                watching = true;
                alive = true;
                registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON));
                tick.run();
            }
            String boot = bootId();
            SharedPreferences p = settings(this);
            boolean newBoot = !boot.isEmpty() && !boot.equals(p.getString(BOOT, ""));
            if (newBoot) p.edit().putString(BOOT, boot).commit();
            if (newBoot || (intent != null && intent.getBooleanExtra(BOOT, false))) start();
            return START_STICKY;
        }

        private void start() {
            long now = SystemClock.elapsedRealtime();
            if (!enabled(this) || busy || now - lastCall < COOLDOWN_MS) return;
            lastCall = now;
            busy = true;
            senderThread = new Thread("quick-home-safety") {
                @Override public void run() {
                    try {
                        String result = dismiss(new Sender() {
                            public long now() { return SystemClock.elapsedRealtime(); }
                            public boolean active() { return alive && !Thread.currentThread().isInterrupted() && enabled(Watch.this); }
                            public boolean ready() { return factoryRegistered() && bootCompleted(); }
                            public String send() { return RootCommand.run(command(), 4000L); }
                            public void pause(long ms) throws InterruptedException { Thread.sleep(ms); }
                        });
                        EventLog.write("안전 안내", "자동으로 닫기 결과: " + result);
                    } catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); }
                    finally { busy = false; }
                    // This sender thread terminates here. Watch only detects the next QuickBoot/screen-on;
                    // never terminate the launcher process or the OEM factory/navigation service.
                }
            };
            senderThread.start();
        }

        @Override public void onDestroy() {
            alive = false;
            if (senderThread != null) senderThread.interrupt();
            if (watching) unregisterReceiver(screenOn);
            handler.removeCallbacksAndMessages(null);
            super.onDestroy();
        }

        @Override public IBinder onBind(Intent intent) { return null; }
    }
}
