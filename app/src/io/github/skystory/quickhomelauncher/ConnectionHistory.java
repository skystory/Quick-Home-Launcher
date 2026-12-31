package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 부팅마다 블루투스와 프로젝션이 연결되기까지 걸린 시간. "부팅 빠르게"를 켠 부팅과 끈 부팅을 비교할 수 있게 남긴다.
 * 앱의 files 폴더에 한 줄에 하나씩 "날짜|앱 버전|블루투스 초|프로젝션 초|프로젝션 이름|켠 기능"으로 적고, 업데이트할 때 옮긴다.
 */
final class ConnectionHistory {
    static final String FILE_NAME = "connection-times.txt";
    static final int LIMIT = 60;
    static final String BOOST_OFF = "끔";

    static final class Boot {
        final String date, version, projection, boost;
        final long bluetoothSeconds, projectionSeconds;            // 연결되지 않았으면 음수
        Boot(String date, String version, long bluetoothSeconds, long projectionSeconds, String projection, String boost) {
            this.date = date; this.version = version; this.projection = projection; this.boost = boost;
            this.bluetoothSeconds = bluetoothSeconds; this.projectionSeconds = projectionSeconds;
        }
        String line() { return date + "|" + version + "|" + bluetoothSeconds + "|" + projectionSeconds + "|" + projection + "|" + boost; }
        String describe() {
            return "블루투스 " + seconds(bluetoothSeconds) + ", " + (projection.isEmpty() ? "프로젝션" : projection) + " " + seconds(projectionSeconds)
                    + " (부팅 빠르게: " + boost + ")";
        }
    }

    private static String seconds(long value) { return value < 0 ? "연결 안 됨" : value + "초"; }

    /** 켠 기능을 짧게. 모두 꺼져 있으면 "끔" */
    static String boost(boolean bluetoothFirst, boolean slowApps, int quietApps) {
        String text = (bluetoothFirst ? "블루투스 먼저·" : "") + (slowApps ? "앱 천천히·" : "") + (quietApps > 0 ? "앱 쉬게 " + quietApps + "·" : "");
        return text.isEmpty() ? BOOST_OFF : text.substring(0, text.length() - 1);
    }

    /** 망가진 줄은 버린다. */
    static List<Boot> parse(String text) {
        List<Boot> boots = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] parts = line.trim().split("[|]", -1);
            if (parts.length != 6 || parts[5].isEmpty()) continue;
            try { boots.add(new Boot(parts[0], parts[1], Long.parseLong(parts[2]), Long.parseLong(parts[3]), parts[4], parts[5])); }
            catch (NumberFormatException broken) { /* 망가진 줄 */ }
        }
        return boots;
    }

    static List<Boot> load(File folder) {
        File file = new File(folder, FILE_NAME);
        return parse(PerformanceStats.read((file.exists() ? file : new File(RootCommand.PACKAGE_DIR, FILE_NAME)).getPath(), false));
    }

    static void add(File folder, Boot boot) throws IOException {
        List<Boot> boots = load(folder);
        boots.add(boot);
        StringBuilder text = new StringBuilder();
        for (Boot kept : boots.subList(Math.max(0, boots.size() - LIMIT), boots.size())) text.append(kept.line()).append('\n');
        File file = new File(folder, FILE_NAME), temporary = new File(folder, FILE_NAME + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(text.toString().getBytes("UTF-8"));
            output.getFD().sync();
        }
        if (!temporary.renameTo(file)) throw new IOException("바꾸지 못함: " + file);
    }

    /** 마지막으로 쓴 프로젝션. 한 번도 연결된 적이 없으면 빈 문자열 */
    static String lastProjection(List<Boot> boots) {
        for (int i = boots.size() - 1; i >= 0; i--) if (!boots.get(i).projection.isEmpty()) return boots.get(i).projection;
        return "";
    }

    /** "켬 5번: 블루투스 35초·Android Auto 42초 / 끔 3번: …" 가운데 값이라 한두 번 늦은 부팅에 흔들리지 않는다. */
    static String compare(List<Boot> boots) {
        String on = group(boots, true), off = group(boots, false);
        return on.isEmpty() ? off : off.isEmpty() ? on : on + " / " + off;
    }

    private static String group(List<Boot> boots, boolean boosted) {
        List<Long> bluetooth = new ArrayList<>(), projection = new ArrayList<>();
        int count = 0;
        for (Boot boot : boots) {
            if (boot.boost.equals(BOOST_OFF) == boosted) continue;
            count++;
            if (boot.bluetoothSeconds >= 0) bluetooth.add(boot.bluetoothSeconds);
            if (boot.projectionSeconds >= 0) projection.add(boot.projectionSeconds);
        }
        return count == 0 ? "" : (boosted ? "켬 " : "끔 ") + count + "번: 블루투스 " + middle(bluetooth) + "·폰 화면 " + middle(projection);
    }

    private static String middle(List<Long> values) {
        if (values.isEmpty()) return "기록 없음";
        Collections.sort(values);
        int half = values.size() / 2;
        return (values.size() % 2 == 1 ? values.get(half) : (values.get(half - 1) + values.get(half)) / 2) + "초";
    }

    /** 저장하는 로그의 머리말에 넣을 표 */
    static String table(List<Boot> boots) {
        if (boots.isEmpty()) return "(아직 없음)";
        StringBuilder text = new StringBuilder("가운데 값 — " + compare(boots));
        for (Boot boot : boots) text.append('\n').append(boot.date).append(' ').append(boot.version).append(" | ").append(boot.describe());
        return text.toString();
    }

    private ConnectionHistory() {}
}
