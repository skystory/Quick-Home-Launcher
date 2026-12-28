package io.github.skystory.quickhomelauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;
import java.io.File;
import java.util.List;

/**
 * 부팅 직후 무엇이 켜지고 무엇이 CPU 를 쓰는지 로그에 남긴다.
 * 정해진 때에만 /proc 을 한 번씩 읽고 10분 뒤에는 스레드가 끝난다. 다른 프로세스는 건드리지 않는다.
 */
final class BootReport {
    private static final String KEY = "boot_report";
    /** 부팅(또는 절전 복귀) 뒤 이 초에 한 번씩 */
    static final long[] BOOT_SECONDS = {60, 120, 180, 300, 600}, RESUME_SECONDS = {15, 60, 180};
    private static final int TOP_COUNT = 10, LINE_CHARS = 1300;
    private static Thread worker;
    private static long lastSleepMs = -1;

    /** 앱 프로세스가 시작될 때 부른다. 한 부팅에 한 번만 끝까지 기록하고, 도중에 프로세스가 죽었으면 이어서 한다. */
    static void start(final Context context) {
        lastSleepMs = sleepMs();
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                long now = sleepMs();
                boolean resumed = StartupNotice.resumed(lastSleepMs, now);
                lastSleepMs = now;
                if (resumed) run("절전 복귀", SystemClock.elapsedRealtime() / 1000L, RESUME_SECONDS, false, null);
            }
        }, new IntentFilter(Intent.ACTION_SCREEN_ON));

        final String boot = PerformanceStats.read("/proc/sys/kernel/random/boot_id", true).trim();
        final SharedPreferences settings = context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
        if (boot.isEmpty() || boot.equals(settings.getString(KEY, ""))) return;
        run("부팅", 0, BOOT_SECONDS, true, new Runnable() {
            @Override public void run() { settings.edit().putString(KEY, boot).apply(); }
        });
    }

    private static long sleepMs() { return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis(); }

    private static synchronized void run(final String label, final long baseSeconds, final long[] targets, final boolean sinceBoot,
            final Runnable finished) {
        if (worker != null) worker.interrupt();               // 부팅 기록 도중에 잠들었다 깨어나면 복귀 기록으로 바꾼다
        worker = new Thread("quick-home-boot-report") {
            @Override public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                try { record(label, baseSeconds, targets, sinceBoot); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                catch (RuntimeException failed) { EventLog.error("부팅 기록", failed); }
                finally { if (finished != null) finished.run(); }
            }
        };
        worker.setDaemon(true);
        worker.start();
    }

    private static void record(String label, long baseSeconds, long[] targets, boolean sinceBoot) throws InterruptedException {
        ProcessUsage reader = new ProcessUsage(new File("/proc"));
        // 부팅 기록의 첫 줄은 부팅부터의 평균, 절전 복귀는 깨어난 때부터의 평균
        ProcessUsage.Snapshot previous = sinceBoot ? null : reader.read(), latest = previous;
        int next = firstTarget(targets, SystemClock.elapsedRealtime() / 1000L - baseSeconds);
        for (int i = next; i < targets.length; i++) {
            long waitSeconds;
            // 늦게 시작했으면(설치 직후 등) 지나간 때 가운데 마지막 것을 바로 적는다
            while ((waitSeconds = targets[i] - (SystemClock.elapsedRealtime() / 1000L - baseSeconds)) > 0)
                Thread.sleep(Math.min(waitSeconds, 5) * 1000L);
            latest = reader.read();
            long seconds = SystemClock.elapsedRealtime() / 1000L - baseSeconds;
            i = Math.max(i, firstTarget(targets, seconds));   // 자는 동안 지나간 때를 몰아서 적지 않는다
            List<ProcessUsage.Usage> usages = ProcessUsage.compare(previous, latest);
            EventLog.write(label, seconds + "초 | " + system(previous, latest) + " | " + (previous == null ? "부팅부터 평균" : "직전 기록부터 평균")
                    + ": " + ProcessUsage.summary(usages, TOP_COUNT)
                    + " | 목록 밖 " + PerformanceStats.percent(ProcessUsage.unlistedPercent(previous, latest, usages)));
            previous = latest;
        }
        if (!sinceBoot || latest == null) return;
        for (String line : ProcessUsage.startOrder(latest, LINE_CHARS)) EventLog.write(label, "켜진 순서: " + line);
        EventLog.write(label, "부팅 뒤 쓴 CPU 시간: " + cpuTimes(ProcessUsage.compare(null, latest), 15));
    }

    /** 이미 지나간 때는 마지막 것만 남긴다. */
    static int firstTarget(long[] targets, long elapsedSeconds) {
        int index = 0;
        while (index + 1 < targets.length && targets[index + 1] <= elapsedSeconds) index++;
        return index;
    }

    static String cpuTimes(List<ProcessUsage.Usage> usages, int limit) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(limit, usages.size()); i++) {
            ProcessUsage.Entry entry = usages.get(i).entry;
            if (text.length() > 0) text.append(", ");
            text.append(entry.name).append(' ').append(entry.cpuSeconds()).append('초');
        }
        return text.toString();
    }

    /** "CPU 35%, RAM 61%, 58°C, 1.20/1.40GHz, 부하 3.21" */
    static String system(ProcessUsage.Snapshot before, ProcessUsage.Snapshot after) {
        PerformanceStats.Cpu start = before == null ? new PerformanceStats.Cpu(0, 0) : before.cpu;
        StringBuilder text = new StringBuilder("CPU " + PerformanceStats.percent(PerformanceStats.cpuPercent(start, after.cpu))
                + ", RAM " + PerformanceStats.percent(PerformanceStats.memoryPercent(PerformanceStats.read("/proc/meminfo", false))));
        String temperature = DeviceStats.temperatureText(DeviceStats.temperature()), clock = DeviceStats.clockText();
        if (!temperature.isEmpty()) text.append(", ").append(temperature);
        if (!clock.isEmpty()) text.append(", ").append(clock);
        return text.append(", 부하 ").append(DeviceStats.load()).toString();
    }
}
