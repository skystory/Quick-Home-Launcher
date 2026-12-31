package io.github.skystory.quickhomelauncher;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 문제를 찾기 위한 작은 기록. 앱 전용 폴더의 events.log 와 events.log.1 에 합쳐서 256KB 까지만 남긴다.
 * 바뀐 순간과 오류만 적고, 휴대폰 이름·프로필 이름·곡 제목·위치는 적지 않는다.
 */
final class EventLog {
    static final int FILE_LIMIT_BYTES = 128 * 1024, LINE_LIMIT_CHARS = 1500;
    static final String CURRENT_NAME = "events.log", PREVIOUS_NAME = "events.log.1", EXPORT_NAME = "export.log";
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private static volatile File folder;

    /** 프로세스가 시작될 때 한 번 부른다. 처리하지 못한 오류도 기록한 뒤 원래 처리기에 넘긴다. */
    static void start(Context context) {
        folder = context.getFilesDir();
        final File own = folder;
        WRITER.execute(new Runnable() {                // 뒤이어 적는 기록보다 먼저 끝난다
            @Override public void run() {
                if (adopt(new File(RootCommand.PACKAGE_DIR), own)) append(own, line("앱", "업데이트하기 전의 기록을 이어받음"));
            }
        });
        final Thread.UncaughtExceptionHandler systemHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread thread, Throwable error) {
                File target = folder;
                if (target != null) append(target, line("오류", "앱이 멈춤: " + describe(error)));   // 곧 종료되므로 바로 쓴다
                if (systemHandler != null) systemHandler.uncaughtException(thread, error);
            }
        });
    }

    static void write(String category, String message) {
        final File target = folder;
        if (target == null) return;                    // PC 검사와 app_process 실행에서는 기록하지 않는다
        final String text = line(category, message);
        WRITER.execute(new Runnable() {
            @Override public void run() { append(target, text); }
        });
    }

    static void error(String message, Throwable error) { write("오류", message + ": " + describe(error)); }

    /** 앞서 부탁한 기록이 모두 파일에 들어간 뒤에 실행한다. */
    static void afterWrites(Runnable job) { WRITER.execute(job); }

    static File folder() { return folder; }

    /** 업데이트하면 앱의 파일이 지워진다. 설치 훅이 옮겨 둔 기록이 있고 아직 아무것도 적지 않았으면 가져온다. */
    static synchronized boolean adopt(File saved, File target) {
        if (new File(target, CURRENT_NAME).exists() || new File(target, PREVIOUS_NAME).exists()) return false;
        boolean adopted = false;
        for (String name : new String[]{PREVIOUS_NAME, CURRENT_NAME}) {
            File source = new File(saved, name), copy = new File(target, name);
            if (!source.canRead() || source.length() > FILE_LIMIT_BYTES) continue;
            try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(copy)) {
                byte[] buffer = new byte[8192];
                for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
                adopted = true;
            } catch (IOException | RuntimeException failed) { copy.delete(); }
        }
        return adopted;
    }

    /** 시계가 맞지 않는 부팅 직후에도 순서를 알 수 있게 부팅 뒤 초를 함께 적는다. */
    private static String line(String category, String message) {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        return format(time, SystemClock.elapsedRealtime() / 1000L, category, message);
    }

    static String format(String time, long uptimeSeconds, String category, String message) {
        String oneLine = message.replace('\r', ' ').replace('\n', ' ');
        if (oneLine.length() > LINE_LIMIT_CHARS) oneLine = oneLine.substring(0, LINE_LIMIT_CHARS) + "…";
        return time + " +" + uptimeSeconds + "s [" + category + "] " + oneLine + "\n";
    }

    static String describe(Throwable error) {
        StringBuilder text = new StringBuilder(error.toString());
        StackTraceElement[] frames = error.getStackTrace();
        for (int i = 0; i < Math.min(frames.length, 6); i++) text.append(" ← ").append(frames[i]);
        if (error.getCause() != null && error.getCause() != error) text.append(" / 원인: ").append(error.getCause());
        return text.toString();
    }

    static synchronized void append(File target, String text) {
        try {
            byte[] bytes = text.getBytes("UTF-8");
            File current = new File(target, CURRENT_NAME), previous = new File(target, PREVIOUS_NAME);
            // 가득 차면 지난 기록 자리에 덮어쓴다(rename 은 있던 파일을 바꾼다)
            if (current.length() + bytes.length > FILE_LIMIT_BYTES && !current.renameTo(previous)) return;
            try (FileOutputStream out = new FileOutputStream(current, true)) {
                out.write(bytes);
                out.getFD().sync();                    // 시동을 끄면 전원이 바로 끊길 수 있다
            }
        } catch (IOException | RuntimeException storageFull) {
            // 기록하지 못해도 홈 화면은 그대로 동작해야 한다
        }
    }

    /** 머리말과 지난 기록, 현재 기록을 한 파일로 합친다. 같은 이름에 덮어쓰므로 늘어나지 않는다. */
    static synchronized File export(File target, String header) throws IOException {
        File exported = new File(target, EXPORT_NAME);
        try (OutputStream out = new FileOutputStream(exported)) {
            out.write(header.getBytes("UTF-8"));
            for (String name : new String[]{PREVIOUS_NAME, CURRENT_NAME}) {
                File source = new File(target, name);
                if (!source.exists()) continue;
                try (InputStream in = new FileInputStream(source)) {
                    byte[] buffer = new byte[8192];
                    for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
                }
            }
        }
        return exported;
    }
}
