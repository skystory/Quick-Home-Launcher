package io.github.skystory.quickhomelauncher;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.SystemClock;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * 런처 메뉴의 "시동 안전 안내 → 자동으로 닫기"(기본 꺼짐).
 *
 * 안내가 뜨면 순정 factory 서비스의 82번 요청(`service call com.hkmc.factory 82`)으로 "동의함" 화면을 닫는다.
 * 앱에서 바로 보내고, 안 되면 NEMESIS root 채널로 보낸다. 문서로 공개된 요청은 아니다.
 *
 * 새 부팅(boot_id 변경), QuickBoot 절전 복귀(elapsedRealtime 과 uptimeMillis 의 차이가 크게 벌어짐),
 * BOOT_COMPLETED 를 새 시동으로 본다. 요청 뒤 15초 안의 깨어남과 서비스를 기다리는 동안의 깨어남은 한 번으로 센다.
 * 안내가 떠 있는지는 순정이 쓰는 sys.boot.confirm_screen(false: 떠 있음, true: 닫힘)으로 안다. 이미 닫혔으면
 * 보내지 않으므로 단풍의 같은 기능과 함께 켜도 두 번 누르지 않는다.
 */
final class StartupNotice {
    private static final String KEY = "auto_dismiss_safety";
    private static final String BOOT = "safety_boot_id";
    private static final String SERVICE = "com.hkmc.factory";
    private static final int HIDE_NOTICE = 82;
    static final long RESUME_GAP_MS = 45000L, COOLDOWN_MS = 15000L;

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        return settings(context).getBoolean(KEY, Wallpaper.restoredSwitch(KEY));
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
        if (reply.contains("no service")) return "no-service";
        if (reply.contains("fffffffb 00000026 00610043") || reply.contains("Cannot broadcast before boot completed"))
            return "boot-incomplete";
        if (reply.contains("Parcel(00000000")) return "parcel-zero";
        return "unverified";
    }

    /** 요청 한 번을 보내는 root 셸. 앱에서 바로 보낸 요청이 통하지 않을 때 쓴다. 기다림과 재시도는 dismiss() 가 맡는다. */
    static String command() {
        return "service call " + SERVICE + " " + HIDE_NOTICE + " & sender=$!; "
                + "( sleep 3; kill \"$sender\" 2>/dev/null ) >/dev/null 2>&1 & guard=$!; "
                + "wait \"$sender\"; result=$?; kill -9 \"$guard\" 2>/dev/null; "
                + "wait \"$guard\" 2>/dev/null; exit \"$result\"";
    }

    static final long POLL_MS = 100L, RETRY_MS = 500L, DEADLINE_MS = 180000L, CLOSE_WAIT_MS = 1600L, UNKNOWN_WAIT_MS = 10000L;
    static final int MAX_ATTEMPTS = 10;

    /** NOT_READY: 아직 요청을 받을 수 없음, PENDING: 안내가 떠 있음, CLOSED: 닫힘, UNKNOWN: 상태 값이 없는 차 */
    enum Screen { NOT_READY, PENDING, CLOSED, UNKNOWN }

    static Screen screen(boolean serviceReady, boolean bootCompleted, String shown, String enabled, String confirmed) {
        if ("true".equals(confirmed)) return Screen.CLOSED;
        if (!serviceReady || !bootCompleted) return Screen.NOT_READY;
        if (!"false".equals(confirmed)) return Screen.UNKNOWN;
        return "true".equals(shown) && "true".equals(enabled) ? Screen.PENDING : Screen.NOT_READY;
    }

    /** 0.1초마다 부르므로 부팅이 끝나기 전에는 가벼운 속성 하나만 읽는다. */
    private static Screen screen() {
        if (!bootCompleted()) return Screen.NOT_READY;
        return screen(factoryRegistered(), true, LauncherApplication.systemProperty("sys.boot.show_screen"),
                LauncherApplication.systemProperty("sys.boot.enabled_screen"), LauncherApplication.systemProperty("sys.boot.confirm_screen"));
    }

    interface Sender {
        long now();
        boolean active();
        Screen screen();
        String send();
        void pause(long ms) throws InterruptedException;
    }

    /**
     * 안내가 뜨자마자 요청하고, 실제로 닫힌 것을 확인하면 끝낸다. 닫히지 않으면 정해진 횟수까지만 다시 보낸다.
     * 상태 값이 없는 차에서는 잠시 기다린 뒤 요청이 접수되는 것까지만 확인한다.
     */
    static String dismiss(Sender sender) throws InterruptedException {
        long start = sender.now(), unknownSince = -1;
        int attempts = 0;
        while (sender.active() && sender.now() - start < DEADLINE_MS && attempts < MAX_ATTEMPTS) {
            Screen screen = sender.screen();
            if (screen == Screen.CLOSED) return attempts == 0 ? "already" : "closed";
            if (screen != Screen.UNKNOWN) unknownSince = -1;
            else if (unknownSince < 0) unknownSince = sender.now();
            boolean mustWait = screen == Screen.NOT_READY || (screen == Screen.UNKNOWN && sender.now() - unknownSince < UNKNOWN_WAIT_MS);
            if (mustWait) { sender.pause(POLL_MS); continue; }

            boolean accepted = "parcel-zero".equals(outcome(sender.send()));
            attempts++;
            if (accepted && screen == Screen.UNKNOWN) return "parcel-zero";
            long sentAt = sender.now();
            while (accepted && sender.active() && sender.now() - sentAt < CLOSE_WAIT_MS) {
                if (sender.screen() == Screen.CLOSED) return "closed";
                sender.pause(POLL_MS);
            }
            sender.pause(RETRY_MS);
        }
        return sender.active() ? "timeout" : "cancelled";
    }

    static String resultText(String result) {
        switch (result) {
            case "closed": return "닫힘 확인";
            case "already": return "이미 닫혀 있음";
            case "parcel-zero": return "요청 접수(닫혔는지는 이 차에서 확인할 수 없음)";
            case "timeout": return "닫지 못함";
            default: return "중단";
        }
    }

    /** root 셸을 거치지 않고 앱에서 바로 보낸다. `service call` 과 같은 요청이며, 응답 형식도 맞춘다. 실패하면 이유를 돌려준다. */
    private static String sendDirectly() throws InterruptedException {
        final String[] reply = {"no reply"};
        Thread call = new Thread("quick-home-safety-call") {
            @Override public void run() {
                Parcel request = Parcel.obtain(), response = Parcel.obtain();
                try {
                    IBinder service = (IBinder)Class.forName("android.os.ServiceManager").getMethod("checkService", String.class).invoke(null, SERVICE);
                    if (service == null) { reply[0] = "no service"; return; }
                    request.writeInterfaceToken(service.getInterfaceDescriptor());
                    boolean handled = service.transact(HIDE_NOTICE, request, response, 0);
                    response.readException();
                    reply[0] = handled ? "Result: Parcel(00000000)" : "unknown request";
                } catch (Exception | LinkageError refused) {
                    reply[0] = String.valueOf(refused);
                } finally {
                    request.recycle();
                    response.recycle();
                }
            }
        };
        call.setDaemon(true);
        call.start();
        call.join(3000L);
        return reply[0];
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
                    .invoke(null, SERVICE) != null;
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
        /** 안내가 계속 떠 있을 때(시동 전 부팅 등) 처음부터 다시 해 보는 횟수 */
        private static final int PENDING_RESTARTS = 5;
        private long sleepMs = -1, lastCall = -COOLDOWN_MS;
        private int pendingRestarts;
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
                if (resumed(sleepMs, now)) { pendingRestarts = 0; start(); }
                else if (!busy && pendingRestarts < PENDING_RESTARTS && screen() == Screen.PENDING && start()) pendingRestarts++;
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

        private boolean start() {
            final long startedAt = SystemClock.elapsedRealtime();
            if (!enabled(this) || busy || startedAt - lastCall < COOLDOWN_MS) return false;
            lastCall = startedAt;
            busy = true;
            senderThread = new Thread("quick-home-safety") {
                private boolean direct = true;
                private int requests;
                private String firstRequest = "", route = "";

                @Override public void run() {
                    // 부팅 직후에는 CPU 가 꽉 차 있어 차례가 늦게 온다. 하는 일이 거의 없는 스레드라 우선순위를 조금 올린다
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
                    try {
                        String result = dismiss(new Sender() {
                            public long now() { return SystemClock.elapsedRealtime(); }
                            public boolean active() { return alive && !Thread.currentThread().isInterrupted() && enabled(Watch.this); }
                            public Screen screen() { return StartupNotice.screen(); }
                            public String send() { return request(); }
                            public void pause(long ms) throws InterruptedException { Thread.sleep(ms); }
                        });
                        EventLog.write("안전 안내", resultText(result) + (requests == 0 ? "" : " (부팅 뒤 " + firstRequest + "초에 첫 요청, "
                                + requests + "번, " + route + ", 마지막 " + seconds(SystemClock.elapsedRealtime()) + "초)"));
                    } catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); }
                    catch (RuntimeException failed) { EventLog.error("안전 안내", failed); }
                    finally { busy = false; }
                    // This sender thread terminates here; never terminate the launcher process or the OEM factory/navigation service.
                }

                /** 먼저 앱에서 바로 보내고, 그래도 안 닫히면 다음부터 root 셸로 보낸다. */
                private String request() {
                    if (requests++ == 0) firstRequest = seconds(SystemClock.elapsedRealtime());
                    if (direct) {
                        direct = false;
                        route = "직접";
                        try {
                            String reply = sendDirectly();
                            if ("parcel-zero".equals(outcome(reply))) return reply;
                            EventLog.write("안전 안내", "직접 요청이 거절되어 root 로 보냄: " + reply);
                        } catch (InterruptedException cancelled) { Thread.currentThread().interrupt(); return ""; }
                    }
                    route = "root";
                    return RootCommand.run(command(), 4000L);
                }
            };
            senderThread.start();
            return true;
        }

        private static String seconds(long milliseconds) { return String.format(Locale.US, "%.1f", milliseconds / 1000.0); }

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
