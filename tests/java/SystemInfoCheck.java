package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 프로세스 목록, 온도, 부팅 기록, 표시 조건 검사 */
public final class SystemInfoCheck {
    private static int passedCount;

    private static void expect(boolean passed, String title) {
        if (!passed) throw new AssertionError(title);
        passedCount++;
    }

    private static void same(Object expected, Object actual) {
        expect(expected.equals(actual), "기대 " + expected + " / 실제 " + actual);
    }

    private static void write(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(text.getBytes("UTF-8")); }
    }

    private static String stat(int pid, String name, long user, long system, long start, long pages) {
        return pid + " (" + name + ") S 1 1 1 0 -1 0 0 0 0 0 " + user + " " + system + " 0 0 20 0 1 0 " + start + " 1000 " + pages + " 0 0\n";
    }

    public static void main(String[] args) throws Exception {
        String settings = "# Quick-Home-Launcher: written by NEMESIS\n#changed system-info\nsystem-info=0\nother=a=b\n";
        expect(PackageSettings.value(settings, "system-info").equals("0"), "NEMESIS 설정 값");
        expect(PackageSettings.value(settings, "other").equals("a=b"), "값에 = 가 있음");
        expect(PackageSettings.value(settings, "system").isEmpty(), "비슷한 이름");
        expect(PackageSettings.value("", "system-info").isEmpty() && PackageSettings.value(null, "system-info").isEmpty(), "파일 없음(옛 NEMESIS)");
        expect(PackageSettings.words("").isEmpty() && PackageSettings.words("a,b").size() == 2, "여러 개 고르는 설정");
        expect(PackageSettings.infoText("a 'b'\n c\\d").equals("a b c d"), "명령에 넣을 수 없는 글자");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 400; i++) longText.append('가');
        expect(RootCommand.fits("/system/xbin/nemesis setting set --quiet Quick-Home-Launcher boot-slow-list '" + PackageSettings.infoText(longText.toString()) + "'"), "긴 안내 글도 명령 하나에 들어감");

        ProcessUsage.Entry entry = ProcessUsage.parseStat(stat(77, "a (b) c", 300, 50, 4200, 2560));
        expect(entry.pid == 77 && entry.name.equals("a (b) c") && entry.cpuTicks == 350, "괄호·공백이 든 이름");
        expect(entry.startSeconds() == 42 && entry.memoryKb == 10240, "시작 시각과 메모리");
        for (String broken : new String[]{"", "77", "77 (a", "77 (a)", "77 (a) S 1 2", "x (a) S 1 1 1 0 -1 0 0 0 0 0 1 1 0 0 20 0 1 0 5 1 1"})
            expect(ProcessUsage.parseStat(broken) == null, "깨진 stat: " + broken);

        same("danpungwifi.ApDaemon", ProcessUsage.readableName("/system/bin/app_process\0/system/bin\0danpungwifi.ApDaemon\0daemon\0"));
        same("dp-usbwifi-provider", ProcessUsage.readableName("/system/bin/app_process\0/system/bin\0--nice-name=dp-usbwifi-provider\0X\0"));
        same("sh Danpung-Only-WiFidriver/service.sh", ProcessUsage.readableName("sh\0/data/nemesis/apps/Danpung-Only-WiFidriver/service.sh\0"));
        same("sh", ProcessUsage.readableName("sh\0-c\0exec 9</;echo 1 >/dev/null;\0"));
        same("system_server", ProcessUsage.readableName("system_server\0\0\0"));
        same("logcat", ProcessUsage.readableName("logcat\0-v\0time\0"));
        same("단풍전용드라이버", ProcessUsage.label("danpungwifi.ApDaemon"));
        same("이 홈 런처", ProcessUsage.label("io.github.skystory.quickhomelauncher"));
        same("com.example.app", ProcessUsage.label("com.example.app"));
        same("example.app", SystemMonitor.shortName("com.example.app"));

        File proc = Files.createTempDirectory("proc").toFile();
        write(new File(proc, "stat"), "cpu 1000 0 0 1000 0 0 0 0\n");
        write(new File(proc, "10/stat"), stat(10, "one", 100, 0, 500, 256));
        write(new File(proc, "10/cmdline"), "zygote\0");
        write(new File(proc, "11/stat"), stat(11, "kworker/0:1", 40, 0, 100, 0));
        write(new File(proc, "11/cmdline"), "");
        write(new File(proc, "12/stat"), stat(12, "reused", 900, 0, 600, 256));
        write(new File(proc, "12/cmdline"), "old\0");
        write(new File(proc, "self/stat"), stat(99, "self", 1, 1, 1, 1));
        ProcessUsage reader = new ProcessUsage(proc);
        ProcessUsage.Snapshot before = reader.read();
        expect(before.entries.size() == 3 && !before.entries.containsKey(99), "숫자 폴더만");
        same("[kworker/0:1]", before.entries.get(11).name);

        write(new File(proc, "stat"), "cpu 1200 0 0 1200 0 0 0 0\n");
        write(new File(proc, "10/stat"), stat(10, "one", 200, 0, 500, 2560));
        write(new File(proc, "10/cmdline"), "com.example.app\0");
        write(new File(proc, "12/stat"), stat(12, "reused", 8, 0, 9000, 256));
        write(new File(proc, "12/cmdline"), "new\0");
        ProcessUsage.Snapshot after = reader.read();
        List<ProcessUsage.Usage> usages = ProcessUsage.compare(before, after);
        expect(usages.get(0).entry.pid == 10 && Math.abs(usages.get(0).percent - 25) < 0.001, "전체를 100% 로 본 사용량");
        same("com.example.app", usages.get(0).entry.name);
        expect(usages.get(1).entry.name.equals("new") && Math.abs(usages.get(1).percent - 2) < 0.001, "다시 쓰인 번호는 새 프로세스");
        same("com.example.app 25.0%(10MB), new 2.0%(1MB)", ProcessUsage.summary(usages, 10));
        expect(ProcessUsage.compare(after, after).isEmpty(), "시간이 흐르지 않음");
        expect(ProcessUsage.compare(null, after).size() == 3, "부팅부터 평균");
        expect(ProcessUsage.compare(null, new ProcessUsage.Snapshot(null, after.entries)).isEmpty(), "전체 CPU 를 못 읽음");
        same("(읽지 못함)", ProcessUsage.summary(ProcessUsage.compare(after, after), 5));
        same("example.app 25% · new 2%", SystemMonitor.topText(usages));
        same("[5초 com.example.app, 90초 new]", ProcessUsage.startOrder(after, 1000).toString());
        expect(ProcessUsage.startOrder(after, 10).size() == 2, "긴 목록은 여러 줄");
        expect(new ProcessUsage(new File(proc, "none")).read().entries.isEmpty(), "없는 폴더");

        // 전체 50% 가운데 목록에 있는 것은 27% → 나머지 23% 는 금방 끝난 명령 등
        expect(Math.abs(ProcessUsage.unlistedPercent(before, after, usages) - 23) < 0.001, "목록 밖 사용량");
        expect(ProcessUsage.unlistedPercent(after, after, usages) == -1, "목록 밖을 계산할 수 없음");

        // 켜지는 중에 이름이 바뀌는 프로세스: 같은 pid·시작 시각이어도 새 이름을 따라간다
        write(new File(proc, "20/stat"), stat(20, "sh", 1, 0, 9500, 10));
        write(new File(proc, "20/cmdline"), "sh\0/data/nemesis/apps/x/apd.sh\0");
        same("sh x/apd.sh", reader.read().entries.get(20).name);
        write(new File(proc, "20/cmdline"), "<pre-initialized>\0");
        same("<pre-initialized>", reader.read().entries.get(20).name);
        write(new File(proc, "20/cmdline"), "real_daemon\0");
        same("real_daemon", reader.read().entries.get(20).name);
        write(new File(proc, "20/cmdline"), "ignored\0");
        same("real_daemon", reader.read().entries.get(20).name);
        write(new File(proc, "20/stat"), stat(20, "sh", 1, 0, 9900, 10));
        same("ignored", reader.read().entries.get(20).name);

        // 온도
        same("45°C", DeviceStats.temperatureText(DeviceStats.celsius("45")));
        same("58°C", DeviceStats.temperatureText(DeviceStats.celsius("58200\n")));
        for (String unusable : new String[]{"", "0", "-40000", "999", "250000", "abc"}) same("", DeviceStats.temperatureText(DeviceStats.celsius(unusable)));
        File thermal = new File(proc, "thermal"), hwmon = new File(proc, "hwmon");
        same("", DeviceStats.findTemperaturePath(thermal, hwmon));
        write(new File(hwmon, "hwmon1/device/temp1_input"), "51000");
        same(new File(hwmon, "hwmon1/device/temp1_input").getPath(), DeviceStats.findTemperaturePath(thermal, hwmon));
        write(new File(thermal, "thermal_zone0/temp"), "40");
        write(new File(thermal, "thermal_zone0/type"), "battery");
        same(new File(thermal, "thermal_zone0/temp").getPath(), DeviceStats.findTemperaturePath(thermal, hwmon));
        write(new File(thermal, "thermal_zone1/temp"), "61");
        write(new File(thermal, "thermal_zone1/type"), "CPU-therm");
        same(new File(thermal, "thermal_zone1/temp").getPath(), DeviceStats.findTemperaturePath(thermal, hwmon));
        same("1.20/1.40GHz", DeviceStats.clockText("1200000\n", "1400000"));
        same("", DeviceStats.clockText("", "1400000"));

        // 남은 RAM 과 Wi-Fi 속도
        same("57% (709MB 남음)", DeviceStats.memoryText("MemTotal: 1674120 kB\nMemFree: 143524 kB\nMemAvailable: 726704 kB\n"));
        same("확인 중", DeviceStats.memoryText(""));
        String header = "Inter-|   Receive |  Transmit\n face |bytes packets errs|bytes\n";
        long[] early = DeviceStats.trafficBytes(header + "  lo: 5 1 0 0 0 0 0 0 5 1 0 0 0 0 0 0\n wlan0: 1000 9 0 0 0 0 0 0 2000 8 0 0 0 0 0 0\n", "wlan0");
        expect(early[0] == 1000 && early[1] == 2000, "wlan0 누적");
        long[] later = DeviceStats.trafficBytes("wlan0:3146728 9 0 0 0 0 0 0 526288 8 0 0 0 0 0 0\n", "wlan0");
        expect(later[0] == 3146728 && later[1] == 526288, "콜론 뒤에 빈칸이 없는 큰 값");
        same("Wi-Fi ↓0.6 ↑0.1MB/s", DeviceStats.trafficText(early, later, 5000));
        expect(DeviceStats.trafficBytes(header + " wlan01: 1 1 0 0 0 0 0 0 1 1 0 0 0 0 0 0\n", "wlan0") == null, "이름이 다른 인터페이스");
        same("", DeviceStats.trafficText(null, later, 5000));
        same("", DeviceStats.trafficText(later, early, 5000));
        same("", DeviceStats.trafficText(early, later, 0));

        // 부팅 기록: 늦게 시작하면 지나간 때 가운데 마지막 것부터
        expect(BootReport.firstTarget(BootReport.BOOT_SECONDS, 20) == 0, "부팅 직후");
        expect(BootReport.firstTarget(BootReport.BOOT_SECONDS, 200) == 2, "중간에 시작");
        expect(BootReport.firstTarget(BootReport.BOOT_SECONDS, 5000) == 4, "한참 뒤 설치");

        // 표시 조건과 주기
        expect(!SystemMonitor.needsSampling(false, true, true) && !SystemMonitor.needsSampling(true, false, false), "안 보이면 재지 않음");
        expect(SystemMonitor.needsSampling(true, true, false) && SystemMonitor.needsSampling(true, false, true), "보이면 잼");
        same("1분 5초", SystemMonitor.duration(65));
        expect(ApStatus.pollMs(ApStatus.State.READY, 59) == 5000 && ApStatus.pollMs(ApStatus.State.READY, 60) == 15000, "안정되면 늦춤");
        expect(ApStatus.pollMs(ApStatus.State.WAITING, 600) == 5000, "준비 중에는 그대로");
        same("2.9.4", LauncherApplication.metadataValue("[nemesis]\nid=x\npackage-version=\"2.9.4\"\n", "package-version"));
        same("?", LauncherApplication.metadataValue("", "package-version"));

        // 이 컴퓨터의 실제 /proc 으로 한 번 읽는 비용
        ProcessUsage real = new ProcessUsage(new File("/proc"));
        int processCount = real.read().entries.size();
        for (int i = 0; i < 200; i++) real.read();
        long startNanos = System.nanoTime();
        for (int i = 0; i < 200; i++) real.read();
        System.out.println("실제 /proc: 프로세스 " + processCount + "개, 한 번에 " + (System.nanoTime() - startNanos) / 200 / 1000 + "us");
        System.out.println(passedCount + " system info checks passed");
    }
}
