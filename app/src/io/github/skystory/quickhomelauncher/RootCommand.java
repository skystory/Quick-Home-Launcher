package io.github.skystory.quickhomelauncher;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Bounded, cancellable NEMESIS client. Never kill the system service or app process. */
final class RootCommand {
    /** NEMESIS 가 이 패키지를 설치한 폴더. 긴 작업은 이 안의 스크립트 파일로 실행한다. */
    static final String PACKAGE_DIR = "/data/nemesis/apps/Quick-Home-Launcher";
    /** NEMESIS 는 root 명령을 1023바이트까지만 받고 나머지는 알리지 않고 잘라 낸다. */
    static final int COMMAND_LIMIT_BYTES = 1000;

    interface Clock { long now(); void pause(long ms) throws InterruptedException; }
    static final Clock CLOCK = new Clock() {
        public long now() { return System.nanoTime() / 1000000L; }
        public void pause(long ms) throws InterruptedException { Thread.sleep(ms); }
    };
    static String run(String command, long timeoutMs) {
        if (!fits(command)) {
            EventLog.write("오류", "root 명령이 너무 길어 실행하지 않음: " + command.length() + "자");
            return "";
        }
        Process p = null;
        try {
            p = new ProcessBuilder("/system/xbin/nemesis", "root", "-c", command)
                    .redirectErrorStream(true).start();
            FAILURE.set("");
            String output = collect(p, timeoutMs, CLOCK);
            logFailure(command, FAILURE.get());
            return output;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); return ""; }
        catch (Exception e) { logFailure(command, e.toString()); return ""; }
        finally { if (p != null) p.destroy(); }
    }
    /** 여러 스레드가 함께 쓰므로 실패한 까닭은 스레드마다 따로 둔다. */
    private static final ThreadLocal<String> FAILURE = new ThreadLocal<String>();
    private static String lastLoggedFailure = "";

    static String failureReason() { return FAILURE.get(); }

    private static String shorten(String output) {
        String text = output.trim();
        return text.isEmpty() ? "(없음)" : text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    /** 5초마다 같은 실패가 되풀이될 수 있어 바뀐 때만 적는다. */
    private static synchronized void logFailure(String command, String reason) {
        if (reason == null || reason.isEmpty()) return;
        String name = command.length() > 80 ? command.substring(0, 80) + "…" : command;
        String message = "root 명령 실패: " + name + " → " + reason;
        if (message.equals(lastLoggedFailure)) return;
        lastLoggedFailure = message;
        EventLog.write("오류", message);
    }

    static boolean fits(String command) {
        return command.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= COMMAND_LIMIT_BYTES;
    }
    static String collect(Process p, long timeoutMs, Clock clock) throws Exception {
        InputStream in = p.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        long start = clock.now();
        while (!Thread.currentThread().isInterrupted() && clock.now() - start < timeoutMs) {
            while (in.available() > 0) {
                int n = in.read(buf, 0, Math.min(buf.length, in.available()));
                if (n < 0) break;
                if (out.size() + n > 16384) return "";
                out.write(buf, 0, n);
            }
            try {
                int code = p.exitValue();
                // Drain bytes that raced the exit check without blocking on a live child.
                while (in.available() > 0) {
                    int n = in.read(buf, 0, Math.min(buf.length, in.available()));
                    if (n < 0) break;
                    if (out.size() + n > 16384) return "";
                    out.write(buf, 0, n);
                }
                if (code == 0) return out.toString("UTF-8");
                FAILURE.set("종료 코드 " + code + ", 출력: " + shorten(out.toString("UTF-8")));
                return "";
            } catch (IllegalThreadStateException running) { clock.pause(25L); }
        }
        if (!Thread.currentThread().isInterrupted()) FAILURE.set(timeoutMs + "ms 안에 끝나지 않음");
        return "";
    }
}
