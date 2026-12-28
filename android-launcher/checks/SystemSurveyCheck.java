package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;

/** 시스템 정보 조사: 무엇을 읽고 무엇을 가리는지 가짜 폴더로 검사 */
public final class SystemSurveyCheck {
    private static int passedCount;

    private static void expect(boolean passed, String title) {
        if (!passed) throw new AssertionError(title);
        passedCount++;
    }

    private static File write(File file, String text) throws IOException {
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(text.getBytes("UTF-8")); }
        return file;
    }

    public static void main(String[] args) throws Exception {
        String thermal = "/sys/devices/virtual/thermal/thermal_zone0", other = "/sys/devices/platform/uart";
        for (String name : new String[]{"temp", "type", "mode", "trip_point_0_temp", "cur_state"})
            expect(SystemSurvey.readable(thermal, name), "읽음: " + name);
        for (String name : new String[]{"scaling_cur_freq", "cpuinfo_max_freq", "microvolts", "temp1_input", "in_voltage0_raw", "gpu_utilization", "actual_brightness"})
            expect(SystemSurvey.readable(other, name), "읽음: " + name);
        for (String name : new String[]{"type", "mode", "count", "uevent", "serial", "address", "product", "loading", "descriptors", "remove", "unbind", "data", "firmware_path"})
            expect(!SystemSurvey.readable(other, name), "읽지 않음: " + name);

        expect(SystemSurvey.mask("wlan0 aa:BB:0c:11:22:33 up").equals("wlan0 (가림) up"), "MAC 주소");
        expect(SystemSurvey.mask("id KMHL14JA5MA123456 x").equals("id (가림) x"), "차대번호");
        expect(SystemSurvey.mask("someone@example.com").equals("(가림)"), "메일 주소");
        String version = "[ro.build.product]: [DN823HEV.KOR.S5W_M.V040.001.261103]";
        expect(SystemSurvey.mask(version).equals(version) && SystemSurvey.maskProperty(version).equals(version), "펌웨어 버전은 그대로");
        for (String secret : new String[]{"ro.serialno", "wifi.ap.ssid", "persist.x.passphrase", "net.hostname", "persist.bt.name", "ro.boot.btmacaddr", "gsm.imei", "car.vin"})
            expect(SystemSurvey.maskProperty("[" + secret + "]: [value]").equals("[" + secret + "]: [(가림)]"), "가림: " + secret);
        for (String open : new String[]{"ro.board.platform", "dalvik.vm.heapsize", "sys.danpung.wlan", "ro.product.name", "persist.sys.timezone"})
            expect(SystemSurvey.maskProperty("[" + open + "]: [value]").endsWith("[value]"), "그대로: " + open);
        expect(SystemSurvey.maskProperty("[ro.serialno]: []").endsWith("[]"), "빈 값은 비었다고 보임");

        File root = Files.createTempDirectory("sys").toFile().getCanonicalFile();
        File devices = new File(root, "devices"), modules = new File(root, "module");
        final File changing = write(new File(devices, "virtual/thermal/thermal_zone0/temp"), "51000\n");
        write(new File(devices, "virtual/thermal/thermal_zone0/type"), "cpu\n");
        write(new File(devices, "platform/uart/serial"), "SECRET123");
        write(new File(devices, "platform/uart/regulator/microvolts"), "1100000\n");
        write(new File(devices, "platform/table/time_in_state"), "600000 10\n1400000 20\n");
        write(new File(modules, "mali/parameters/mali_gpu_utilization"), "12\n");
        Files.createSymbolicLink(new File(devices, "platform/uart/loop").toPath(), devices.toPath());
        StringWriter report = new StringWriter();
        SystemSurvey survey = SystemSurvey.forCheck(report);
        Thread heat = new Thread() { public void run() {
            try { Thread.sleep(150); write(changing, "52000\n"); } catch (Exception e) { throw new IllegalStateException(e); }
        } };
        heat.start();
        survey.scan(devices, modules, 300);
        String text = report.toString();
        expect(text.contains("thermal_zone0/temp = 51000 → 52000 → 52000"), "변한 값");
        expect(text.contains("온도로 보이는 값 ==\n" + changing.getPath() + " = 51°C"), "온도 요약");
        expect(text.contains("microvolts = 1100000\n") && text.contains("mali_gpu_utilization = 12\n"), "전압과 GPU");
        expect(text.contains("time_in_state = 600000 10 / 1400000 20"), "여러 줄 값");
        expect(!text.contains("SECRET123") && text.contains("serial(1)"), "읽지 않은 파일은 이름만");
        expect(!text.contains("/loop/"), "링크를 따라가지 않음");
        expect(survey.deniedPaths().isEmpty(), "읽지 못한 값 없음");

        expect(LogExport.surveyCommand("/data/x/a.log", "/data/x/b.txt").length() < 1000, "root 명령 길이");
        System.out.println(passedCount + " system survey checks passed");
    }
}
