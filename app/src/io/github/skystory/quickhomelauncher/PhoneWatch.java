package io.github.skystory.quickhomelauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 홈 화면이 닫혀 있어도 폰 연결을 지켜본다.
 *   - 연결이 바뀌면 로그에 적는다.
 *   - 부팅마다 블루투스와 프로젝션이 연결된 때를 한 번 남긴다(ConnectionHistory).
 *   - 블루투스만 연결된 채 1분이 지나면 그때의 동글 상태를 로그에 적고 홈 화면에 알린다.
 * 연결 알림(방송)으로 움직이고, 기다리는 것이 있을 때만 몇 초마다 확인한다. 모두 화면 스레드에서 돈다.
 */
final class PhoneWatch {
    private static final String RECORDED_BOOT = "connection_boot";
    /** 이보다 늦게 시작했으면(설치 직후 등) 부팅 시간을 재지 않는다. 이만큼 기다려도 연결되지 않으면 연결되지 않은 부팅으로 적는다. */
    static final long BOOT_START_LIMIT_MS = 60000L, BOOT_WAIT_MS = 300000L;
    private static final long POLL_MS = 3000L, SLOW_POLL_MS = 15000L, SLOW_AFTER_MS = 600000L, SETTLED_MS = 3000L;
    private static final long COMPARE_AT_MS = 200000L;             // 부팅이 바쁜 때를 지나서 설정 화면의 글을 바꾼다
    private static PhoneWatch instance;

    private final Context context;
    private final CarServices car;
    private final PhoneLink links;
    private final ConnectionTracker tracker = new ConnectionTracker();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean recording, lateReported, acknowledged, probing;
    private String boost = "", lastProjection = "";
    private String pendingConnection = "", loggedConnection = "";
    private Runnable listener;

    /** 앱 프로세스가 시작될 때 화면 스레드에서 부른다. */
    static void start(Context context) {
        if (instance != null) return;
        instance = new PhoneWatch(context.getApplicationContext());
        instance.begin();
    }

    /** 홈 화면이 열려 있는 동안 알림을 받는다. null 이면 그만 받는다. */
    static void listen(Runnable changed) { if (instance != null) instance.listener = changed; }

    /** 홈 화면에 알려야 하면 기다리는 프로젝션 이름, 아니면 빈 문자열. 프로젝션을 한 번도 쓴 적이 없는 차에서는 알리지 않는다. */
    static String late() { return instance != null && instance.lateReported ? instance.lastProjection : ""; }

    /** 마지막으로 본 폰 연결 방식 */
    static String projection() { return instance == null ? "" : instance.pendingConnection; }

    /** 사용자가 알림을 눌렀다. 이번 연결에서는 다시 알리지 않는다. */
    static void acknowledge() { if (instance != null) { instance.acknowledged = true; instance.lateReported = false; } }

    /** 시동이 꺼져 있어 핫스팟도 꺼져 있다. 기다리는 시간을 처음부터 센다. */
    static void ignitionOff() { if (instance != null) instance.pauseWaiting(); }

    private PhoneWatch(Context context) {
        this.context = context;
        car = new CarServices(context);
        links = new PhoneLink(context, new Runnable() { @Override public void run() { check(); } });
    }

    private void begin() {
        boost = ConnectionHistory.boost(BootBoost.bluetoothFirst(), BootBoost.slowApps(), BootBoost.quietApps().size());
        lastProjection = ConnectionHistory.lastProjection(ConnectionHistory.load(context.getFilesDir()));
        String boot = PerformanceStats.read("/proc/sys/kernel/random/boot_id", true).trim();
        recording = SystemClock.elapsedRealtime() < BOOT_START_LIMIT_MS && !boot.isEmpty() && !boot.equals(settings().getString(RECORDED_BOOT, ""));
        if (recording) settings().edit().putString(RECORDED_BOOT, boot).apply();
        IntentFilter filter = new IntentFilter("com.hkmc.intent.action.MEDIA_MODE_AVAILABLE");
        filter.addAction(CarServices.STATUS);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context receiverContext, Intent intent) { car.status(intent); check(); }
        }, filter);
        links.start();
        check();
    }

    private SharedPreferences settings() { return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE); }

    private final Runnable poll = new Runnable() { @Override public void run() { check(); } };

    private void check() {
        handler.removeCallbacks(poll);
        long now = SystemClock.elapsedRealtime();
        PhoneState phone = car.phone(links);
        logChange(phone.mode);
        boolean projecting = car.carplay || car.androidAuto;
        if (car.known) tracker.observe(now, links.hasBluetoothPhone(), !projecting ? "" : phone.choose ? PhoneState.ANDROID_MODE : phone.mode);
        if (!tracker.waiting()) acknowledged = lateReported = false;
        if (projecting && !tracker.firstProjection.isEmpty()) lastProjection = phone.choose ? lastProjection : phone.mode;
        if (recording && (tracker.bothConnected() || now >= BOOT_WAIT_MS)) {
            if (car.known) recordBoot(); else recording = false;   // 연결 정보를 읽을 수 없는 차
        }
        if (tracker.late(now) && !lateReported && !acknowledged && !probing && !lastProjection.isEmpty()) probeLate();
        if (listener != null) listener.run();
        if (recording || tracker.waiting()) handler.postDelayed(poll, tracker.waitedMs(now) > SLOW_AFTER_MS ? SLOW_POLL_MS : POLL_MS);
    }

    /** 연결 방식만 적는다. 블루투스 정보가 늦게 올 수 있어 3초 동안 그대로일 때 적는다. */
    private void logChange(String mode) {
        String connection = mode.isEmpty() ? "연결 없음" : mode;
        if (connection.equals(pendingConnection)) return;
        pendingConnection = connection;
        handler.removeCallbacks(phoneLog);
        handler.postDelayed(phoneLog, SETTLED_MS);
    }
    private final Runnable phoneLog = new Runnable() {
        @Override public void run() {
            if (pendingConnection.equals(loggedConnection)) return;
            loggedConnection = pendingConnection;
            EventLog.write("폰", loggedConnection);
        }
    };

    private void recordBoot() {
        recording = false;
        final ConnectionHistory.Boot boot = new ConnectionHistory.Boot(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()),
                LauncherApplication.version(context).split(" ")[0], seconds(tracker.firstBluetoothMs), seconds(tracker.firstProjectionMs),
                tracker.firstProjection, boost);
        EventLog.write("폰", "부팅 뒤 연결: " + boot.describe());
        final File folder = context.getFilesDir();
        EventLog.afterWrites(new Runnable() {
            @Override public void run() {
                try { ConnectionHistory.add(folder, boot); }
                catch (IOException | RuntimeException failed) { EventLog.error("연결 시간을 적지 못함", failed); }
            }
        });
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                BootBoost.background("times", new Runnable() {
                    @Override public void run() {
                        List<ConnectionHistory.Boot> boots = ConnectionHistory.load(folder);
                        PackageSettings.info(PackageSettings.BOOT_TIMES, "이번: " + boot.describe() + " / " + ConnectionHistory.compare(boots));
                    }
                });
            }
        }, Math.max(0L, COMPARE_AT_MS - SystemClock.elapsedRealtime()));
    }

    static long seconds(long milliseconds) { return milliseconds < 0 ? -1 : milliseconds / 1000L; }

    /** 늦어진 까닭을 나중에 볼 수 있게 그때의 동글 상태를 함께 적는다. 시동이 꺼져 있으면 늦은 것이 아니다. */
    private void probeLate() {
        probing = true;
        final String projection = lastProjection;
        BootBoost.background("late", new Runnable() {
            @Override public void run() {
                final String raw = ApStatus.stockSource(context) ? "" : ApStatus.probe();
                handler.post(new Runnable() {
                    @Override public void run() {
                        probing = false;
                        long now = SystemClock.elapsedRealtime();
                        if (!tracker.late(now)) return;                  // 그사이 연결됐다
                        if (ignitionOff(raw)) { pauseWaiting(); check(); return; }
                        lateReported = true;
                        EventLog.write("폰", projection + " 연결이 늦음: 블루투스 연결 뒤 " + tracker.waitedMs(now) / 1000L + "초"
                                + (raw.isEmpty() ? "" : " | " + ApStatus.details(raw)));
                        check();
                    }
                });
            }
        });
    }

    static boolean ignitionOff(String raw) { return ("\n" + raw + "\n").contains("\nacc_off=1\n"); }

    private void pauseWaiting() { tracker.restartWaiting(SystemClock.elapsedRealtime()); lateReported = false; }

    /** 홈 화면에 띄울 글. 둘째 줄은 지금 무엇을 해 보면 되는지 */
    static String message(String projection, ApStatus.Report report) {
        String first = projection + " 연결이 1분 넘게 걸리고 있습니다.";
        if (report.state == ApStatus.State.READY || report.state == ApStatus.State.IDLE || report.reason.isEmpty())
            return first + "\n휴대폰의 블루투스를 껐다 켜 보세요.";
        return first + "\n" + ApStatus.problems(report, 0).get(0);
    }
}
