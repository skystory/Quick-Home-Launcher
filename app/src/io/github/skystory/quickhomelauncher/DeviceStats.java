package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.util.Locale;

/** 온도·CPU 클럭·부하. 차량마다 경로가 달라 읽을 수 있는 것만 쓴다. */
final class DeviceStats {
    private static final String THERMAL_ROOT = "/sys/class/thermal", HWMON_ROOT = "/sys/class/hwmon";
    private static final String CPU_ROOT = "/sys/devices/system/cpu/cpu0/cpufreq/";
    static final double UNKNOWN_TEMPERATURE = Double.NaN;

    /** 처음 찾은 온도 파일. null 이면 아직 찾지 않았고, 빈 문자열이면 이 차에서는 읽을 수 없다. */
    private static volatile String temperaturePath;

    /** 섭씨. 읽을 수 없으면 NaN */
    static double temperature() {
        if (temperaturePath == null) temperaturePath = findTemperaturePath(new File(THERMAL_ROOT), new File(HWMON_ROOT));
        return temperaturePath.isEmpty() ? UNKNOWN_TEMPERATURE : celsius(PerformanceStats.read(temperaturePath, true));
    }

    static String temperatureSource() {
        temperature();                                        // 아직 찾지 않았으면 먼저 찾는다
        return temperaturePath.isEmpty() ? "없음" : temperaturePath;
    }

    /** CPU·SoC 라고 적힌 센서를 먼저 쓰고, 없으면 처음으로 그럴듯한 값을 내는 센서를 쓴다. */
    static String findTemperaturePath(File thermalRoot, File hwmonRoot) {
        String firstReadable = "";
        for (int zone = 0; zone < 12; zone++) {
            File folder = new File(thermalRoot, "thermal_zone" + zone), reading = new File(folder, "temp");
            if (Double.isNaN(celsius(PerformanceStats.read(reading.getPath(), true)))) continue;
            String type = PerformanceStats.read(new File(folder, "type").getPath(), true).toLowerCase(Locale.US);
            if (type.contains("cpu") || type.contains("soc") || type.contains("tsens")) return reading.getPath();
            if (firstReadable.isEmpty()) firstReadable = reading.getPath();
        }
        if (!firstReadable.isEmpty()) return firstReadable;
        for (int index = 0; index < 6; index++) {
            for (String place : new String[]{"/temp1_input", "/device/temp1_input"}) {
                String path = new File(hwmonRoot, "hwmon" + index).getPath() + place;
                if (!Double.isNaN(celsius(PerformanceStats.read(path, true)))) return path;
            }
        }
        return "";
    }

    /** 커널에 따라 45 또는 45000 으로 나온다. 센서가 꺼져 있을 때의 0 이나 터무니없는 값은 버린다. */
    static double celsius(String text) {
        try {
            double value = Double.parseDouble(text.trim());
            if (Math.abs(value) >= 1000) value /= 1000;
            return value > 0 && value < 150 ? value : UNKNOWN_TEMPERATURE;
        } catch (NumberFormatException unreadable) {
            return UNKNOWN_TEMPERATURE;
        }
    }

    static String temperatureText(double celsius) { return Double.isNaN(celsius) ? "" : Math.round(celsius) + "°C"; }

    /** "1.20/1.40GHz"(현재/최고). 뜨거우면 커널이 최고 클럭을 낮추므로 둘을 함께 본다. 읽을 수 없으면 빈 문자열 */
    static String clockText() {
        return clockText(PerformanceStats.read(CPU_ROOT + "scaling_cur_freq", true), PerformanceStats.read(CPU_ROOT + "scaling_max_freq", true));
    }

    static String clockText(String currentKhz, String maximumKhz) {
        try {
            return String.format(Locale.US, "%.2f/%.2fGHz", Long.parseLong(currentKhz.trim()) / 1e6, Long.parseLong(maximumKhz.trim()) / 1e6);
        } catch (NumberFormatException unreadable) {
            return "";
        }
    }

    static final String WIFI_INTERFACE = "wlan0";

    /** /proc/net/dev 에서 {받은 바이트, 보낸 바이트}. 인터페이스가 없으면 null */
    static long[] trafficBytes(String text, String interfaceName) {
        for (String line : text.split("\n")) {
            int colon = line.indexOf(':');
            if (colon < 0 || !line.substring(0, colon).trim().equals(interfaceName)) continue;
            String[] fields = line.substring(colon + 1).trim().split("\\s+");
            if (fields.length < 9) return null;
            try { return new long[]{Long.parseLong(fields[0]), Long.parseLong(fields[8])}; }
            catch (NumberFormatException broken) { return null; }
        }
        return null;
    }

    static long[] wifiTraffic() { return trafficBytes(PerformanceStats.read("/proc/net/dev", false), WIFI_INTERFACE); }

    /** "Wi-Fi ↓0.6 ↑0.1MB/s". 동글이 없거나 방금 다시 꽂아 값이 줄었으면 빈 문자열 */
    static String trafficText(long[] before, long[] after, long elapsedMs) {
        if (before == null || after == null || elapsedMs <= 0 || after[0] < before[0] || after[1] < before[1]) return "";
        double elapsedSeconds = elapsedMs / 1000.0, bytesPerMegabyte = 1024 * 1024;
        double receivedPerSecond = (after[0] - before[0]) / bytesPerMegabyte / elapsedSeconds;
        double sentPerSecond = (after[1] - before[1]) / bytesPerMegabyte / elapsedSeconds;
        return String.format(Locale.US, "Wi-Fi ↓%.1f ↑%.1fMB/s", receivedPerSecond, sentPerSecond);
    }

    /** "56% (704MB 남음)" */
    static String memoryText(String memoryInformation) {
        long[] memory = PerformanceStats.memoryKb(memoryInformation);
        return PerformanceStats.percent(PerformanceStats.memoryPercent(memoryInformation)) + (memory == null ? "" : " (" + memory[1] / 1024 + "MB 남음)");
    }

    /** 1분 평균 부하(실행을 기다리는 작업 수) */
    static String load() {
        String text = PerformanceStats.read("/proc/loadavg", true).trim();
        int space = text.indexOf(' ');
        return space < 0 ? "?" : text.substring(0, space);
    }
}
