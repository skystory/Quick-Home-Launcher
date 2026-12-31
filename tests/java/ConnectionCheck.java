package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** 폰 연결 시간 재기, 늦은 연결 판단, 부팅별 비교, USB 메모리 찾기 */
public final class ConnectionCheck {
    private static final String AUTO = "Android Auto";
    private static int checks;

    private static void check(boolean passed, String what) {
        if (!passed) throw new AssertionError(what);
        checks++;
    }
    private static void eq(Object expected, Object value) { check(expected.equals(value), "expected " + expected + ", got " + value); }

    private static void tracker() {
        ConnectionTracker normal = new ConnectionTracker();                       // 실차 12-31 06:46 부팅
        normal.observe(17000, false, "");
        check(!normal.waiting() && !normal.bothConnected(), "연결 전");
        normal.observe(35000, true, "");
        check(normal.waiting() && !normal.late(94999), "기다리는 중");
        normal.observe(42000, true, AUTO);
        check(normal.bothConnected() && !normal.waiting() && !normal.late(200000), "연결됨");
        eq(35000L, normal.firstBluetoothMs); eq(42000L, normal.firstProjectionMs); eq(AUTO, normal.firstProjection);
        normal.observe(106000, true, "");
        check(!normal.late(900000), "쓰다가 끊은 것은 늦은 것이 아님");
        normal.observe(110000, false, ""); normal.observe(113000, true, "");
        check(!normal.late(172000) && normal.late(173000), "블루투스가 다시 연결되면 새로 셈");
        eq(35000L, normal.firstBluetoothMs);

        ConnectionTracker stuck = new ConnectionTracker();                        // 실차 12-30 14:33 부팅: 블루투스만 연결됨
        stuck.observe(32000, true, "");
        for (long now = 35000; now < 92000; now += 3000) { stuck.observe(now, true, ""); check(!stuck.late(now), "아직 1분 전"); }
        check(stuck.late(92000), "1분이 지남"); eq(60000L, stuck.waitedMs(92000));
        stuck.restartWaiting(400000);                                             // 시동이 꺼져 있었다
        check(!stuck.late(459999) && stuck.late(460000), "시동을 켠 뒤부터 다시 셈");
        stuck.observe(461000, true, AUTO);
        check(!stuck.late(900000) && stuck.waitedMs(900000) == 0, "늦게라도 연결됨");

        ConnectionTracker projectionFirst = new ConnectionTracker();
        projectionFirst.observe(40000, false, AUTO);
        check(!projectionFirst.waiting() && !projectionFirst.bothConnected(), "프로젝션이 먼저");
        projectionFirst.observe(43000, true, AUTO);
        check(projectionFirst.bothConnected() && !projectionFirst.waiting(), "블루투스가 나중");
        projectionFirst.observe(50000, true, ""); check(!projectionFirst.waiting(), "이미 한 번 연결됨");
        projectionFirst.restartWaiting(60000); check(!projectionFirst.waiting(), "기다리지 않을 때는 그대로");
    }

    private static ConnectionHistory.Boot boot(long bluetooth, long projection, String boost) {
        return new ConnectionHistory.Boot("2026-12-31 06:46", "1.10.0", bluetooth, projection, projection < 0 ? "" : AUTO, boost);
    }

    private static void history() throws Exception {
        eq("끔", ConnectionHistory.boost(false, false, 0));
        eq("블루투스 먼저", ConnectionHistory.boost(true, false, 0));
        eq("블루투스 먼저·앱 천천히·앱 쉬게 3", ConnectionHistory.boost(true, true, 3));
        eq("2026-12-31 06:46|1.10.0|35|42|Android Auto|끔", boot(35, 42, "끔").line());
        eq("블루투스 35초, Android Auto 42초 (부팅 빠르게: 끔)", boot(35, 42, "끔").describe());
        eq("블루투스 32초, 프로젝션 연결 안 됨 (부팅 빠르게: 끔)", boot(32, -1, "끔").describe());

        List<ConnectionHistory.Boot> boots = ConnectionHistory.parse("\n깨진 줄\na|b|x|1|c|끔\na|b|1|2|c|\n" + boot(35, 42, "끔").line() + "\n" + boot(32, -1, "끔").line()
                + "\n" + boot(49, 54, "끔").line() + "\n" + boot(38, 45, "블루투스 먼저").line() + "\n" + boot(36, 43, "앱 천천히").line() + "\n");
        eq(5, boots.size());
        eq("켬 2번: 블루투스 37초·폰 화면 44초 / 끔 3번: 블루투스 35초·폰 화면 48초", ConnectionHistory.compare(boots));
        eq("끔 1번: 블루투스 32초·폰 화면 기록 없음", ConnectionHistory.compare(boots.subList(1, 2)));
        eq("", ConnectionHistory.compare(boots.subList(0, 0)));
        eq(AUTO, ConnectionHistory.lastProjection(boots)); eq("", ConnectionHistory.lastProjection(boots.subList(1, 2)));
        eq(6, ConnectionHistory.table(boots).split("\n").length); eq("(아직 없음)", ConnectionHistory.table(boots.subList(0, 0)));

        File folder = Files.createTempDirectory("connection").toFile();
        for (int i = 0; i < ConnectionHistory.LIMIT + 5; i++) ConnectionHistory.add(folder, boot(i, i + 7, "끔"));
        List<ConnectionHistory.Boot> kept = ConnectionHistory.load(folder);
        eq(ConnectionHistory.LIMIT, kept.size()); eq(5L, kept.get(0).bluetoothSeconds); eq((long)ConnectionHistory.LIMIT + 4, kept.get(kept.size() - 1).bluetoothSeconds);
        eq(1, folder.list().length);
        String longest = "이번: " + boot(300, 300, ConnectionHistory.boost(true, true, 5)).describe() + " / " + ConnectionHistory.compare(boots);
        eq(longest, PackageSettings.infoText(longest));                           // 설정 화면에서 잘리지 않음
    }

    private static void messages() {
        String first = "Android Auto 연결이 1분 넘게 걸리고 있습니다.\n";
        eq(first + "휴대폰의 블루투스를 껐다 켜 보세요.", PhoneWatch.message(AUTO, new ApStatus.Report(ApStatus.State.IDLE, "aa-wake", false)));
        eq(first + "휴대폰의 블루투스를 껐다 켜 보세요.", PhoneWatch.message(AUTO, new ApStatus.Report(ApStatus.State.UNKNOWN, "", false)));
        eq(first + "지원하는 동글이 감지되지 않았습니다.", PhoneWatch.message(AUTO, new ApStatus.Report(ApStatus.State.UNRECOGNIZED, "dongle-absent", false)));
        check(PhoneWatch.ignitionOff("wlan=yes\nacc_off=1\ncomplete=yes\n") && !PhoneWatch.ignitionOff("acc_off=0\n") && !PhoneWatch.ignitionOff(""), "시동 꺼짐");
        eq(-1L, PhoneWatch.seconds(-1)); eq(35L, PhoneWatch.seconds(35999));
    }

    private static void usb() {
        String before = "/dev/fuse /storage/emulated/0 fuse rw 0 0\n/dev/block/platform/bdm/by-name/log /storage/log ext4 rw 0 0\n";
        String after = before + "/dev/block/vold/8:1 /mnt/media_rw/usb0 texfat rw 0 0\n/dev/fuse /storage/usb0 fuse rw,sync 0 0\n";
        HashSet<String> none = new HashSet<String>(), usb0 = new HashSet<String>(Arrays.asList("/storage/usb0"));
        eq(none, UsbWatch.mounted(before)); eq(usb0, UsbWatch.mounted(after)); eq(none, UsbWatch.mounted(""));
        check(UsbWatch.added(none, usb0) && !UsbWatch.added(usb0, usb0) && !UsbWatch.added(usb0, none), "새로 꽂았을 때만");
    }

    public static void main(String[] args) throws Exception {
        tracker(); history(); messages(); usb();
        System.out.println(checks + " phone connection checks passed");
    }
}
