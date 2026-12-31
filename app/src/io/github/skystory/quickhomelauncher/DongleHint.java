package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.util.Arrays;

/**
 * root 없이 읽는, 동글 상태가 바뀌었을 수 있다는 단서. 판정에는 쓰지 않고 root 로 확인할 때를 정하는 데만 쓴다(ProbeSchedule).
 */
final class DongleHint {
    private static final String WIFI_INTERFACE = "wlan0";
    final boolean wifiInterface;
    /** 동글·USB·데몬. 바뀌면 언제나 바로 확인한다. */
    private final String devices;
    /** 단풍의 무선 모드, 핫스팟, 폰 연결 */
    private final String details;

    DongleHint(boolean wifiInterface, String devices, String details) {
        this.wifiInterface = wifiInterface;
        this.devices = devices;
        this.details = details;
    }

    boolean sameDevices(DongleHint other) { return other != null && wifiInterface == other.wifiInterface && devices.equals(other.devices); }
    boolean sameDetails(DongleHint other) { return other != null && details.equals(other.details); }

    /** 단풍 속성 "1;시각;모드;aa;cp;ip"에서 모드만. 시각은 5초마다 바뀌므로 비교에 쓰지 않는다. */
    static String danpungMode(String property) {
        String[] fields = property.split(";");
        return fields.length > 2 && "1".equals(fields[0]) ? fields[2] : "";
    }

    /** 단서를 읽는다. 읽을 수 없는 차인지는 root 로 읽은 값과 맞춰 본다. 화면 스레드에서 부르지 않는다. */
    static final class Reader {
        /** 단서가 root 로 읽은 값과 이만큼 이어서 다르면 믿지 않는다. */
        static final int MISMATCH_LIMIT = 2;
        private final File networkRoot, usbRoot, processRoot;
        private String daemonPid = "", daemonCommand = "";
        private int mismatches;

        Reader(File networkRoot, File usbRoot, File processRoot) {
            this.networkRoot = networkRoot;
            this.usbRoot = usbRoot;
            this.processRoot = processRoot;
        }

        /** null: 앱 권한으로 읽을 수 없거나 믿을 수 없는 차 */
        synchronized DongleHint read(String danpungProperty, Boolean hotspotOn, String projection) {
            Boolean wifiInterface = wifiInterface();
            if (wifiInterface == null || mismatches >= MISMATCH_LIMIT) return null;
            String[] usbDevices = usbRoot.list();
            if (usbDevices != null) Arrays.sort(usbDevices);
            boolean daemonGone = !daemonPid.isEmpty() && !daemonCommand.equals(commandOf(daemonPid));
            return new DongleHint(wifiInterface, Arrays.toString(usbDevices) + (daemonGone ? " 데몬 없어짐" : ""),
                    danpungMode(danpungProperty) + "|" + hotspotOn + "|" + projection);
        }

        /** root 로 읽은 결과로 데몬의 프로세스 번호를 기억하고, 단서가 맞는지 확인한다. */
        synchronized void learn(String rootOutput, DongleHint before) {
            daemonPid = valueOf(rootOutput, "daemon_pid");
            daemonCommand = daemonPid.isEmpty() ? "" : commandOf(daemonPid);
            if (daemonCommand.isEmpty()) daemonPid = "";       // 앱 권한으로 보이지 않는다. 데몬은 60초마다 root 로 확인한다

            String rootAnswer = valueOf(rootOutput, "wlan");
            if (before == null || rootAnswer.isEmpty()) return;
            boolean rootSees = "yes".equals(rootAnswer);
            Boolean now = wifiInterface();
            // 확인하는 사이에 바뀐 것은 틀린 것이 아니므로 앞뒤가 모두 다를 때만 센다
            boolean wrong = before.wifiInterface != rootSees && (now == null || now != rootSees);
            mismatches = wrong ? mismatches + 1 : 0;
        }

        private Boolean wifiInterface() {
            String[] interfaces = networkRoot.list();
            return interfaces == null || interfaces.length == 0 ? null : Arrays.asList(interfaces).contains(WIFI_INTERFACE);
        }

        private String commandOf(String pid) { return PerformanceStats.read(new File(new File(processRoot, pid), "cmdline").getPath(), true); }

        private static String valueOf(String output, String key) {
            for (String line : output.split("\n")) if (line.startsWith(key + "=")) return line.substring(key.length() + 1).trim();
            return "";
        }
    }
}
