package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 기록의 크기 제한·순서·내보내기와 root 명령 길이 검사 */
public final class EventLogCheck {
    private static int passedCount;

    private static void expect(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
        passedCount++;
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        String line = EventLog.format("2026-12-27 23:46:01", 123, "폰", "첫 줄\n둘째 줄");
        expect(line.equals("2026-12-27 23:46:01 +123s [폰] 첫 줄 둘째 줄\n"), "한 줄 형식");
        char[] longText = new char[5000];
        java.util.Arrays.fill(longText, '가');
        expect(EventLog.format("t", 1, "오류", new String(longText)).length() < EventLog.LINE_LIMIT_CHARS + 40, "긴 줄 자르기");
        EventLog.write("앱", "준비 전에는 아무것도 하지 않음");
        expect(EventLog.folder() == null, "PC 에서는 기록하지 않음");
        expect(EventLog.describe(new IllegalStateException("바깥", new RuntimeException("안쪽"))).contains("원인: java.lang.RuntimeException: 안쪽"), "오류 원인");

        File folder = Files.createTempDirectory("event-log").toFile();
        File current = new File(folder, EventLog.CURRENT_NAME), previous = new File(folder, EventLog.PREVIOUS_NAME);
        int lineCount = 0;
        for (; lineCount < 9000; lineCount++) EventLog.append(folder, EventLog.format("t", lineCount, "Wi-Fi", "동글: 연결 안 됨 (idle)"));
        expect(current.length() <= EventLog.FILE_LIMIT_BYTES && previous.length() <= EventLog.FILE_LIMIT_BYTES, "256KB 제한");
        expect(previous.length() > EventLog.FILE_LIMIT_BYTES / 2, "지난 기록 보관");
        String exported = read(EventLog.export(folder, "머리말\n"));
        expect(exported.startsWith("머리말\nt +"), "머리말 먼저");
        expect(exported.endsWith("+" + (lineCount - 1) + "s [Wi-Fi] 동글: 연결 안 됨 (idle)\n"), "마지막 기록이 끝에");
        String[] lines = exported.split("\n");
        long previousNumber = -1;
        for (int i = 1; i < lines.length; i++) {
            long number = Long.parseLong(lines[i].substring(3, lines[i].indexOf('s')));
            if (previousNumber >= 0 && number != previousNumber + 1) throw new AssertionError("빠지거나 뒤바뀐 줄: " + number);
            previousNumber = number;
        }
        passedCount++;
        expect(read(EventLog.export(folder, "다시\n")).length() < exported.length() + 5, "내보낸 파일이 쌓이지 않음");
        EventLog.append(new File(folder, "없는/폴더"), "x");
        expect(true, "쓸 수 없어도 멈추지 않음");

        // 업데이트: 설치 훅이 옮겨 둔 기록을 처음 한 번만 이어받는다
        File updated = Files.createTempDirectory("event-log-new").toFile();
        expect(EventLog.adopt(folder, updated), "이어받음");
        expect(read(new File(updated, EventLog.CURRENT_NAME)).equals(read(current)) && read(new File(updated, EventLog.PREVIOUS_NAME)).equals(read(previous)), "내용 그대로");
        EventLog.append(updated, "새 기록\n");
        expect(!EventLog.adopt(folder, updated) && read(new File(updated, EventLog.CURRENT_NAME)).endsWith("새 기록\n"), "두 번 가져오지 않음");
        expect(!EventLog.adopt(new File(folder, "없음"), Files.createTempDirectory("event-log-first").toFile()), "처음 설치");

        // NEMESIS 가 잘라 내지 않는 길이인지
        String export = LogExport.command("/data/data/io.github.skystory.quickhomelauncher/files/" + EventLog.EXPORT_NAME, "launcher-20261227-234601.log");
        expect(RootCommand.fits(ApStatus.PROBE_COMMAND), "상태 읽기 명령 길이");
        expect(RootCommand.fits(StartupNotice.command()), "안전 안내 명령 길이");
        expect(RootCommand.fits(export + " auto"), "로그 저장 명령 길이");
        expect(!RootCommand.fits(new String(longText)), "긴 명령 거부");
        expect(RootCommand.run(new String(longText), 100).isEmpty(), "긴 명령은 실행하지 않음");

        expect(LogExport.message("result=saved\npath=usb0/Quick-Home-Launcher-logs/a.log\n").endsWith("usb0/Quick-Home-Launcher-logs/a.log"), "저장됨");
        expect(LogExport.message("result=no-usb\n").contains("USB 메모리를 찾을 수 없습니다"), "USB 없음");
        expect(LogExport.message("result=write-failed\n").contains("쓸 수 없습니다"), "쓰기 실패");
        expect(LogExport.message("").contains("NEMESIS"), "응답 없음");
        expect(ApStatus.details("boot=x\nstamp=1\ndriver=yes\nap_state=13\ncomplete=yes\n").equals("driver=yes ap_state=13"), "상태 한 줄");
        expect(ApStatus.details("").equals("상태 스크립트 응답 없음"), "상태 응답 없음");
        System.out.println(passedCount + " event log checks passed");
    }
}
