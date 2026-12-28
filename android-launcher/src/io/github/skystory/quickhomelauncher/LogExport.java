package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.os.SystemClock;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 런처 메뉴의 "로그 USB 저장". 앱에는 USB 쓰기 권한이 없어 NEMESIS root 채널로 저장한다. */
final class LogExport {
    static final String SCRIPT = RootCommand.PACKAGE_DIR + "/bin/save-log.sh";
    private static final long SAVE_TIMEOUT_MS = 15000L;
    private static boolean running;

    /** 화면 스레드에서 부른다. */
    static void save(final Activity activity) {
        final File folder = EventLog.folder();
        if (running || folder == null) return;
        running = true;
        Toast.makeText(activity, "로그를 USB에 저장하는 중입니다.", Toast.LENGTH_SHORT).show();
        EventLog.write("로그", "USB 저장 요청");
        EventLog.afterWrites(new Runnable() {
            @Override public void run() {
                String reply = "";
                try {
                    File exported = EventLog.export(folder, header(activity));
                    String fileName = "launcher-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".log";
                    reply = RootCommand.run(command(exported.getPath(), fileName), SAVE_TIMEOUT_MS);
                } catch (IOException | RuntimeException failed) {
                    EventLog.error("로그를 모으지 못함", failed);
                }
                final String message = message(reply);
                EventLog.write("로그", message);
                activity.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        running = false;
                        Toast.makeText(activity.getApplicationContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    static String command(String sourcePath, String fileName) {
        return "sh " + SCRIPT + " '" + sourcePath + "' '" + fileName + "'";
    }

    static String message(String reply) {
        if (reply.contains("result=saved")) {
            int start = reply.indexOf("path=") + 5, end = reply.indexOf('\n', start);
            return "로그를 USB에 저장했습니다: " + reply.substring(start, end < 0 ? reply.length() : end);
        }
        if (reply.contains("result=no-usb")) return "USB 메모리를 찾을 수 없습니다. FAT32 USB를 꽂고 다시 시도해주세요.";
        if (reply.contains("result=write-failed")) return "USB에 쓸 수 없습니다. 남은 용량과 쓰기 방지를 확인해주세요.";
        return "로그를 저장하지 못했습니다. NEMESIS를 확인해주세요.";
    }

    /** 저장하는 순간의 버전과 동글 상태 */
    private static String header(Activity activity) {
        String status = RootCommand.run(ApStatus.PROBE_COMMAND, 4000L).trim();
        ProcessUsage.Snapshot now = new ProcessUsage(new File("/proc")).read();
        return "Quick-Home-Launcher 로그\n"
                + "앱: " + LauncherApplication.version(activity) + "\n"
                + "펌웨어: " + LauncherApplication.firmware() + "\n"
                + "부팅 뒤: " + SystemClock.elapsedRealtime() / 1000L + "초\n"
                + "설정: " + LauncherApplication.settings(activity) + "\n"
                + "온도 센서: " + DeviceStats.temperatureSource() + "\n"
                + "시스템: " + BootReport.system(null, now) + " (CPU 는 부팅부터 평균)\n"
                + "부팅 뒤 쓴 CPU 시간: " + BootReport.cpuTimes(ProcessUsage.compare(null, now), 20) + "\n"
                + "--- 저장할 때의 동글 상태 ---\n"
                + (status.isEmpty() ? "(읽지 못함)" : status) + "\n"
                + "--- 기록 ---\n";
    }
}
