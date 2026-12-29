package io.github.skystory.quickhomelauncher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Build;
import android.os.StatFs;
import android.util.DisplayMetrics;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * 헤드유닛이 어떤 시스템 정보를 내주는지 조사해 파일 하나로 남긴다. 다음에 화면에 넣을 항목을 고르기 위한 것이다.
 * 읽기만 한다. 값을 읽는 파일은 이름이 온도·클럭·전압처럼 알려진 것으로 한정하고, 나머지는 이름만 적는다.
 * 일련번호·MAC 주소·차대번호·Wi-Fi 이름과 비밀번호 같은 값은 가린다.
 */
final class SystemSurvey {
    static final String REPORT_NAME = "system-survey.log", DENIED_NAME = "system-survey-denied.txt";
    private static final int MAX_DEPTH = 12, MAX_FOLDERS = 12000, MAX_VALUES = 1500, MAX_RESAMPLED = 500, VALUE_CHARS = 300;
    private static final long SAMPLE_GAP_MS = 2000L;

    /** 값을 읽어도 되는 sysfs 파일 이름 */
    private static final Pattern VALUE_NAME = Pattern.compile(
            "temp|temp\\d+_.*|.*_temp|.*temperature.*|.*_temp_.*|trip_point_.*|cur_state|max_state|mode|policy|type"
            + "|(temp|in|curr|power|fan|energy|humidity)\\d+_(input|label|max|crit)|in_.*_(raw|input|scale|offset)"
            + "|.*freq|.*freq_.*|.*frequenc.*|.*governor|time_in_state|total_trans|clock|clk|.*_clk|.*_clock|rate|.*_rate"
            + "|.*volt.*|microvolts|microamps|.*_uv|.*_now|capacity|online|health|technology"
            + "|.*util.*|.*_load|load|.*busy.*|.*throttl.*|.*usage.*|brightness|actual_brightness|max_brightness|pwm\\d*|fan.*|count");
    /** 이름은 맞지만 여기저기 흔해서 값이 뜻이 있는 폴더에서만 읽는 것 */
    private static final Pattern COMMON_NAME = Pattern.compile("mode|policy|type|count|clock|rate|online|name");
    private static final Pattern MEANINGFUL_FOLDER = Pattern.compile(".*(thermal|hwmon|power_supply|cooling|cpufreq|devfreq|mali|gpu|tsens|adc).*");
    private static final Pattern SECRET_KEY = Pattern.compile(
            ".*(serial|imei|imsi|iccid|msisdn|macaddr|mac_addr|bdaddr|_mac|\\.mac|address|addr|ssid|psk|passw|passphrase|secret|token|apikey|vin\\b|phone|"
            + "account|email|hostname|host_name|device_name|devicename|devname|bt\\.name|bluetooth\\.name|latitude|longitude|location).*");
    private static final Pattern MAC_ADDRESS = Pattern.compile("\\b([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\\b");
    private static final Pattern VEHICLE_NUMBER = Pattern.compile("\\b(?=[A-Z0-9]*[A-Z])(?=[A-Z0-9]*\\d)[A-HJ-NPR-Z0-9]{17}\\b");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");
    static final String HIDDEN = "(가림)";

    private static final String[] PROC_FILES = {
            "cpuinfo", "meminfo", "loadavg", "uptime", "stat", "version", "vmstat", "buddyinfo", "swaps", "partitions", "diskstats", "mounts",
            "clocks", "interrupts", "softirqs", "modules", "devices", "misc", "net/dev", "net/wireless", "asound/cards", "asound/pcm"};
    private static final String[] INVENTORY_FOLDERS = {
            "/proc", "/sys/class", "/sys/bus", "/sys/devices", "/sys/devices/platform", "/sys/devices/system/cpu", "/sys/module"};
    private static final String[] CLASS_FOLDERS = {
            "thermal", "hwmon", "power_supply", "devfreq", "regulator", "backlight", "leds", "iio", "rtc", "graphics", "misc", "net", "block",
            "video4linux", "sound", "input", "i2c-dev", "watchdog", "pwm", "switch", "extcon"};

    private final Writer out;
    private final List<String> denied = new ArrayList<>();
    /** 지금 읽는 곳. 드라이버가 응답하지 않아 멈추면 어디서 멈췄는지 알 수 있다. */
    private volatile String reading = "";
    private final Map<String, String> values = new LinkedHashMap<>();

    private SystemSurvey(Writer out) { this.out = out; }

    /** 정해진 시간 안에 조사하고 그때까지 적힌 파일을 돌려준다. 백그라운드 스레드에서 부른다. */
    static File collect(final Context context, final File folder, long limitMs) throws IOException, InterruptedException {
        final File report = new File(folder, REPORT_NAME), deniedList = new File(folder, DENIED_NAME);
        final Writer writer = new OutputStreamWriter(new FileOutputStream(report), "UTF-8");
        try (Writer empty = new OutputStreamWriter(new FileOutputStream(deniedList), "UTF-8")) { empty.write(""); }
        final SystemSurvey survey = new SystemSurvey(writer);
        Thread worker = new Thread("quick-home-system-survey") {
            @Override public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                for (Step step : survey.steps(context, deniedList)) {
                    // 한 단계가 실패해도 나머지는 조사한다
                    try { step.run(); }
                    catch (InterruptedException stopped) { return; }
                    catch (IOException | RuntimeException | LinkageError failed) {
                        EventLog.error("시스템 정보 조사(" + survey.reading + ")", failed);
                    }
                }
            }
        };
        worker.setDaemon(true);
        worker.start();
        worker.join(limitMs);
        boolean unfinished = worker.isAlive();
        if (unfinished) {
            worker.interrupt();
            // 멈춘 스레드가 쓰던 스트림은 건드리지 않고 따로 이어 쓴다
            try (Writer note = new OutputStreamWriter(new FileOutputStream(report, true), "UTF-8")) {
                note.write("\n!! 시간이 다 되어 여기까지만 조사했습니다. 마지막으로 읽던 곳: " + survey.reading + "\n");
            }
        } else {
            writer.close();
        }
        EventLog.write("시스템", "정보 조사: 값 " + survey.values.size() + "개, 앱 권한으로 못 읽음 " + survey.denied.size() + "개"
                + (unfinished ? ", 시간 초과(" + survey.reading + ")" : ""));
        return report;
    }

    private interface Step { void run() throws IOException, InterruptedException; }

    private Step[] steps(final Context context, final File deniedList) {
        return new Step[]{
                new Step() { public void run() throws IOException { introduction(context); } },
                new Step() { public void run() throws IOException { androidInformation(context); } },
                new Step() { public void run() throws IOException, InterruptedException {
                    scan(new File("/sys/devices"), new File("/sys/module"), SAMPLE_GAP_MS);
                } },
                new Step() { public void run() throws IOException { writeDenied(deniedList); } },
                new Step() { public void run() throws IOException { properties(); } },
                new Step() { public void run() throws IOException { kernelFiles(new File("/proc")); } },
                new Step() { public void run() throws IOException { inventory(); } },
                new Step() { public void run() throws IOException { line("\n== 앱에서 읽은 부분 끝 =="); } }
        };
    }

    /** 중간에 멈춰도 앞부분은 남도록 줄마다 바로 쓴다. */
    private void line(String text) throws IOException {
        out.write(mask(text));
        out.write('\n');
        out.flush();
    }

    private void section(String title) throws IOException { line("\n== " + title + " =="); }

    private void introduction(Context context) throws IOException {
        line("Quick-Home-Launcher 시스템 정보 조사");
        line("앱: " + LauncherApplication.version(context) + ", 펌웨어: " + LauncherApplication.firmware());
        line("지금 화면에 나오는 것: CPU 사용률, RAM 사용률, 온도(" + DeviceStats.temperatureSource() + "), 프로세스별 CPU·메모리, CPU 클럭, 부하");
        line("[앱]에 있는 값은 그대로 화면에 넣을 수 있고, 뒤의 [root]에 있는 값은 NEMESIS root 명령이 필요해 부담이 더 큽니다.");
        line("일련번호·MAC 주소·차대번호·Wi-Fi 이름과 비밀번호 같은 값은 " + HIDDEN + "로 바꿨습니다.");
    }

    // ---- Android 가 알려 주는 정보 ----

    private interface Item { String read() throws Exception; }

    private void item(String title, Item item) throws IOException {
        reading = title;
        String value;
        try { value = item.read(); }
        catch (Exception | LinkageError unavailable) { value = "(읽지 못함: " + unavailable + ")"; }
        line(title + ": " + value);
    }

    private void androidInformation(final Context context) throws IOException {
        section("[앱] Android 정보");
        item("기기", new Item() { public String read() {
            return Build.MANUFACTURER + " / " + Build.MODEL + " / " + Build.BOARD + " / " + Build.HARDWARE + " / Android " + Build.VERSION.RELEASE
                    + " / 코어 " + Runtime.getRuntime().availableProcessors() + "개";
        } });
        item("메모리", new Item() { public String read() {
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            ActivityManager manager = (ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            manager.getMemoryInfo(memory);
            return "전체 " + megabytes(memory.totalMem) + ", 쓸 수 있음 " + megabytes(memory.availMem) + ", 부족 기준 " + megabytes(memory.threshold)
                    + ", 부족 상태 " + (memory.lowMemory ? "예" : "아니요") + ", 앱 한도 " + manager.getMemoryClass() + "MB"
                    + ", OpenGL ES 0x" + Integer.toHexString(manager.getDeviceConfigurationInfo().reqGlEsVersion);
        } });
        for (final String path : new String[]{"/data", "/system", "/cache", "/storage/sdcard0"}) {
            item("저장 공간 " + path, new Item() { public String read() {
                StatFs space = new StatFs(path);
                return "전체 " + megabytes(space.getTotalBytes()) + ", 남음 " + megabytes(space.getAvailableBytes());
            } });
        }
        item("네트워크 누적", new Item() { public String read() {
            return "받음 " + megabytes(TrafficStats.getTotalRxBytes()) + ", 보냄 " + megabytes(TrafficStats.getTotalTxBytes());
        } });
        item("화면", new Item() { public String read() {
            DisplayMetrics display = context.getResources().getDisplayMetrics();
            return display.widthPixels + "x" + display.heightPixels + ", " + display.densityDpi + "dpi";
        } });
        item("전원·배터리", new Item() { public String read() {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) return "없음";
            return "온도 " + battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) + ", 전압 " + battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                    + ", 잔량 " + battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) + ", 상태 " + battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    + " (-1·0 이면 값이 없는 것)";
        } });
        item("센서", new Item() { public String read() {
            StringBuilder names = new StringBuilder();
            for (Sensor sensor : ((SensorManager)context.getSystemService(Context.SENSOR_SERVICE)).getSensorList(Sensor.TYPE_ALL))
                names.append(names.length() == 0 ? "" : ", ").append(sensor.getName()).append("(종류 ").append(sensor.getType()).append(')');
            return names.length() == 0 ? "없음" : names.toString();
        } });
    }

    private static String megabytes(long bytes) { return bytes < 0 ? "모름" : bytes / (1024 * 1024) + "MB"; }

    // ---- /sys: 온도·클럭·전압 등을 이름으로 찾는다 ----

    private int folderCount;
    private final Map<String, Integer> otherNames = new TreeMap<>();

    void scan(File devices, File modules, long gapMs) throws IOException, InterruptedException {
        section("[앱] 센서·클럭·전압 등 하드웨어 값 (경로 = 값)");
        walk(devices, devices.getCanonicalPath(), 0);
        walk(modules, modules.getCanonicalPath(), 0);
        if (values.isEmpty()) line("(없음)");

        // 2초 간격으로 두 번 더 읽어 살아 있는 값을 찾는다
        Map<String, List<String>> samples = new LinkedHashMap<>();
        for (Map.Entry<String, String> value : values.entrySet()) {
            boolean worthRepeating = value.getValue().matches("-?\\d+.*") && value.getValue().length() < 40 && samples.size() < MAX_RESAMPLED;
            if (worthRepeating) samples.put(value.getKey(), new ArrayList<>(Arrays.asList(value.getValue())));
        }
        for (int round = 0; round < 2; round++) {
            Thread.sleep(gapMs);
            for (Map.Entry<String, List<String>> sample : samples.entrySet()) sample.getValue().add(readValue(new File(sample.getKey())));
        }

        List<String> temperatures = new ArrayList<>(), changing = new ArrayList<>();
        for (Map.Entry<String, String> value : values.entrySet()) {
            String path = value.getKey();
            List<String> sampled = samples.get(path);
            boolean changed = sampled != null && !(sampled.get(0).equals(sampled.get(1)) && sampled.get(1).equals(sampled.get(2)));
            if (changed) changing.add(path + " = " + sampled.get(0) + " → " + sampled.get(1) + " → " + sampled.get(2));
            String name = path.substring(path.lastIndexOf('/') + 1);
            boolean temperature = name.contains("temp") && !name.contains("trip") && !Double.isNaN(DeviceStats.celsius(value.getValue()));
            if (temperature) temperatures.add(path + " = " + DeviceStats.temperatureText(DeviceStats.celsius(value.getValue())));
        }
        list("[앱] 요약: 온도로 보이는 값", temperatures);
        list("[앱] 요약: 4초 동안 변한 값", changing);
        list("[앱] 앱 권한으로 읽지 못한 값([root]에서 다시 읽음)", denied);

        section("읽지 않은 파일 이름(개수) — 여기서 쓸 만한 이름을 찾으면 다음 조사에 넣습니다");
        StringBuilder names = new StringBuilder();
        for (Map.Entry<String, Integer> name : otherNames.entrySet())
            names.append(names.length() == 0 ? "" : ", ").append(name.getKey()).append('(').append(name.getValue()).append(')');
        line(names.toString());
        line("살펴본 폴더 " + folderCount + "개" + (folderCount >= MAX_FOLDERS || values.size() >= MAX_VALUES ? " (너무 많아 중간에 멈춤)" : ""));
    }

    private void list(String title, List<String> lines) throws IOException {
        section(title);
        if (lines.isEmpty()) line("(없음)");
        for (String text : lines) line(text);
    }

    /** 심볼릭 링크는 따라가지 않는다. 같은 장치를 여러 번 읽거나 끝없이 도는 것을 막는다. */
    private void walk(File folder, String realPath, int depth) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (depth > MAX_DEPTH || folderCount >= MAX_FOLDERS || values.size() >= MAX_VALUES) return;
        reading = realPath;
        File[] children = folder.listFiles();
        if (children == null) return;
        folderCount++;
        Arrays.sort(children);
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                String childPath = realPath + "/" + name;
                if (child.getCanonicalPath().equals(childPath)) walk(child, childPath, depth + 1);
            } else if (readable(realPath, name)) {
                if (!child.canRead()) denied.add(child.getPath());
                else {
                    String value = readValue(child);
                    values.put(child.getPath(), value);
                    line(child.getPath() + " = " + value);     // 시간이 모자라도 찾은 값은 남게 바로 적는다
                }
            } else if (!name.startsWith(".") && !name.startsWith("__") && !name.matches("\\d+")) {      // 모듈 섹션과 인터럽트 번호는 뺀다
                Integer count = otherNames.get(name);
                if (count != null || otherNames.size() < 1500) otherNames.put(name, count == null ? 1 : count + 1);
            }
        }
    }

    static boolean readable(String folder, String fileName) {
        String name = fileName.toLowerCase(Locale.US), place = folder.toLowerCase(Locale.US);
        if (COMMON_NAME.matcher(name).matches()) return MEANINGFUL_FOLDER.matcher(place).matches();
        return VALUE_NAME.matcher(name).matches();
    }

    private String readValue(File file) {
        reading = file.getPath();
        byte[] buffer = new byte[4096];
        try (FileInputStream in = new FileInputStream(file)) {
            int length = in.read(buffer);
            String text = length <= 0 ? "" : new String(buffer, 0, length, "UTF-8").trim().replaceAll("\\s*\\n\\s*", " / ");
            return text.isEmpty() ? "(빈 값)" : text.length() > VALUE_CHARS ? text.substring(0, VALUE_CHARS) + "…" : text;
        } catch (IOException | RuntimeException failed) {
            return "(읽기 실패: " + failed.getMessage() + ")";
        }
    }

    private void writeDenied(File target) throws IOException {
        try (Writer list = new OutputStreamWriter(new FileOutputStream(target), "UTF-8")) {
            for (String path : denied) list.write(path + "\n");
        }
    }

    // ---- 시스템 속성과 커널 정보 ----

    private void properties() throws IOException {
        section("[앱] 시스템 속성(getprop)");
        reading = "getprop";
        Process process = new ProcessBuilder("/system/bin/getprop").redirectErrorStream(true).start();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"))) {
            for (String text; (text = in.readLine()) != null; ) line(maskProperty(text));
        } finally { process.destroy(); }
    }

    private void kernelFiles(File proc) throws IOException {
        for (String name : PROC_FILES) {
            File file = new File(proc, name);
            if (!file.exists()) continue;
            section("[앱] /proc/" + name);
            reading = file.getPath();
            String text = PerformanceStats.read(file.getPath(), false);
            if (text.isEmpty()) line("(읽지 못함)");
            else for (String row : text.split("\n")) line(row.toLowerCase(Locale.US).startsWith("serial") ? "Serial: " + HIDDEN : row);
        }
    }

    /** 무엇이 있는지 이름만 적는다. */
    private void inventory() throws IOException {
        section("[앱] 있는 것들의 이름");
        for (String path : INVENTORY_FOLDERS) line(path + ": " + names(new File(path)));
        for (String name : CLASS_FOLDERS) {
            File folder = new File("/sys/class", name);
            if (folder.exists()) line(folder.getPath() + ": " + names(folder));
        }
    }

    private String names(File folder) {
        reading = folder.getPath();
        String[] names = folder.list();
        if (names == null) return "(읽지 못함)";
        Arrays.sort(names);
        StringBuilder text = new StringBuilder();
        for (String name : names) {
            if (name.matches("\\d+")) continue;                // /proc 의 프로세스 번호
            text.append(text.length() == 0 ? "" : ", ").append(name);
        }
        return text.length() == 0 ? "(비어 있음)" : text.toString();
    }

    // ---- 가리기 ----

    static String mask(String text) {
        String masked = MAC_ADDRESS.matcher(text).replaceAll(HIDDEN);
        masked = VEHICLE_NUMBER.matcher(masked).replaceAll(HIDDEN);
        return EMAIL.matcher(masked).replaceAll(HIDDEN);
    }

    /** "[이름]: [값]" 에서 개인 정보로 보이는 이름의 값만 가린다. 비어 있으면 그대로 둔다. */
    static String maskProperty(String text) {
        int middle = text.indexOf("]: [");
        if (middle < 0) return text;
        boolean secret = SECRET_KEY.matcher(text.substring(0, middle).toLowerCase(Locale.US)).matches();
        boolean empty = text.substring(middle + 4).equals("]");
        return secret && !empty ? text.substring(0, middle + 4) + HIDDEN + "]" : text;
    }

    /** 검사에서 가짜 폴더로 실행한다. */
    static SystemSurvey forCheck(Writer out) { return new SystemSurvey(out); }
    List<String> deniedPaths() { return denied; }
}
