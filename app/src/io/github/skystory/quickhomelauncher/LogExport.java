package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 런처 메뉴의 "로그 USB 저장"은 로그와 시스템 정보 조사 파일을, USB 를 꽂았을 때의 자동 저장은 로그만 남긴다. 앱에는 USB 쓰기 권한이 없어 NEMESIS root 채널로 저장한다. */
final class LogExport {
    static final String SCRIPT = RootCommand.PACKAGE_DIR + "/bin/save-log.sh";
    static final String SURVEY_SCRIPT = RootCommand.PACKAGE_DIR + "/bin/system-survey.sh";
    private static final long SAVE_TIMEOUT_MS = 15000L, SURVEY_LIMIT_MS = 40000L, ROOT_SURVEY_TIMEOUT_MS = 75000L;
    private static boolean running;

    /** 화면 스레드에서 부른다. */
    static void save(Activity activity) {
        final Context context = activity.getApplicationContext();
        final File folder = EventLog.folder();
        if (folder == null) return;
        if (running) {
            Toast.makeText(context, "아직 저장하는 중입니다. USB를 빼지 말고 기다려주세요.", Toast.LENGTH_SHORT).show();
            return;
        }
        running = true;
        Toast.makeText(context, "로그를 USB에 저장하는 중입니다.", Toast.LENGTH_SHORT).show();
        EventLog.write("로그", "USB 저장 요청");
        EventLog.afterWrites(new Runnable() {
            @Override public void run() {
                String savedAt = savedAt(), reply = write(context, folder, savedAt, "");
                String message = message(reply);
                EventLog.write("로그", message);
                boolean saved = reply.contains("result=saved");
                report(context, saved ? message + "\n시스템 정보를 조사합니다. 1분쯤 USB를 빼지 마세요." : message, !saved);
                if (saved) startSurvey(context, folder, "system-" + savedAt + ".log");
            }
        });
    }

    /** USB 를 새로 꽂았을 때 화면 스레드에서 부른다. 전에 로그를 저장한 USB 가 아니면 아무것도 쓰지 않고 알리지도 않는다. */
    static void saveAutomatically(final Context context) {
        final File folder = EventLog.folder();
        if (folder == null || running) return;
        running = true;
        EventLog.write("로그", "USB 가 꽂혀 자동 저장");
        EventLog.afterWrites(new Runnable() {
            @Override public void run() {
                String reply = write(context, folder, savedAt(), " auto");
                boolean otherUsb = reply.contains("result=no-folder");
                EventLog.write("로그", otherUsb ? "로그 폴더가 없는 USB 라 저장하지 않음" : message(reply));
                report(context, otherUsb ? "" : reply.contains("result=saved") ? message(reply) + "\nUSB를 빼도 됩니다." : message(reply), true);
            }
        });
    }

    private static String savedAt() { return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()); }

    /** 기록 스레드에서 부른다. 저장 스크립트의 출력을 돌려준다. */
    private static String write(Context context, File folder, String savedAt, String option) {
        try {
            File exported = EventLog.export(folder, header(context));
            return RootCommand.run(command(exported.getPath(), "launcher-" + savedAt + ".log") + option, SAVE_TIMEOUT_MS);
        } catch (IOException | RuntimeException failed) {
            EventLog.error("로그를 모으지 못함", failed);
            return "";
        }
    }

    /** 오래 걸리므로 기록 스레드를 막지 않게 따로 한다. 실패해도 앞서 저장한 로그는 그대로 있다. */
    private static void startSurvey(final Context context, final File folder, final String fileName) {
        new Thread("quick-home-survey-export") {
            @Override public void run() {
                String reply = "";
                try {
                    File survey = SystemSurvey.collect(context, folder, SURVEY_LIMIT_MS);
                    String command = surveyCommand(survey.getPath(), new File(folder, SystemSurvey.DENIED_NAME).getPath());
                    if (!RootCommand.run(command, ROOT_SURVEY_TIMEOUT_MS).contains("result=done")) EventLog.write("시스템", "root 정보 조사가 끝나지 않음");
                    reply = RootCommand.run(command(survey.getPath(), fileName), SAVE_TIMEOUT_MS);
                } catch (IOException | RuntimeException failed) {
                    EventLog.error("시스템 정보 조사를 저장하지 못함", failed);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } finally {
                    boolean saved = reply.contains("result=saved");
                    EventLog.write("시스템", "정보 조사 " + (saved ? "저장: " + fileName : "저장 실패"));
                    report(context, saved ? "시스템 정보까지 저장했습니다. USB를 빼도 됩니다: " + fileName
                            : "로그는 저장했지만 시스템 정보는 저장하지 못했습니다.", true);
                }
            }
        }.start();
    }

    /** message 가 비었으면 알리지 않는다. */
    private static void report(final Context context, final String message, final boolean finished) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override public void run() {
                if (finished) running = false;
                if (!message.isEmpty()) Toast.makeText(context, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    static String surveyCommand(String reportPath, String deniedPath) {
        return "sh " + SURVEY_SCRIPT + " '" + reportPath + "' '" + deniedPath + "'";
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
    private static String header(Context context) {
        String status = ApStatus.withLastDongle(ApStatus.probe()).trim();
        ProcessUsage.Snapshot now = new ProcessUsage(new File("/proc")).read();
        return "Quick-Home-Launcher 로그\n"
                + "앱: " + LauncherApplication.version(context) + "\n"
                + "펌웨어: " + LauncherApplication.firmware() + "\n"
                + "부팅 뒤: " + SystemClock.elapsedRealtime() / 1000L + "초\n"
                + "설정: " + LauncherApplication.settings(context) + "\n"
                + "온도 센서: " + DeviceStats.temperatureSource() + "\n"
                + "시스템: " + BootReport.system(null, now) + " (CPU 는 부팅부터 평균)\n"
                + "부팅 뒤 쓴 CPU 시간: " + BootReport.cpuTimes(ProcessUsage.compare(null, now), 20) + "\n"
                + "--- 저장할 때의 동글 상태 ---\n"
                + (status.isEmpty() ? "(읽지 못함)" : status) + "\n"
                + "--- 부팅별 연결 시간 ---\n"
                + ConnectionHistory.table(ConnectionHistory.load(context.getFilesDir())) + "\n"
                + "--- 기록 ---\n";
    }
}
