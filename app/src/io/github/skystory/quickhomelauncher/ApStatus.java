package io.github.skystory.quickhomelauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * AP 아이콘의 Wi-Fi 상태(읽기 전용).
 * - 단풍 동글: 단풍전용와이파이드라이버의 상태 기록과 단풍의 무선 상태 속성을 패키지의 bin/danpung-status.sh 로 읽는다.
 * - 내장 Wi-Fi: 내장 칩(SDIO)과 Android 핫스팟 스위치를 직접 읽는다.
 * 어느 쪽을 볼지는 런처 메뉴 "Wi-Fi 표시"에서 고른다.
 */
final class ApStatus {
    enum State {
        READY("정상", "모든 연결이 정상입니다."),
        IDLE("기기 연결 대기", "AP 서비스는 정상이지만 기기가 연결되지 않았습니다."),
        WAITING("준비 중", "Wi-Fi를 켜는 중입니다."),
        REPLUG("다시 꽂기 필요", "무선랜카드를 뽑았다가 다시 꽂아야 합니다."),
        UNRECOGNIZED("인식 안 됨", "Wi-Fi 장치를 찾지 못했습니다."),
        DRIVER("드라이버 문제", "무선랜카드 드라이버를 불러오지 못했습니다."),
        STOPPED("서비스 멈춤", "Wi-Fi 서비스가 멈췄습니다."),
        FAILED("오류", "Wi-Fi를 켜지 못했습니다."),
        UNKNOWN("확인 안 됨", "Wi-Fi 상태를 확인할 수 없습니다.");

        private final String label, description;
        State(String label, String description) {
            this.label = label;
            this.description = description;
        }
        String label() { return label; }
        String description() { return description; }
    }

    /** One live observation; fixed reason words never include device identifiers. */
    static final class Report {
        final State state;
        final String reason;
        final boolean silent;
        Report(State state, String reason, boolean silent) {
            this.state = state; this.reason = reason; this.silent = silent;
        }
    }

    private static final String BOOT_ID = "/proc/sys/kernel/random/boot_id";
    /** 내장 칩은 전원이 들어오면 SDIO 에 보인다. */
    private static final String SDIO = "/sys/bus/sdio/devices", WLAN_INTERFACE = "/sys/class/net/wlan0";
    /** 부팅 뒤 이 시간까지는 내장 핫스팟이 꺼져 있어도 켜지는 중으로 본다. */
    static final long STOCK_START_SECONDS = 180;
    /** 동글·데몬·핫스팟이 준비되기를 기다려 주는 시간. 부팅 직후에는 더 오래 기다린다. */
    static final long BOOT_START_SECONDS = 150, WAIT_LIMIT_SECONDS = 60;
    private static final long STOCK_POLL_MS = 3000L;
    /** root 로 읽지 않은 차례에도 이만큼 지나면 화면에 알린다. 폰 연결 알림을 놓쳤어도 아이콘이 맞게 */
    private static final long SHOW_AGAIN_MS = 15000L;
    private static final String DANPUNG_PROPERTY = "sys.danpung.wlan";
    static final String PROBE_COMMAND = "sh " + RootCommand.PACKAGE_DIR + "/bin/danpung-status.sh";
    private static final String SOURCE = "ap_stock";
    private static final Report NONE = new Report(State.UNKNOWN, "", false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Runnable changed;
    private Thread worker;
    private int generation;
    private Report report = NONE;
    private boolean started;
    private static String lastLogged = "";
    private String waitingReason = "";
    private long waitingSince;
    private long lastShownMs;
    private final DongleHint.Reader hints = new DongleHint.Reader(new File("/sys/class/net"), new File("/sys/bus/usb/devices"), new File("/proc"));
    private ProbeSchedule schedule = new ProbeSchedule();
    private static String lastHintLog = "";

    ApStatus(Context context, Runnable changed) {
        this.context = context;
        this.changed = changed;
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
    }

    /** true 면 내장 Wi-Fi, 기본값(false)은 단풍 동글. */
    static boolean stockSource(Context context) {
        SharedPreferences p = settings(context);
        return p.getBoolean(SOURCE, Wallpaper.restoredSwitch(SOURCE));
    }

    static boolean saveStockSource(Context context, boolean stock) {
        return settings(context).edit().putBoolean(SOURCE, stock).commit();
    }

    /** Read again now, after the source changed. */
    void refresh() {
        if (!started) return;
        stop();
        start();
    }

    State state() { return report.state; }
    Report report() { return report; }

    void start() {
        if (started) return;
        started = true;
        schedule = new ProbeSchedule();                       // 열자마자 한 번 확인한다
        publish(NONE);
        poll.run();
    }

    void stop() {
        started = false;
        generation++;
        waitingReason = "";
        if (worker != null) worker.interrupt();
        main.removeCallbacks(poll);
    }

    private final Runnable poll = new Runnable() {
        public void run() {
            if (!started) return;
            final int token = generation;
            if (stockSource(context)) {
                Report next = stock(chipSeen(), stockApOn(), SystemClock.elapsedRealtime() / 1000L);
                logChange("내장 Wi-Fi", next, null);
                publish(next);
                main.postDelayed(this, STOCK_POLL_MS);
                return;
            }
            final long tickStartedMs = SystemClock.elapsedRealtime();
            final String projection = PhoneWatch.projection();
            final ProbeSchedule current = schedule;
            worker = new Thread("quick-home-danpung-status") {
                public void run() {
                    final DongleHint hint = hints.read(LauncherApplication.systemProperty(DANPUNG_PROPERTY), stockApOn(), projection);
                    logHint(hint != null);
                    if (!current.rootDue(hint, tickStartedMs)) { finish(token, tickStartedMs, null); return; }
                    final String raw = probe();
                    hints.learn(raw, hint);
                    final Report next = readDanpung(raw, readBoot(), SystemClock.elapsedRealtime() / 1000L, carplayLinks());
                    finish(token, tickStartedMs, new Runnable() {
                        public void run() {
                            Report limited = limitWaiting(next, SystemClock.elapsedRealtime() / 1000L);
                            current.rootFinished(hint, limited, tickStartedMs);
                            logChange("동글", limited, raw);
                            report = limited;
                        }
                    });
                }
            };
            worker.start();
        }
    };

    /** 화면 스레드에서 결과를 반영하고 다음 확인을 예약한다. show 가 null 이면 root 로 읽지 않은 차례다. */
    private void finish(final int token, final long tickStartedMs, final Runnable show) {
        main.post(new Runnable() {
            public void run() {
                if (!started || token != generation) return;
                if (show != null) show.run();
                if (show != null || tickStartedMs - lastShownMs >= SHOW_AGAIN_MS) {
                    lastShownMs = tickStartedMs;
                    changed.run();
                }
                long spentMs = SystemClock.elapsedRealtime() - tickStartedMs;
                main.postDelayed(poll, Math.max(1000L, ProbeSchedule.TICK_MS - spentMs));
            }
        });
    }

    /** 이 차에서 root 없이 확인할 수 있는지 처음 한 번과 달라졌을 때만 적는다. */
    private static void logHint(boolean readable) {
        String summary = readable ? "바뀐 것이 있을 때만 root 로 확인" : "root 없이 읽을 수 없어 예전 방식으로 확인";
        synchronized (ApStatus.class) {
            if (summary.equals(lastHintLog)) return;
            lastHintLog = summary;
        }
        EventLog.write("Wi-Fi", "동글 확인 방법: " + summary);
    }

    // 동글을 마지막으로 보았을 때의 상태. USB 자리가 하나라 로그를 저장할 때는 동글이 빠져 있다
    private static volatile String lastDongle = "";
    private static volatile long lastDongleMs;
    private static volatile boolean dongleSeen;

    /** 상태 스크립트를 한 번 돌린다. 화면 스레드에서 부르지 않는다. */
    static String probe() {
        String raw = RootCommand.run(PROBE_COMMAND, 4000L);
        if (has(raw, "wlan=yes")) { lastDongle = raw.trim(); lastDongleMs = SystemClock.elapsedRealtime(); dongleSeen = true; }
        else if (has(raw, "wlan=no")) dongleSeen = false;
        return raw;
    }

    private static boolean has(String raw, String line) { return ("\n" + raw + "\n").contains("\n" + line + "\n"); }

    /** 동글이 빠져 있으면 빠지기 전의 마지막 상태를 덧붙인다. */
    static String withLastDongle(String raw) {
        if (!has(raw, "wlan=no") || lastDongle.isEmpty()) return raw;
        return raw.trim() + "\n--- 동글이 있던 마지막 상태(" + (SystemClock.elapsedRealtime() - lastDongleMs) / 1000L + "초 전) ---\n" + lastDongle;
    }

    /** USB 장치가 빠졌다. 동글이었으면 드라이버에 남아 있는 직전 상태를 적는다. */
    static void logUnplugged() {
        if (!dongleSeen) return;
        BootBoost.background("unplugged", new Runnable() {
            @Override public void run() {
                try { Thread.sleep(500L); } catch (InterruptedException stopped) { return; }   // wlan0 이 사라질 틈을 준다
                if (!dongleSeen) return;
                String raw = probe();
                if (has(raw, "wlan=no")) EventLog.write("Wi-Fi", "동글이 빠짐 | " + details(raw));
            }
        });
    }

    /** 홈 화면이 닫혀 있을 때 동글을 다시 꽂은 것도 알 수 있게 한 번 본다. */
    static void checkDongle(final Context context) {
        BootBoost.background("dongle", new Runnable() {
            @Override public void run() { if (!stockSource(context)) probe(); }
        });
    }

    /** 판정이 바뀐 순간만 적는다. 홈 화면을 닫았다 열어도 이어서 비교한다. */
    private static void logChange(String source, Report next, String raw) {
        String summary = source + ": " + next.state.label() + (next.reason.isEmpty() ? "" : " (" + next.reason + ")");
        if (summary.equals(lastLogged)) return;
        lastLogged = summary;
        EventLog.write("Wi-Fi", raw == null ? summary : summary + " | " + details(raw));
    }

    /** 스크립트 출력을 한 줄로. 부팅 id 처럼 원인을 찾는 데 필요 없는 값은 뺀다. */
    static String details(String raw) {
        if (raw.trim().isEmpty()) return "상태 스크립트 응답 없음";
        StringBuilder text = new StringBuilder();
        for (String line : raw.split("\n")) {
            if (line.startsWith("boot=") || line.startsWith("stamp=") || line.startsWith("complete=") || line.startsWith("daemon_pid=")) continue;
            if (text.length() > 0) text.append(' ');
            text.append(line.trim());
        }
        return text.toString();
    }

    private void publish(Report next) { report = next; changed.run(); }

    private static String readBoot() {
        try (BufferedReader in = new BufferedReader(new FileReader(BOOT_ID))) { return in.readLine(); }
        catch (IOException e) { return ""; }
    }

    /** 같은 준비 단계가 너무 오래 이어지면 실패로 바꾼다. 화면을 다시 열면 처음부터 센다. */
    private Report limitWaiting(Report next, long nowSeconds) {
        if (next.state != State.WAITING || !next.reason.equals(waitingReason)) {
            waitingReason = next.state == State.WAITING ? next.reason : "";
            waitingSince = nowSeconds;
        }
        return settle(next, nowSeconds, nowSeconds - waitingSince);
    }

    static Report settle(Report report, long uptimeSeconds, long waitedSeconds) {
        if (uptimeSeconds < BOOT_START_SECONDS || waitedSeconds < WAIT_LIMIT_SECONDS) return report;
        switch (report.reason) {
            case "daemon-start": return new Report(State.STOPPED, "daemon-stopped", false);
            case "driver-start": return new Report(State.DRIVER, "driver-failed", false);
            case "status-wait": return new Report(State.UNKNOWN, "status-old", false);
            case "ap-start": return new Report(State.FAILED, "ap-off", false);
            case "ap-mode": return new Report(State.FAILED, "ap-mode-wrong", false);
            default: return report;
        }
    }

    /**
     * danpung-status.sh 출력 판정.
     * @param raw 스크립트 출력(실패하면 빈 문자열)
     * @param boot 앱이 읽은 현재 부팅 id
     * @param nowSeconds 부팅 뒤 초
     * @param carplayLinks 무선 CarPlay 연결 수(읽지 못하면 -1)
     */
    static Report readDanpung(String raw, String boot, long nowSeconds, int carplayLinks) {
        if (raw == null || raw.length() > 16384) return NONE;
        Map<String, String> values = new HashMap<>();
        for (String line : raw.split("\n")) {
            int equals = line.indexOf('=');
            if (equals > 0) values.put(line.substring(0, equals), line.substring(equals + 1).trim());
        }
        if (boot == null || boot.isEmpty() || !boot.equals(values.get("boot")) || !isYes(values, "complete")) return NONE;
        try {
            long stamp = Long.parseLong(values.get("stamp"));
            if (stamp < 0 || stamp > nowSeconds || nowSeconds - stamp > 10) return NONE;
        } catch (NumberFormatException unreadable) { return NONE; }

        boolean daemonAlive = isYes(values, "daemon"), snapshotFresh = isYes(values, "snapshot");
        // 동글을 뽑은 뒤에도 드라이버의 기록과 끊긴 연결은 한동안(실차 약 20초) 남는다. 그래서 wlan0 이 있을 때만 믿는다
        boolean androidAutoLinked = daemonAlive && snapshotFresh && "연결됨".equals(values.get("aa_link"));
        if (isYes(values, "wlan") && (carplayLinks > 0 || androidAutoLinked)) return new Report(State.READY, "connected", false);

        if (!isYes(values, "driver")) return new Report(State.UNKNOWN, "driver-missing", false);
        if (!isYes(values, "wlan")) return readWithoutWlan(values);
        if (!daemonAlive) return new Report(State.WAITING, "daemon-start", false);
        if (!snapshotFresh) return new Report(State.WAITING, "status-wait", false);
        // 시동을 끄면 드라이버 패키지가 일부러 핫스팟을 끈다. 오류가 아니다
        if ("1".equals(values.get("acc_off"))) return new Report(State.UNKNOWN, "ignition-off", false);
        if (isYes(values, "exposed")) return new Report(State.REPLUG, "dongle-replug", false);
        return readHotspot(values);
    }

    /** wlan0 이 없을 때: 동글이 없는지, 드라이버 문제인지 */
    private static Report readWithoutWlan(Map<String, String> values) {
        if (isYes(values, "driver_off")) return new Report(State.DRIVER, "driver-off", false);
        if ("no".equals(values.get("dongle"))) return new Report(State.UNRECOGNIZED, "dongle-absent", false);
        if (!isYes(values, "service")) return new Report(State.WAITING, "daemon-start", false);
        return new Report(State.WAITING, "driver-start", false);
    }

    /** 순정 Wi-Fi 핫스팟 상태: 11 꺼짐, 12 켜는 중, 13 켜짐, 14 실패 / 모드 2 가 프로젝션용 */
    private static Report readHotspot(Map<String, String> values) {
        String hotspotState = values.get("ap_state");
        if ("14".equals(hotspotState)) return new Report(State.FAILED, "ap-failed", false);
        if (!"13".equals(hotspotState)) return new Report(State.WAITING, "ap-start", false);
        if (!"2".equals(values.get("ap_mode"))) return new Report(State.WAITING, "ap-mode", false);
        if ("no".equals(values.get("danpung"))) return new Report(State.IDLE, "danpung-missing", false);
        String danpungMode = values.get("danpung_mode");
        if ("usb".equals(danpungMode) || "invalid".equals(danpungMode) || "sta".equals(danpungMode) || "missing".equals(danpungMode))
            return new Report(State.FAILED, "danpung-mismatch", false);
        if ("진행_중".equals(values.get("aa_wake"))) return new Report(State.IDLE, "aa-wake", false);
        return new Report(State.IDLE, "idle", false);
    }

    private static boolean isYes(Map<String, String> values, String key) { return "yes".equals(values.get(key)); }

    /** The built-in Wi-Fi. apOn null: Android's hotspot switch couldn't be read. */
    static Report stock(boolean chip, Boolean apOn, long nowSeconds) {
        if (apOn == null) return new Report(State.UNKNOWN, "stock-unread", false);
        if (apOn) return new Report(State.READY, "stock", false);
        boolean early = nowSeconds < STOCK_START_SECONDS;
        if (chip) return early ? new Report(State.WAITING, "stock-start", false) : new Report(State.FAILED, "stock-off", false);
        return early ? new Report(State.WAITING, "stock-find", false) : new Report(State.UNRECOGNIZED, "stock-none", false);
    }

    private static boolean chipSeen() {
        String[] devices = new File(SDIO).list();
        return (devices != null && devices.length > 0) || new File(WLAN_INTERFACE).exists();
    }

    /** WifiManager.isWifiApEnabled (hidden on 4.4): any failure, a missing service included, is null. */
    private Boolean stockApOn() {
        try {
            Object wifi = context.getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) return null;
            return (Boolean) wifi.getClass().getMethod("isWifiApEnabled").invoke(wifi);
        } catch (Exception | LinkageError ignored) {
            return null;
        }
    }

    /** The tap's line when nothing is wrong. */
    static String ok(Report r) {
        return "모든 연결이 정상입니다.";
    }

    /** What the AP icon's tap shows: only what is not right, in plain words with what to do. Empty when all is well. */
    static List<String> problems(Report r, int carplayLinks) {
        List<String> lines = new ArrayList<>();
        if (carplayLinks > 0 || "connected".equals(r.reason)) return lines;
        if (r.state == State.READY) lines.add(IDLE_MESSAGE);   // 내장 핫스팟은 켜졌지만 연결된 휴대폰이 없음
        else lines.add(reason(r));
        return lines;
    }

    private static final String IDLE_MESSAGE = "핫스팟은 정상이지만 휴대폰이 연결되지 않았습니다.";

    private static String reason(Report r) {
        switch (r.reason) {
            case "idle": return IDLE_MESSAGE;
            case "aa-wake": return "핫스팟은 정상입니다. Android Auto 연결을 요청하고 있습니다.";
            case "driver-missing": return "단풍전용와이파이드라이버가 설치되지 않았습니다.";
            case "driver-start": return "동글 드라이버를 올리는 중입니다. 잠시 기다려주세요.";
            case "driver-failed": return "동글은 꽂혀 있지만 Wi-Fi로 인식되지 않았습니다. 드라이버 상태를 확인해주세요.";
            case "driver-off": return "드라이버가 연속으로 실패해 쉬고 있습니다. NEMESIS의 드라이버 설정에서 다시 시도해주세요.";
            case "dongle-absent": return "지원하는 동글이 감지되지 않았습니다.";
            case "dongle-replug": return "동글을 뺐다가 다시 꽂아주세요.";
            case "daemon-start": return "핫스팟 서비스를 시작하는 중입니다. 잠시 기다려주세요.";
            case "daemon-stopped": return "핫스팟 서비스가 멈췄습니다. 드라이버 상태를 확인해주세요.";
            case "status-wait": return "핫스팟 상태를 읽는 중입니다. 잠시 기다려주세요.";
            case "status-old": return "핫스팟 상태가 갱신되지 않습니다. 시동을 켜기 전이라면 정상이며, 시동을 켠 뒤에도 이러면 드라이버 상태를 확인해주세요.";
            case "ignition-off": return "시동이 꺼져 있어 핫스팟을 꺼 두었습니다.";
            case "ap-start": return "핫스팟을 켜는 중입니다. 잠시 기다려주세요.";
            case "ap-off": return "핫스팟이 꺼져 있습니다. 드라이버 상태를 확인해주세요.";
            case "ap-mode": return "핫스팟을 무선 프로젝션용으로 바꾸는 중입니다. 잠시 기다려주세요.";
            case "ap-mode-wrong": return "핫스팟이 무선 프로젝션용으로 켜지지 않았습니다. 드라이버 상태를 확인해주세요.";
            case "ap-failed": return "핫스팟을 켜지 못했습니다. 드라이버 상태를 확인해주세요.";
            case "danpung-missing": return "핫스팟은 정상이지만 단풍이 설치되지 않았습니다.";
            case "danpung-mismatch": return "단풍이 이 핫스팟을 사용하지 못하고 있습니다. 단풍 앱의 진단을 확인해주세요.";
            case "stock-start": return "내장 Wi-Fi를 켜는 중입니다. 잠시 기다려 주세요.";
            case "stock-find": return "내장 Wi-Fi를 찾는 중입니다. 잠시 기다려 주세요.";
            case "stock-off": return "내장 Wi-Fi가 꺼져 있습니다. 차량을 다시 시작해 주세요.";
            case "stock-none": return "내장 Wi-Fi가 인식되지 않았습니다.";
            case "stock-unread": return "내장 Wi-Fi 상태를 읽을 수 없습니다.";
            default: return r.state.description();
        }
    }

    /** Established TCP 7000 (wireless CarPlay) sockets in /proc/net/tcp and tcp6 lines. */
    static int carplayLinks(Iterable<String> lines) {
        int count = 0;
        for (String line : lines) {
            String[] f = line.trim().split("\\s+");
            if (f.length > 3 && f[1].endsWith(":1B58") && "01".equals(f[3])) count++;
        }
        return count;
    }

    /** -1 when neither table can be read: then the tap says nothing about CarPlay. */
    static int carplayLinks() {
        List<String> lines = new ArrayList<>();
        boolean read = false;
        for (String file : new String[]{"/proc/net/tcp", "/proc/net/tcp6"}) {
            try (BufferedReader in = new BufferedReader(new FileReader(file))) {
                for (String line; (line = in.readLine()) != null; ) lines.add(line);
                read = true;
            } catch (IOException ignored) { /* no IPv6 table on this kernel */ }
        }
        return read ? carplayLinks(lines) : -1;
    }
}
