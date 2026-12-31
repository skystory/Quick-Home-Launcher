package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** 동글 상태를 root 로 확인하는 횟수와, 바뀐 것이 화면에 나오기까지 걸리는 시간을 시간을 흉내 내어 검사한다. */
public final class ProbeScheduleCheck {
    private static final long MINUTE_MS = 60000L, OPENED_MS = 600000L;      // 부팅 10분 뒤에 홈 화면을 연 것으로
    private static final long ROOT_RUN_MS = 300L;
    private static int passedCount;

    /** 동글이 빠지거나 데몬이 멈추는 때를 정할 수 있는 가짜 차 */
    private static class FakeCar {
        long wifiGoneAt = Long.MAX_VALUE, daemonGoneAt = Long.MAX_VALUE, waitingUntil, projectionAt = Long.MAX_VALUE, linkWrittenAt = Long.MAX_VALUE;
        boolean readable = true, daemonVisible = true;

        DongleHint hint(long now) {
            if (!readable) return null;
            return new DongleHint(now < wifiGoneAt, daemonVisible && now >= daemonGoneAt ? "데몬 없어짐" : "",
                    now >= projectionAt ? "Android Auto" : "Bluetooth");
        }

        ApStatus.Report rootAnswer(long now) {
            if (now >= wifiGoneAt) return new ApStatus.Report(ApStatus.State.UNRECOGNIZED, "dongle-absent", false);
            if (now >= daemonGoneAt) return new ApStatus.Report(ApStatus.State.WAITING, "daemon-start", false);
            if (now < waitingUntil) return new ApStatus.Report(ApStatus.State.WAITING, "ap-start", false);
            if (now >= linkWrittenAt) return new ApStatus.Report(ApStatus.State.READY, "connected", false);
            return new ApStatus.Report(ApStatus.State.IDLE, "idle", false);
        }
    }

    /** ApStatus 의 확인 순서를 그대로 따라 한다. */
    private static final class Screen {
        final ProbeSchedule schedule = new ProbeSchedule();
        final FakeCar car;
        final long openedMs;
        long now;
        int rootRuns;
        String shown = "";
        long shownAt;

        Screen(FakeCar car, long openedMs) { this.car = car; this.openedMs = openedMs; now = openedMs; }

        Screen runUntil(long endMs) {
            while (now < endMs) {
                long tickStartedMs = now;
                DongleHint hint = car.hint(now);
                if (schedule.rootDue(hint, now)) {
                    ApStatus.Report answer = car.rootAnswer(now);
                    rootRuns++;
                    now += ROOT_RUN_MS;
                    schedule.rootFinished(hint, answer, tickStartedMs);
                    if (!shown.equals(answer.reason)) { shown = answer.reason; shownAt = now; }
                }
                now = Math.max(now + 1000L, tickStartedMs + ProbeSchedule.TICK_MS);
            }
            return this;
        }
    }

    /** 1.10.0 의 방식: 5초마다, 같은 상태가 1분 이어지면 15초마다 */
    private static int oldRootRuns(long durationMs) {
        int runs = 0;
        for (long now = 0; now < durationMs; now += now >= MINUTE_MS ? 15000L : 5000L) runs++;
        return runs;
    }

    private static void expect(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
        passedCount++;
    }

    private static Screen open(FakeCar car) { return new Screen(car, OPENED_MS); }

    public static void main(String[] args) throws IOException {
        int before = oldRootRuns(10 * MINUTE_MS), after = open(new FakeCar()).runUntil(OPENED_MS + 10 * MINUTE_MS).rootRuns;
        expect(before >= 47 && before <= 49, "예전 방식 " + before);
        expect(after <= 20, "10분 동안 root 실행 " + after);

        long slowestUnplug = changes(), slowestHiddenDaemon = daemon();
        boot();
        fallback();
        flapping();
        hints();
        System.out.println(passedCount + " probe schedule checks passed (10분 동안 root " + before + "번 → " + after + "번, 동글 빠짐 표시 최대 "
                + slowestUnplug / 1000.0 + "초, 데몬 멈춤 표시 최대 " + slowestHiddenDaemon / 1000.0 + "초)");
    }

    /** 어느 순간에 바뀌어도 5초 안팎에 표시되는지 1초씩 옮겨 가며 본다. */
    private static long changes() {
        long slowest = 0;
        for (long delay = 1000; delay <= 8 * MINUTE_MS; delay += 1000) {
            FakeCar car = new FakeCar();
            car.wifiGoneAt = OPENED_MS + delay;
            Screen screen = open(car).runUntil(car.wifiGoneAt + 30000L);
            if (!screen.shown.equals("dongle-absent")) throw new AssertionError("동글 빠짐이 표시되지 않음 " + delay);
            slowest = Math.max(slowest, screen.shownAt - car.wifiGoneAt);
        }
        expect(slowest <= 6000L, "동글 빠짐 표시 " + slowest);

        // 폰이 연결된 뒤 드라이버의 기록은 몇 초 늦게 바뀐다
        FakeCar car = new FakeCar();
        car.projectionAt = OPENED_MS + 200000L;
        car.linkWrittenAt = car.projectionAt + 4900L;
        Screen screen = open(car).runUntil(car.projectionAt + 60000L);
        expect(screen.shown.equals("connected") && screen.shownAt - car.projectionAt <= 11000L, "연결 표시 " + (screen.shownAt - car.projectionAt));

        // 준비 중에는 5초마다 확인해, 준비가 끝나면 바로 표시한다
        car = new FakeCar();
        car.waitingUntil = OPENED_MS + 50000L;
        screen = open(car).runUntil(car.waitingUntil);
        expect(screen.rootRuns == 10, "준비 중 5초마다 " + screen.rootRuns);
        screen.runUntil(car.waitingUntil + 30000L);
        expect(screen.shown.equals("idle") && screen.shownAt - car.waitingUntil <= 6000L, "준비 끝 표시");

        // 홈 화면을 다시 열거나 Wi-Fi 표시 설정을 바꾸면 새로 만든다. 만들자마자 한 번 확인한다
        expect(new ProbeSchedule().rootDue(open(new FakeCar()).car.hint(OPENED_MS), OPENED_MS), "열자마자 확인");
        return slowest;
    }

    private static long daemon() {
        FakeCar visible = new FakeCar();
        visible.daemonGoneAt = OPENED_MS + 200000L;
        Screen screen = open(visible).runUntil(visible.daemonGoneAt + 30000L);
        expect(screen.shown.equals("daemon-start") && screen.shownAt - visible.daemonGoneAt <= 6000L, "데몬이 보이면 5초 안팎");

        long slowest = 0;
        for (long delay = 1000; delay <= 8 * MINUTE_MS; delay += 1000) {
            FakeCar hidden = new FakeCar();
            hidden.daemonVisible = false;
            hidden.daemonGoneAt = OPENED_MS + delay;
            screen = open(hidden).runUntil(hidden.daemonGoneAt + 90000L);
            if (!screen.shown.equals("daemon-start")) throw new AssertionError("데몬 멈춤이 표시되지 않음 " + delay);
            slowest = Math.max(slowest, screen.shownAt - hidden.daemonGoneAt);
        }
        expect(slowest <= 60500L, "데몬을 볼 수 없어도 60초 " + slowest);
        return slowest;
    }

    private static void boot() {
        Screen screen = new Screen(new FakeCar(), 20000L).runUntil(ProbeSchedule.BOOT_BUSY_MS);
        expect(screen.rootRuns == 26, "부팅 뒤 150초까지 5초마다 " + screen.rootRuns);
    }

    /** 단서를 읽을 수 없으면 예전과 같은 횟수와 속도 */
    private static void fallback() {
        FakeCar car = new FakeCar();
        car.readable = false;
        int runs = open(car).runUntil(OPENED_MS + 10 * MINUTE_MS).rootRuns;
        expect(Math.abs(runs - oldRootRuns(10 * MINUTE_MS)) <= 1, "읽을 수 없는 차 " + runs);
        car.wifiGoneAt = OPENED_MS + 20000L;
        Screen screen = open(car).runUntil(car.wifiGoneAt + 30000L);
        expect(screen.shownAt - car.wifiGoneAt <= 6000L, "읽을 수 없는 차의 첫 1분");
        // 읽지 못한 결과(확인 안 됨)는 5초 뒤 다시 읽는다
        ProbeSchedule schedule = new ProbeSchedule();
        DongleHint hint = new FakeCar().hint(OPENED_MS);
        schedule.rootFinished(hint, new ApStatus.Report(ApStatus.State.UNKNOWN, "", false), OPENED_MS);
        expect(schedule.rootDue(hint, OPENED_MS + 5000L), "읽지 못했으면 곧 다시");
    }

    /** 뜻 없이 계속 바뀌는 값이 있어도 예전보다 자주 부르지 않고, 동글 빠짐은 그대로 바로 표시한다. */
    private static void flapping() {
        FakeCar car = new FakeCar() {
            @Override DongleHint hint(long now) { return new DongleHint(now < wifiGoneAt, "", "값" + now / ProbeSchedule.TICK_MS % 2); }
        };
        int runs = open(car).runUntil(OPENED_MS + 10 * MINUTE_MS).rootRuns;
        expect(runs <= oldRootRuns(10 * MINUTE_MS), "흔들리는 값 " + runs);
        car.wifiGoneAt = OPENED_MS + 5 * MINUTE_MS + 1000L;
        Screen screen = open(car).runUntil(car.wifiGoneAt + 30000L);
        expect(screen.shownAt - car.wifiGoneAt <= 6000L, "흔들려도 동글 빠짐은 바로");
    }

    /** 단서를 실제로 읽는 부분. 차 대신 임시 폴더를 쓴다. */
    private static void hints() throws IOException {
        expect(DongleHint.danpungMode("1;127520;wait;off;off;0").equals("wait") && DongleHint.danpungMode("").isEmpty()
                && DongleHint.danpungMode("2;1;stock").isEmpty(), "단풍 속성");

        File base = File.createTempFile("quick-home-hint", "");
        if (!base.delete()) throw new IOException("임시 폴더");
        File network = new File(base, "net"), usb = new File(base, "usb"), process = new File(base, "proc"), wifi = new File(network, "wlan0");
        DongleHint.Reader reader = new DongleHint.Reader(network, usb, process);
        expect(reader.read("", null, "") == null, "읽을 수 없는 차");
        make(new File(network, "lo")); make(wifi); make(new File(usb, "1-1"));
        write(new File(process, "812/cmdline"), "app_process\0/system/bin\0danpungwifi.ApDaemon\0");

        DongleHint start = reader.read("1;1000;wait;off;off;0", true, "Bluetooth");
        reader.learn("wlan=yes\ndaemon=yes\ndaemon_pid=812\n", start);
        DongleHint later = reader.read("1;6000;wait;off;off;0", true, "Bluetooth");
        expect(start.wifiInterface && start.sameDevices(later) && start.sameDetails(later), "단풍 속성의 시각만 바뀐 것은 같음");
        expect(!start.sameDetails(reader.read("1;6000;stock;off;off;4", true, "Bluetooth")), "단풍 모드");
        expect(!start.sameDetails(reader.read("1;6000;wait;off;off;0", false, "Bluetooth")), "핫스팟");
        expect(!start.sameDetails(reader.read("1;6000;wait;off;off;0", true, "Android Auto")), "폰 연결");
        make(new File(usb, "1-2"));
        expect(!start.sameDevices(reader.read("", true, "")), "USB 를 꽂음");
        delete(new File(usb, "1-2"));

        write(new File(process, "812/cmdline"), "other\0");
        expect(!start.sameDevices(reader.read("", true, "")), "데몬 번호를 다른 프로세스가 씀");
        delete(new File(process, "812"));
        expect(!start.sameDevices(reader.read("", true, "")), "데몬이 멈춤");
        reader.learn("wlan=yes\ndaemon=yes\ndaemon_pid=900\n", start);
        expect(start.sameDevices(reader.read("", true, "")), "데몬이 앱 권한으로 보이지 않으면 단서로 쓰지 않음");

        delete(wifi);
        DongleHint unplugged = reader.read("", true, "");
        expect(!unplugged.wifiInterface && !start.sameDevices(unplugged), "동글 빠짐");
        reader.learn("wlan=no\n", start);
        expect(reader.read("", true, "") != null, "확인하는 사이에 빠진 것은 틀린 것이 아님");
        reader.learn("wlan=yes\n", unplugged);
        expect(reader.read("", true, "") != null, "한 번 다른 것은 봐줌");
        reader.learn("wlan=yes\n", unplugged);
        expect(reader.read("", true, "") == null, "root 로 읽은 값과 계속 다르면 예전 방식으로");
        delete(base);
    }

    private static void make(File folder) throws IOException { if (!folder.mkdirs()) throw new IOException(folder.getPath()); }

    private static void write(File file, String text) throws IOException {
        if (!file.getParentFile().isDirectory()) make(file.getParentFile());
        try (FileOutputStream output = new FileOutputStream(file)) { output.write(text.getBytes("UTF-8")); }
    }

    private static void delete(File target) {
        File[] children = target.listFiles();
        if (children != null) for (File child : children) delete(child);
        target.delete();
    }
}
