package io.github.skystory.quickhomelauncher;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 단풍 동글·내장 Wi-Fi 상태 판정 검사 */
public final class ApStatusCheck {
    private static final String BOOT_ID = "current";
    private static final long NOW_SECONDS = 503;
    private static int passedCount;

    /** 모두 정상이고 휴대폰만 연결되지 않은 상태. changes 는 "키=값"(값이 비면 그 키를 뺀다) */
    private static String probeOutput(String... changes) {
        Map<String, String> values = new LinkedHashMap<String, String>();
        String[] healthy = {"boot=current", "stamp=500", "danpung=yes", "danpung_mode=stock", "driver=yes", "service=yes", "daemon=yes",
                "wlan=yes", "snapshot=yes", "ap_state=13", "ap_mode=2", "acc_off=0", "aa_wake=대기", "aa_link=없음", "complete=yes"};
        for (String pair : healthy) values.put(pair.split("=", 2)[0], pair.split("=", 2)[1]);
        for (String pair : changes) {
            String[] parts = pair.split("=", 2);
            if (parts[1].isEmpty()) values.remove(parts[0]); else values.put(parts[0], parts[1]);
        }
        StringBuilder output = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet())
            output.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        return output.toString();
    }

    private static void expect(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
        passedCount++;
    }

    private static void expectReport(ApStatus.State state, String reason, String... changes) {
        ApStatus.Report report = ApStatus.readDanpung(probeOutput(changes), BOOT_ID, NOW_SECONDS, 0);
        expect(report.state == state && report.reason.equals(reason),
                java.util.Arrays.toString(changes) + " → " + report.state + "/" + report.reason);
        // 정상 연결이 아닌 판정에는 모두 안내 문구가 있어야 한다
        if (state != ApStatus.State.READY && !reason.isEmpty()) {
            String message = ApStatus.problems(report, 0).get(0);
            expect(!message.equals(report.state.description()), reason + " 안내 문구 없음");
        }
    }

    private static void expectSettled(String reason, ApStatus.State settledState, String settledReason) {
        ApStatus.Report waiting = new ApStatus.Report(ApStatus.State.WAITING, reason, false);
        expect(ApStatus.settle(waiting, 1000, 59) == waiting, reason + " 기다리는 중");
        expect(ApStatus.settle(waiting, 100, 90) == waiting, reason + " 부팅 직후");
        ApStatus.Report settled = ApStatus.settle(waiting, 1000, 60);
        expect(settled.state == settledState && settled.reason.equals(settledReason), reason + " → " + settled.reason);
        expect(!ApStatus.problems(settled, 0).get(0).equals(settledState.description()), settledReason + " 안내 문구 없음");
    }

    public static void main(String[] args) {
        // 연결 전·연결됨
        expectReport(ApStatus.State.IDLE, "idle");
        expectReport(ApStatus.State.IDLE, "idle", "danpung_mode=idle");
        expectReport(ApStatus.State.IDLE, "idle", "danpung_mode=");
        expectReport(ApStatus.State.IDLE, "aa-wake", "aa_wake=진행_중");
        expectReport(ApStatus.State.READY, "connected", "aa_link=연결됨");
        expectReport(ApStatus.State.IDLE, "idle", "aa_link=끊김");
        // 실차 12-31 05:55:43: 동글을 뽑았는데 드라이버의 연결 기록이 남아 20초 동안 "정상"으로 보였다
        expectReport(ApStatus.State.UNRECOGNIZED, "dongle-absent", "wlan=no", "dongle=no", "ap_state=10", "aa_link=연결됨");
        // 오래된 기록이나 멈춘 데몬의 "연결됨"은 믿지 않는다
        expectReport(ApStatus.State.WAITING, "daemon-start", "daemon=no", "aa_link=연결됨");
        expectReport(ApStatus.State.WAITING, "status-wait", "snapshot=", "aa_link=연결됨");
        // 설치·동글·드라이버
        expectReport(ApStatus.State.UNKNOWN, "driver-missing", "driver=no");
        expectReport(ApStatus.State.IDLE, "danpung-missing", "danpung=no", "danpung_mode=");
        expectReport(ApStatus.State.UNRECOGNIZED, "dongle-absent", "wlan=no", "dongle=no");
        expectReport(ApStatus.State.WAITING, "driver-start", "wlan=no", "dongle=yes");
        expectReport(ApStatus.State.WAITING, "driver-start", "wlan=no");
        expectReport(ApStatus.State.WAITING, "daemon-start", "wlan=no", "dongle=yes", "service=no");
        expectReport(ApStatus.State.DRIVER, "driver-off", "wlan=no", "dongle=yes", "driver_off=yes");
        expectReport(ApStatus.State.REPLUG, "dongle-replug", "exposed=yes");
        expectReport(ApStatus.State.READY, "connected", "exposed=yes", "aa_link=연결됨");
        // 핫스팟
        expectReport(ApStatus.State.UNKNOWN, "ignition-off", "acc_off=1", "ap_state=11", "ap_mode=0");
        expectReport(ApStatus.State.WAITING, "ap-start", "ap_state=11");
        expectReport(ApStatus.State.WAITING, "ap-start", "ap_state=12");
        expectReport(ApStatus.State.WAITING, "ap-mode", "ap_mode=1");
        expectReport(ApStatus.State.FAILED, "ap-failed", "ap_state=14");
        for (String mode : new String[]{"usb", "invalid", "sta", "missing"})
            expectReport(ApStatus.State.FAILED, "danpung-mismatch", "danpung_mode=" + mode);
        // 다른 부팅·미래·오래된 기록, 끝까지 읽지 못한 출력
        expectReport(ApStatus.State.UNKNOWN, "", "boot=previous");
        expectReport(ApStatus.State.UNKNOWN, "", "stamp=504");
        expectReport(ApStatus.State.UNKNOWN, "", "stamp=1");
        expectReport(ApStatus.State.UNKNOWN, "", "stamp=-1");
        expectReport(ApStatus.State.UNKNOWN, "", "stamp=");
        expectReport(ApStatus.State.UNKNOWN, "", "complete=");
        for (String broken : new String[]{null, "", "nemesis: error", "boot=current\nstamp=500\n"})
            expect(ApStatus.readDanpung(broken, BOOT_ID, NOW_SECONDS, 0).state == ApStatus.State.UNKNOWN, "잘못된 출력");
        // 무선 CarPlay
        ApStatus.Report carplay = ApStatus.readDanpung(probeOutput(), BOOT_ID, NOW_SECONDS, 1);
        expect(carplay.state == ApStatus.State.READY && ApStatus.problems(carplay, 0).isEmpty(), "CarPlay 연결");
        expect(ApStatus.readDanpung(probeOutput(), BOOT_ID, NOW_SECONDS, -1).state == ApStatus.State.IDLE, "TCP 표를 못 읽음");
        expect(ApStatus.carplayLinks(Collections.singletonList("0: 0100A8C0:1B58 0200A8C0:C351 0A 0")) == 0, "대기 소켓");
        expect(ApStatus.carplayLinks(Collections.singletonList("0: 0100A8C0:1B58 0200A8C0:C351 01 0")) == 1, "연결 소켓");
        // 너무 오래 기다리면 실패로
        expectSettled("daemon-start", ApStatus.State.STOPPED, "daemon-stopped");
        expectSettled("driver-start", ApStatus.State.DRIVER, "driver-failed");
        expectSettled("status-wait", ApStatus.State.UNKNOWN, "status-old");
        expectSettled("ap-start", ApStatus.State.FAILED, "ap-off");
        expectSettled("ap-mode", ApStatus.State.FAILED, "ap-mode-wrong");
        // 내장 Wi-Fi
        expect(ApStatus.stock(true, true, 200).state == ApStatus.State.READY, "내장 켜짐");
        expect(ApStatus.stock(true, false, 200).state == ApStatus.State.FAILED, "내장 꺼짐");
        expect(ApStatus.stock(true, null, 200).state == ApStatus.State.UNKNOWN, "내장 못 읽음");
        System.out.println(passedCount + " AP status checks passed");
    }
}
