package io.github.skystory.quickhomelauncher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * "부팅 빠르게(실험)"에서 root 권한이 필요한 부분. package/bin/boot-boost.sh 가 app_process 로 실행하고, 할 일을 마치면 끝난다.
 * 결과는 "result=done|skip|fail 설명" 한 줄로 알린다. boot 만 그 앞에 부팅 뒤 지난 시간과 시계를 적는다. 순정 파일은 바꾸지 않는다.
 *
 * boot     : 부팅 때마다 NEMESIS 서비스가 한 번 실행한다. 할 일은 NEMESIS 설정(SETTINGS), 앱 목록은 앱이 적어 둔 APPS 에서 읽는다.
 *   블루투스 먼저 깨우기 — 순정 블루투스 앱은 부팅 알림(BOOT_COMPLETED)을 앱 수십 개와 한 줄로 서서 받는다. 블루투스가 켜지자마자
 *     그 앱에만 같은 알림을 앞줄로 먼저 보낸다. 순정 차례에 같은 알림을 한 번 더 받는다.
 *   덜 급한 앱 천천히 시작 — 순정이 부팅 알림을 보내기 전에 고른 앱의 부팅 수신부를 잠깐 꺼서 줄에서 빼고,
 *     부팅 90초 뒤 하나씩 다시 켜면서 같은 알림을 보낸다. 끄기 전에 적어 두므로 도중에 전원이 끊겨도 다음 부팅에 되돌린다.
 * quiet    : 고른 순정 설정 앱이 부팅 때 설정 검색 목록을 만들려고 뜨지 않게 검색 수신부만 끈다(pm disable 과 같음).
 *   고르지 않은 앱은 이 프로그램이 껐던 것만 처음 상태로 되돌린다.
 * report   : 이번 부팅의 결과를 알려 주고, 되돌리지 못한 수신부가 남았으면 되돌린다.
 * restore  : 이 프로그램이 끈 것을 모두 되돌린다(패키지를 지우거나 업데이트할 때).
 * check    : 실행할 수 있는지만 확인한다. 처음 한 번 걸리는 준비(dex 최적화)를 부팅 전에 끝내는 역할도 한다.
 */
public final class BootBoostRoot {
    static final String RUN_DIR = "/data/local/tmp/Quick-Home-Launcher";
    static final String SETTINGS = PackageSettings.FILE;
    static final String APPS = "/data/data/io.github.skystory.quickhomelauncher/files/" + BootApps.FILE_NAME;
    static final String APPS_BEFORE_UPDATE = RootCommand.PACKAGE_DIR + "/" + BootApps.FILE_NAME;
    static final String QUIET_RECORD = RUN_DIR + "/quiet-receivers";              // 우리가 끈 수신부. 한 줄에 "패키지/클래스"
    static final String SLOW_RECORD = RUN_DIR + "/slow-receivers";                // 잠깐 끈 수신부. 한 줄에 "패키지/클래스=원래 상태"
    static final String BOOT_RESULT = RUN_DIR + "/boot-result";
    static final String BOOT_MARK = "/dev/.quick-home-boot-boost";                // 이번 부팅에 이미 함(/dev 는 부팅마다 비워짐)
    /** 드라이버 패키지에도 같은 기능이 있다. 그쪽이 켜져 있으면 두 번 보내지 않게 맡긴다. */
    static final String DRIVER_APP = "/data/nemesis/apps/Danpung-Only-WiFidriver/NEMESIS.data";
    static final String DRIVER_SETTINGS = "/data/nemesis/settings/Danpung-Only-WiFidriver";
    static final String DRIVER_MARK = "/dev/.danpungwifi-bt-early";

    static final String BLUETOOTH_SETTINGS_APP = "com.android.btsettings";
    static final String[] BLUETOOTH_APPS = {"com.android.bluetooth", BLUETOOTH_SETTINGS_APP};
    static final String KNOWN_BLUETOOTH_RECEIVER = BLUETOOTH_SETTINGS_APP + "/com.android.settings2.bluetooth.BluetoothService$ServiceStarter";
    static final String[] QUIET_RECEIVERS = {                                     // DN8 하이브리드 실차 로그에서 확인한 이름
        "com.android.settingscommon/com.android.settingscommon.receivers.SearchReceiver",
        "com.android.settings/com.android.settings.receivers.SearchReceiver",
        "com.android.soundsettings/com.android.soundsettings.receivers.SearchReceiver",
        "com.android.buttonsettings/com.android.buttonsettings.receivers.SearchReceiver",
        "com.android.generalsettings/com.android.generalsettings.receivers.SearchReceiver"};

    /** 이 앱이 뜨면 안드로이드가 준비를 마친 것이다. 그 전에 수신부 상태를 바꾸면 시스템 서비스가 오류를 낼 수 있다. */
    static final String SYSTEM_READY_APP = "com.android.systemui";
    static final long START_LIMIT_MS = 40000L, GIVE_UP_MS = 45000L, POLL_MS = 300L;
    static final long SLOW_START_AT_MS = 90000L, SLOW_GAP_MS = 2000L, REPORT_RESTORE_AFTER_MS = 150000L;
    static final int POWER_ON = 0;
    static final int STATE_DEFAULT = 0, STATE_ENABLED = 1, STATE_DISABLED = 2, STATE_DISABLED_USER = 3, STATE_DISABLED_UNTIL_USED = 4, STATE_MISSING = -1;

    /** 시험에서 바꿔 끼울 수 있게 차에 묻고 시키는 일을 모아 둔다. */
    interface Device {
        long sinceBootMs();
        void pause(long ms) throws InterruptedException;
        boolean bootCompleted();
        /** 0: 시동 켜짐, 음수: 모름, 그 밖: 꺼짐·대기 */
        int power();
        boolean bluetoothOn();
        boolean running(String packageName);
        boolean exists(String path);
        List<String> lines(String path);
        void write(String path, List<String> lines) throws IOException;
        void delete(String path);
        /** 부팅 알림을 받는 켜져 있는 수신부("패키지/클래스") 모두, 순정이 보내는 차례대로 */
        List<String> bootReceivers() throws Exception;
        /** first: 앞줄로 보낸다 */
        void sendBootCompleted(String receiver, boolean first) throws Exception;
        /** STATE_MISSING: 이 차에 없는 수신부 */
        int receiverState(String receiver) throws Exception;
        void setReceiverState(String receiver, int state) throws Exception;
    }

    public static void main(String[] args) { finish(args.length > 0 ? args[0] : "", new Car()); }

    /** 일을 하고 결과 한 줄을 남긴 뒤 끝낸다. HomeRoot 도 함께 쓴다. */
    static void finish(String mode, Object device) {
        String result;
        try {
            result = device instanceof HomeRoot.Device ? HomeRoot.run(mode, (HomeRoot.Device)device) : run(mode, (Device)device);
        } catch (Throwable failed) {
            result = "fail " + reason(failed);
        }
        // 부팅 때의 출력은 앱이 읽지 않고 서비스 로그에만 남으므로 때를 앞에 적는다. 나머지는 앱이 "result=" 로 시작하는 줄을 읽는다
        String time = "boot".equals(mode) ? logTime(android.os.SystemClock.elapsedRealtime(), System.currentTimeMillis()) : "";
        try { new PrintStream(System.out, true, "UTF-8").println(time + "result=" + result); }
        catch (java.io.UnsupportedEncodingException impossible) { System.out.println(time + "result=" + result); }
        System.exit(result.startsWith("fail") ? 1 : 0);
    }

    static String run(String mode, Device device) throws Exception {
        if ("boot".equals(mode)) return boot(device);
        if ("report".equals(mode)) return report(device);
        if ("quiet".equals(mode)) return quiet(device, PackageSettings.words(setting(device, PackageSettings.BOOT_QUIET)));
        if ("restore".equals(mode)) {
            String quiet = quiet(device, new ArrayList<String>()), slow = restoreSlow(device);
            return (quiet.startsWith("fail") || slow.startsWith("fail") ? "fail " : "done ") + quiet + " / " + slow;
        }
        if ("check".equals(mode)) return "done 준비됨";
        return "fail 알 수 없는 명령: " + mode;
    }

    // ------------------------------------------------------------- 부팅 때 하는 일

    static String boot(Device device) throws Exception {
        if (device.sinceBootMs() >= START_LIMIT_MS || device.exists(BOOT_MARK)) return "skip 부팅 중에 처음 켜진 것이 아님";
        device.write(BOOT_MARK, new ArrayList<String>());
        device.delete(BOOT_RESULT);

        List<String> slowApps = new ArrayList<String>();
        boolean slowChosen = "1".equals(setting(device, PackageSettings.BOOT_SLOW));
        if (slowChosen)
            slowApps = BootApps.slow(BootApps.parse(device.lines(device.exists(APPS) ? APPS : APPS_BEFORE_UPDATE)));
        List<String> results = new ArrayList<String>();
        // 지난 부팅에 되돌리지 못한 것이 있으면 이번에 고른 앱이 없어도 되돌린다
        boolean slow = !slowApps.isEmpty() || !device.lines(SLOW_RECORD).isEmpty();
        if (slow) results.add("덜 급한 앱 천천히 시작: " + step(device, true, slowApps));
        else if (slowChosen) results.add("덜 급한 앱 천천히 시작: skip 고른 앱이 없음");
        if ("1".equals(setting(device, PackageSettings.BOOT_BLUETOOTH))) results.add("블루투스 먼저 깨우기: " + step(device, false, null));
        device.write(BOOT_RESULT, results);
        if (slow) {
            results.add("덜 급한 앱 천천히 시작: " + releaseSlow(device));
            device.write(BOOT_RESULT, results);
        }
        return "done " + logText(device, slow || slowChosen, results);
    }

    /** 서비스 로그(boot-boost.log)에 남길 항목별 결과. 끈 항목도 적어 무엇을 하지 않았는지 알 수 있게 한다. */
    private static String logText(Device device, boolean slowReported, List<String> results) {
        List<String> items = new ArrayList<String>(results);
        if (!slowReported) items.add("덜 급한 앱 천천히 시작: 끔");
        if (!"1".equals(setting(device, PackageSettings.BOOT_BLUETOOTH))) items.add("블루투스 먼저 깨우기: 끔");
        items.add("덜 급한 앱 쉬게 하기: " + quietText(device, PackageSettings.words(setting(device, PackageSettings.BOOT_QUIET))));
        StringBuilder text = new StringBuilder();
        for (String item : items) text.append(text.length() == 0 ? "" : " | ").append(item);
        return text.toString();
    }

    /** 부팅 때는 바꾸지 않고 지금 상태만 읽는다. 바꾸는 일은 앱이 quiet 로 따로 시킨다. */
    private static String quietText(Device device, List<String> wanted) {
        if (wanted.isEmpty()) return "끔";
        int present = 0, resting = 0;
        try {
            for (String receiver : QUIET_RECEIVERS) {
                int state = wanted.contains(quietName(receiver)) ? device.receiverState(receiver) : STATE_MISSING;
                if (state != STATE_MISSING) present++;
                if (isDisabled(state)) resting++;
            }
        } catch (Exception failed) { return "fail " + reason(failed); }
        return (resting == present ? "done " : "fail ") + "고른 앱 " + present + "개 가운데 " + resting + "개가 쉬는 중";
    }

    /** "부팅 뒤 92.4초, 시계 2027-01-01 08:12:33, ". 부팅 직후에는 시계가 2015-01-01 이라 지난 시간을 앞에 적는다. */
    static String logTime(long sinceBootMs, long clockMs) {
        return "부팅 뒤 " + seconds(sinceBootMs) + "초, 시계 " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(clockMs)) + ", ";
    }

    private static String setting(Device device, String key) {
        for (String line : device.lines(SETTINGS)) if (line.startsWith(key + "=")) return line.substring(key.length() + 1);
        return "";
    }

    /** 하나가 실패해도 나머지는 이어서 한다. 특히 꺼 둔 수신부는 꼭 되돌려야 한다. */
    private static String step(Device device, boolean hold, List<String> slowApps) throws InterruptedException {
        try { return hold ? holdSlow(device, slowApps) : wakeBluetooth(device); }
        catch (InterruptedException stopped) { throw stopped; }
        catch (Exception failed) { return "fail " + reason(failed); }
    }

    static String report(Device device) throws Exception {
        List<String> results = device.lines(BOOT_RESULT);
        if (device.sinceBootMs() >= REPORT_RESTORE_AFTER_MS && !device.lines(SLOW_RECORD).isEmpty())
            results.add("남은 앱 되돌리기: " + releaseSlow(device));
        StringBuilder text = new StringBuilder();
        for (String result : results) text.append(text.length() == 0 ? "" : " | ").append(result);
        return text.length() == 0 ? "fail 이번 부팅의 결과가 없음(부팅 서비스가 돌지 않음)" : "done " + text;
    }

    // ------------------------------------------------------------- 덜 급한 앱 천천히 시작

    /** 고른 앱의 부팅 수신부를 순정이 알림을 보내기 전에 끈다. 늦었으면 이번 부팅은 건드리지 않는다. */
    static String holdSlow(Device device, List<String> apps) throws Exception {
        while (!device.running(SYSTEM_READY_APP)) {
            if (device.sinceBootMs() >= START_LIMIT_MS) return "skip 시스템이 준비되기를 기다리다 그만둠";
            device.pause(POLL_MS);
        }
        if (device.bootCompleted()) return "skip 순정이 이미 부팅 알림을 보냄";
        long startedAt = device.sinceBootMs();
        List<String> record = device.lines(SLOW_RECORD), added = new ArrayList<String>();
        if (!apps.isEmpty()) {
            for (String receiver : device.bootReceivers()) {
                if (!apps.contains(packageOf(receiver))) continue;
                int state = device.receiverState(receiver);
                if (state == STATE_DEFAULT || state == STATE_ENABLED) added.add(receiver + "=" + state);
            }
        }
        if (!added.isEmpty()) {
            record.removeAll(added);
            record.addAll(added);
            device.write(SLOW_RECORD, record);                        // 먼저 적는다. 도중에 전원이 끊겨도 되돌릴 수 있게
        }
        int held = 0;
        StringBuilder failed = new StringBuilder();
        for (String entry : added) {
            if (device.bootCompleted()) { failed.append(", 순정 알림이 시작되어 멈춤"); break; }
            String receiver = receiverOf(entry);
            try { device.setReceiverState(receiver, STATE_DISABLED); held++; }
            catch (Exception refused) { failed.append(", ").append(packageOf(receiver)).append(" 실패: ").append(reason(refused)); }
        }
        return "done 부팅 뒤 " + seconds(startedAt) + "초에 수신부 " + held + "개를 뒤로 미룸" + failed;
    }

    /** 정해진 때가 되면 하나씩 다시 켜고, 못 받은 부팅 알림을 보낸다. */
    static String releaseSlow(Device device) throws Exception {
        List<String> record = device.lines(SLOW_RECORD), left = new ArrayList<String>(record);
        if (record.isEmpty()) return "skip 깨울 앱이 없음";
        while (device.sinceBootMs() < SLOW_START_AT_MS) device.pause(Math.min(5000L, SLOW_START_AT_MS - device.sinceBootMs()));
        long startedAt = device.sinceBootMs();
        StringBuilder woken = new StringBuilder(), failed = new StringBuilder();
        for (String entry : record) {
            String receiver = receiverOf(entry);
            try {
                boolean wasHeld = restore(device, entry);
                left.remove(entry);
                if (left.isEmpty()) device.delete(SLOW_RECORD); else device.write(SLOW_RECORD, left);
                if (!wasHeld) continue;                              // 끄지 못한 앱은 순정 차례에 이미 받았다
                device.sendBootCompleted(receiver, false);
                woken.append(woken.length() == 0 ? "" : ", ").append(packageOf(receiver));
                device.pause(SLOW_GAP_MS);
            } catch (InterruptedException stopped) { throw stopped; }
            catch (Exception refused) { failed.append(", ").append(packageOf(receiver)).append(" 실패: ").append(reason(refused)); }
        }
        return (left.isEmpty() ? "done" : "fail") + " 부팅 뒤 " + seconds(startedAt) + "~" + seconds(device.sinceBootMs()) + "초에 깨움: "
                + (woken.length() == 0 ? "(없음)" : woken) + failed;
    }

    /** 부팅 알림은 보내지 않고 되돌리기만 한다. */
    static String restoreSlow(Device device) throws Exception {
        List<String> left = new ArrayList<String>();
        StringBuilder failed = new StringBuilder();
        for (String entry : device.lines(SLOW_RECORD)) {
            try { restore(device, entry); }
            catch (Exception refused) { left.add(entry); failed.append(", ").append(reason(refused)); }
        }
        if (left.isEmpty()) device.delete(SLOW_RECORD); else device.write(SLOW_RECORD, left);
        return left.isEmpty() ? "done 미뤄 둔 앱을 되돌림" : "fail 되돌리지 못한 앱 " + left.size() + "개" + failed;
    }

    /** 우리가 꺼 둔 상태일 때만 원래 상태로 바꾼다. 꺼져 있었으면 true. 없는 앱과 망가진 줄은 건너뛴다. */
    private static boolean restore(Device device, String entry) throws Exception {
        String receiver = receiverOf(entry);
        if (receiver.indexOf('/') <= 0 || device.receiverState(receiver) != STATE_DISABLED) return false;
        device.setReceiverState(receiver, entry.endsWith("=" + STATE_ENABLED) ? STATE_ENABLED : STATE_DEFAULT);
        return true;
    }

    private static String receiverOf(String entry) { return entry.contains("=") ? entry.substring(0, entry.lastIndexOf('=')) : entry; }

    // ------------------------------------------------------------- 블루투스 먼저 깨우기

    static String wakeBluetooth(Device device) throws Exception {
        if (driverHandles(device)) return "skip 드라이버 패키지의 같은 기능이 켜져 있어 맡김";
        String waitingFor, waitedFor = "";
        while (true) {
            waitingFor = waitingFor(device);
            if (waitingFor.isEmpty()) break;
            waitedFor = "(" + waitingFor + " 기다림)";
            if (device.sinceBootMs() >= GIVE_UP_MS) return "skip 부팅 뒤 " + GIVE_UP_MS / 1000 + "초까지 " + waitingFor + " 기다리다 그만둠";
            device.pause(POLL_MS);
        }
        long readyAt = device.sinceBootMs();
        if (device.running(BLUETOOTH_SETTINGS_APP)) return "skip 순정이 이미 블루투스 설정 앱을 띄움(부팅 뒤 " + seconds(readyAt) + "초)";
        if (device.exists(DRIVER_MARK)) return "skip 드라이버 패키지가 먼저 보냄";

        List<String> receivers = bluetoothReceivers(device);
        long sentAt = device.sinceBootMs();
        StringBuilder sent = new StringBuilder();
        int failures = 0;
        for (String receiver : receivers) {
            if (sent.length() > 0) sent.append(", ");
            sent.append(packageOf(receiver));
            try { device.sendBootCompleted(receiver, true); }
            catch (Exception failed) { failures++; sent.append("(실패: ").append(reason(failed)).append(')'); }
        }
        return (failures == receivers.size() ? "fail" : "done") + " 부팅 뒤 " + seconds(sentAt) + "초에 먼저 깨움" + waitedFor + ": " + sent;
    }

    /** 아직 기다릴 것이 있으면 그 이름, 다 됐으면 빈 문자열. 가벼운 확인부터 한다. */
    private static String waitingFor(Device device) {
        if (!device.bootCompleted()) return "부팅이 끝나기를";
        int power = device.power();
        if (power != POWER_ON && power >= 0) return "시동이 켜지기를";
        return device.bluetoothOn() ? "" : "블루투스가 켜지기를";
    }

    private static boolean driverHandles(Device device) {
        return device.exists(DRIVER_APP) && device.lines(DRIVER_SETTINGS).contains("bt-early=1");
    }

    private static List<String> bluetoothReceivers(Device device) {
        List<String> receivers = new ArrayList<String>();
        try {
            for (String receiver : device.bootReceivers())
                if (Arrays.asList(BLUETOOTH_APPS).contains(packageOf(receiver))) receivers.add(receiver);
        } catch (Exception unavailable) { /* 아래의 알려진 이름을 쓴다 */ }
        if (receivers.isEmpty()) receivers.add(KNOWN_BLUETOOTH_RECEIVER);
        return receivers;
    }

    // ------------------------------------------------------------- 덜 급한 앱 쉬게 하기

    /** wanted: 쉬게 할 앱(QUIET_RECEIVERS 패키지 이름의 마지막 부분). 나머지는 우리가 끈 것만 되돌린다. */
    static String quiet(Device device, List<String> wanted) throws Exception {
        int alreadyQuiet = 0;
        List<String> recorded = quietRecord(device), toDisable = new ArrayList<String>(), toRestore = new ArrayList<String>();
        for (String receiver : QUIET_RECEIVERS) {
            boolean chosen = wanted.contains(quietName(receiver));
            int state = chosen || recorded.contains(receiver) ? device.receiverState(receiver) : STATE_MISSING;
            if (state == STATE_MISSING) recorded.remove(receiver);
            else if (chosen) { if (isDisabled(state)) alreadyQuiet++; else toDisable.add(receiver); }
            else if (state == STATE_DISABLED) toRestore.add(receiver);
            else recorded.remove(receiver);                            // 그사이 다른 곳에서 켰다
        }
        for (String receiver : toDisable) if (!recorded.contains(receiver)) recorded.add(receiver);
        writeRecord(device, recorded);                                 // 먼저 적는다. 도중에 꺼져도 되돌릴 수 있게

        StringBuilder failed = new StringBuilder();
        int disabled = 0, restored = 0;
        for (String receiver : toDisable) {
            try { device.setReceiverState(receiver, STATE_DISABLED); disabled++; }
            catch (Exception refused) { failed.append(", ").append(packageOf(receiver)).append(" 실패: ").append(reason(refused)); }
        }
        for (String receiver : toRestore) {
            try { device.setReceiverState(receiver, STATE_DEFAULT); recorded.remove(receiver); restored++; }
            catch (Exception refused) { failed.append(", ").append(packageOf(receiver)).append(" 되돌리기 실패: ").append(reason(refused)); }
        }
        writeRecord(device, recorded);
        return (failed.length() > 0 ? "fail " : "done ") + disabled + "개를 쉬게 하고 " + restored + "개를 되돌림" + (alreadyQuiet > 0 ? "(이미 쉬던 앱 " + alreadyQuiet + "개)" : "") + failed;
    }

    private static void writeRecord(Device device, List<String> recorded) throws IOException {
        if (recorded.isEmpty()) device.delete(QUIET_RECORD);
        else if (!recorded.equals(device.lines(QUIET_RECORD))) device.write(QUIET_RECORD, recorded);
    }

    /** com.android.soundsettings/… → soundsettings. NEMESIS 설정의 선택 값과 같다. */
    static String quietName(String receiver) { String name = packageOf(receiver); return name.substring(name.lastIndexOf('.') + 1); }

    static boolean isDisabled(int state) {
        return state == STATE_DISABLED || state == STATE_DISABLED_USER || state == STATE_DISABLED_UNTIL_USED;
    }

    /** 아는 이름만 받아들인다. 기록이 망가져도 다른 앱을 건드리지 않게 */
    private static List<String> quietRecord(Device device) {
        List<String> recorded = new ArrayList<String>(), lines = device.lines(QUIET_RECORD);
        for (String receiver : QUIET_RECEIVERS) if (lines.contains(receiver)) recorded.add(receiver);
        return recorded;
    }

    static String packageOf(String receiver) { int slash = receiver.indexOf('/'); return slash < 0 ? receiver : receiver.substring(0, slash); }
    static String classOf(String receiver) { return receiver.substring(receiver.indexOf('/') + 1); }
    private static String seconds(long milliseconds) { return String.format(Locale.US, "%.1f", milliseconds / 1000.0); }

    static String reason(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof InvocationTargetException && cause.getCause() != null) cause = cause.getCause();
        return String.valueOf(cause).replace('\n', ' ');
    }

    // ------------------------------------------------------------- 실제 차(안드로이드 4.4 시스템 서비스)

    /** 앱 문맥이 없는 root 프로세스라 시스템 서비스를 바인더로 직접 부른다. */
    private static final class Car implements Device {
        private static final String BOOT_COMPLETED = "android.intent.action.BOOT_COMPLETED";
        private static final int FLAG_RECEIVER_FOREGROUND = 0x10000000, GET_DISABLED_COMPONENTS = 0x200, DONT_KILL_APP = 1;
        private static final int OWNER_USER = 0, NO_APP_OP = -1;
        private Object bluetoothManager;

        @Override public long sinceBootMs() { return android.os.SystemClock.elapsedRealtime(); }
        @Override public void pause(long ms) throws InterruptedException { Thread.sleep(ms); }
        @Override public boolean bootCompleted() { return "1".equals(LauncherApplication.systemProperty("sys.boot_completed")); }

        @Override public int power() {
            android.os.Parcel request = android.os.Parcel.obtain(), response = android.os.Parcel.obtain();
            try {
                android.os.IBinder service = binder("com.hkmc.micom.power");
                if (service == null) return -1;
                request.writeInterfaceToken("com.hkmc.power.IMicomPowerService");
                if (!service.transact(1, request, response, 0)) return -1;
                response.readException();
                return response.readInt();
            } catch (Exception unavailable) {
                return -1;
            } finally {
                request.recycle();
                response.recycle();
            }
        }

        @Override public boolean bluetoothOn() {
            try {
                if (bluetoothManager == null) bluetoothManager = service("bluetooth_manager", "android.bluetooth.IBluetoothManager");
                return Boolean.TRUE.equals(Class.forName("android.bluetooth.IBluetoothManager").getMethod("isEnabled").invoke(bluetoothManager));
            } catch (Exception notReady) {
                return false;
            }
        }

        @Override public boolean running(String packageName) {
            File[] processes = new File("/proc").listFiles();
            if (processes == null) return false;
            for (File process : processes) {
                if (!Character.isDigit(process.getName().charAt(0))) continue;
                List<String> command = lines(process.getPath() + "/cmdline");
                if (!command.isEmpty() && command.get(0).split("\0", 2)[0].equals(packageName)) return true;
            }
            return false;
        }

        @Override public boolean exists(String path) { return new File(path).exists(); }

        @Override public List<String> lines(String path) {
            List<String> lines = new ArrayList<String>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"), 1024)) {
                for (String line; (line = reader.readLine()) != null; ) if (!line.trim().isEmpty()) lines.add(line.trim());
            } catch (IOException missing) { /* 없으면 빈 목록 */ }
            return lines;
        }

        @Override public void write(String path, List<String> lines) throws IOException {
            StringBuilder text = new StringBuilder();
            for (String line : lines) text.append(line).append('\n');
            File target = new File(path), temporary = new File(path + ".tmp");
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(text.toString().getBytes("UTF-8"));
                output.getFD().sync();
            }
            if (!temporary.renameTo(target)) throw new IOException("쓰지 못함: " + path);
        }

        @Override public void delete(String path) { new File(path).delete(); }

        @Override public List<String> bootReceivers() throws Exception {
            Class<?> packageManager = Class.forName("android.content.pm.IPackageManager");
            List<?> resolved = (List<?>)packageManager.getMethod("queryIntentReceivers", android.content.Intent.class, String.class, int.class, int.class)
                    .invoke(packages(), new android.content.Intent(BOOT_COMPLETED), null, 0, OWNER_USER);
            List<String> receivers = new ArrayList<String>();
            for (Object item : resolved) {
                android.content.pm.ActivityInfo receiver = ((android.content.pm.ResolveInfo)item).activityInfo;
                receivers.add(receiver.packageName + "/" + receiver.name);
            }
            return receivers;
        }

        /** `am broadcast` 와 같은 요청. 명령을 따로 띄우지 않아 부팅 직후의 부담이 적다. */
        @Override public void sendBootCompleted(String receiver, boolean first) throws Exception {
            android.content.Intent intent = new android.content.Intent(BOOT_COMPLETED);
            intent.setClassName(packageOf(receiver), classOf(receiver));
            if (first) intent.addFlags(FLAG_RECEIVER_FOREGROUND);
            intent.putExtra("android.intent.extra.user_handle", OWNER_USER);     // 순정이 붙이는 값과 같게
            Object activityManager = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
            for (Method method : Class.forName("android.app.IActivityManager").getMethods()) {
                if (!method.getName().equals("broadcastIntent") || method.getParameterTypes().length != 12) continue;
                // caller, intent, resolvedType, resultTo, resultCode, resultData, resultExtras, requiredPermission, appOp, ordered, sticky, userId
                Object code = method.invoke(activityManager, null, intent, null, null, 0, null, null, null, NO_APP_OP, false, false, OWNER_USER);
                if (!Integer.valueOf(0).equals(code)) throw new IllegalStateException("broadcastIntent 결과 " + code);
                return;
            }
            throw new NoSuchMethodException("broadcastIntent");
        }

        @Override public int receiverState(String receiver) throws Exception {
            Class<?> packageManager = Class.forName("android.content.pm.IPackageManager");
            android.content.ComponentName name = new android.content.ComponentName(packageOf(receiver), classOf(receiver));
            Object info = packageManager.getMethod("getReceiverInfo", android.content.ComponentName.class, int.class, int.class)
                    .invoke(packages(), name, GET_DISABLED_COMPONENTS, OWNER_USER);
            if (info == null) return STATE_MISSING;
            return (Integer)packageManager.getMethod("getComponentEnabledSetting", android.content.ComponentName.class, int.class)
                    .invoke(packages(), name, OWNER_USER);
        }

        @Override public void setReceiverState(String receiver, int state) throws Exception {
            android.content.ComponentName name = new android.content.ComponentName(packageOf(receiver), classOf(receiver));
            Class.forName("android.content.pm.IPackageManager")
                    .getMethod("setComponentEnabledSetting", android.content.ComponentName.class, int.class, int.class, int.class)
                    .invoke(packages(), name, state, DONT_KILL_APP, OWNER_USER);
        }

        private static Object packages() throws Exception { return service("package", "android.content.pm.IPackageManager"); }
    }

    private static android.os.IBinder binder(String serviceName) throws Exception {
        return (android.os.IBinder)Class.forName("android.os.ServiceManager").getMethod("checkService", String.class).invoke(null, serviceName);
    }

    static Object service(String serviceName, String interfaceName) throws Exception {
        android.os.IBinder binder = binder(serviceName);
        if (binder == null) throw new IllegalStateException(serviceName + " 서비스 없음");
        return Class.forName(interfaceName + "$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
    }
}
