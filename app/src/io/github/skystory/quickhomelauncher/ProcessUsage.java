package io.github.skystory.quickhomelauncher;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 프로세스별 CPU 시간·메모리. Android 4.4 에서는 root 없이 /proc 을 읽을 수 있다.
 * 읽기만 하며 다른 프로세스를 멈추거나 바꾸지 않는다.
 */
final class ProcessUsage {
    static final long TICKS_PER_SECOND = 100, PAGE_KB = 4;
    /** 켜지는 중에는 같은 pid 의 이름이 바뀐다(zygote → 앱, sh → exec 한 데몬). 이만큼 확인한 뒤부터 다시 읽지 않는다. */
    private static final int NAME_CHECKS = 3;

    /** 한 시점의 프로세스 하나 */
    static final class Entry {
        final int pid;
        final String name;
        final boolean kernelThread;
        final long cpuTicks, startTicks, memoryKb;
        private int nameChecks;
        Entry(int pid, String name, boolean kernelThread, long cpuTicks, long startTicks, long memoryKb) {
            this.pid = pid; this.name = name; this.kernelThread = kernelThread;
            this.cpuTicks = cpuTicks; this.startTicks = startTicks; this.memoryKb = memoryKb;
        }
        long startSeconds() { return startTicks / TICKS_PER_SECOND; }
        long cpuSeconds() { return cpuTicks / TICKS_PER_SECOND; }
    }

    /** 두 시점 사이의 사용량. percent 는 기기 전체(모든 코어)를 100% 로 본 값 */
    static final class Usage {
        final Entry entry;
        final double percent;
        Usage(Entry entry, double percent) { this.entry = entry; this.percent = percent; }
    }

    /** 한 시점의 모든 프로세스와 그때의 전체 CPU 시간 */
    static final class Snapshot {
        final PerformanceStats.Cpu cpu;
        final Map<Integer, Entry> entries;
        Snapshot(PerformanceStats.Cpu cpu, Map<Integer, Entry> entries) { this.cpu = cpu; this.entries = entries; }
    }

    private final File procRoot;
    /** 지난번에 읽은 프로세스. pid 와 시작 시각이 같으면 같은 프로세스다. */
    private final Map<Integer, Entry> known = new HashMap<>();
    private final byte[] buffer = new byte[1024];

    ProcessUsage(File procRoot) { this.procRoot = procRoot; }

    Snapshot read() {
        Map<Integer, Entry> entries = new HashMap<>();
        String[] names = procRoot.list();
        if (names != null) {
            for (String name : names) {
                if (name.isEmpty() || name.charAt(0) < '0' || name.charAt(0) > '9') continue;
                Entry entry = readProcess(name);
                if (entry != null) entries.put(entry.pid, entry);
            }
        }
        known.clear();
        known.putAll(entries);
        return new Snapshot(PerformanceStats.cpu(PerformanceStats.read(new File(procRoot, "stat").getPath(), true)), entries);
    }

    private Entry readProcess(String pidText) {
        File folder = new File(procRoot, pidText);
        Entry parsed = parseStat(readText(new File(folder, "stat")));
        if (parsed == null) return null;                      // 읽는 사이에 끝난 프로세스
        Entry before = known.get(parsed.pid);
        int nameChecks = before != null && before.startTicks == parsed.startTicks ? before.nameChecks : 0;
        if (nameChecks >= NAME_CHECKS) {
            Entry same = new Entry(parsed.pid, before.name, before.kernelThread, parsed.cpuTicks, parsed.startTicks, parsed.memoryKb);
            same.nameChecks = nameChecks;
            return same;
        }
        String commandLine = readText(new File(folder, "cmdline"));
        boolean kernelThread = commandLine.replace('\0', ' ').trim().isEmpty();
        String name = kernelThread ? "[" + parsed.name + "]" : readableName(commandLine);
        Entry entry = new Entry(parsed.pid, name, kernelThread, parsed.cpuTicks, parsed.startTicks, parsed.memoryKb);
        entry.nameChecks = nameChecks + 1;
        return entry;
    }

    private String readText(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            int length = in.read(buffer);
            return length <= 0 ? "" : new String(buffer, 0, length, "UTF-8");
        } catch (IOException gone) {
            return "";
        }
    }

    /** 이 이름의 프로세스가 켜진 때(부팅 뒤 초). 없으면 -1 */
    static long startSeconds(File procRoot, String processName) {
        String[] pids = procRoot.list();
        if (pids == null) return -1;
        for (String pid : pids) {
            if (pid.isEmpty() || pid.charAt(0) < '0' || pid.charAt(0) > '9') continue;
            File folder = new File(procRoot, pid);
            String commandLine = PerformanceStats.read(new File(folder, "cmdline").getPath(), true);
            if (!processName.equals(commandLine.split("[\\x00\n]", 2)[0])) continue;
            Entry process = parseStat(PerformanceStats.read(new File(folder, "stat").getPath(), true));
            if (process != null) return process.startSeconds();
        }
        return -1;
    }

    /** /proc/PID/stat. 이름에 공백과 괄호가 들어갈 수 있어 마지막 ')' 뒤부터 센다. */
    static Entry parseStat(String text) {
        int open = text.indexOf('('), close = text.lastIndexOf(')');
        if (open < 1 || close < open || close + 2 > text.length()) return null;
        String[] fields = text.substring(close + 2).trim().split(" ");
        if (fields.length < 22) return null;
        try {
            return new Entry(Integer.parseInt(text.substring(0, open).trim()), text.substring(open + 1, close), false,
                    Long.parseLong(fields[11]) + Long.parseLong(fields[12]), Long.parseLong(fields[19]),
                    Math.max(0, Long.parseLong(fields[21])) * PAGE_KB);
        } catch (NumberFormatException broken) {
            return null;
        }
    }

    /** 명령줄에서 알아보기 쉬운 이름만 고른다. */
    static String readableName(String commandLine) {
        String[] words = commandLine.trim().split("[\\x00 ]+");
        String program = fileName(words[0]);
        if (program.startsWith("app_process")) {              // 자바 데몬: 옵션·폴더를 건너뛴 첫 단어가 클래스 이름
            for (int i = 1; i < words.length; i++) {
                if (words[i].startsWith("--nice-name=")) return words[i].substring(12);
                if (!words[i].startsWith("-") && !words[i].startsWith("/")) return words[i];
            }
        }
        boolean runsScript = "sh".equals(program) || "mksh".equals(program) || "busybox".equals(program);
        if (runsScript) {
            for (int i = 1; i < words.length; i++) if (words[i].matches("/[\\w./-]+")) return program + " " + shortPath(words[i]);
        }
        return program.isEmpty() ? commandLine.trim() : program;
    }

    private static String fileName(String path) { return path.substring(path.lastIndexOf('/') + 1); }

    /** 스크립트 이름은 service.sh 처럼 흔하므로 패키지 폴더 이름까지 남긴다. */
    private static String shortPath(String path) {
        int slash = path.lastIndexOf('/', path.lastIndexOf('/') - 1);
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /** 화면에 보일 이름. 아는 것만 바꾸고 나머지는 원래 이름을 둔다. */
    static String label(String name) {
        if ("io.github.skystory.quickhomelauncher".equals(name)) return "이 홈 런처";
        if ("com.android.launcher3".equals(name)) return "순정 홈";
        if (name.startsWith("danpungwifi.") || name.contains("Danpung-Only-WiFidriver")) return "단풍전용드라이버";
        if ("io.github.skystory.danpungwifi".equals(name)) return "드라이버 상태 화면";
        if ("DCore".equals(name) || name.startsWith("dp-") || name.startsWith("kr.danpung")) return "단풍";
        if (name.startsWith("com.nemesis") || "nemesis".equals(name)) return "NEMESIS";
        if (PhoneState.ANDROID.equals(name)) return "Android Auto";
        if ("com.mnsoft.navi".equals(name)) return "순정 내비";
        if ("tcc_dxb_service".equals(name)) return "DMB";
        if ("system_server".equals(name)) return "안드로이드 시스템";
        if ("surfaceflinger".equals(name)) return "화면 출력";
        if ("mediaserver".equals(name)) return "소리·영상";
        if ("logcat".equals(name) || "logd".equals(name)) return "로그 읽기(" + name + ")";
        return name;
    }

    /** before 가 null 이면 부팅한 뒤 지금까지의 평균이다. 많이 쓴 것부터 돌려준다. */
    static List<Usage> compare(Snapshot before, Snapshot after) {
        List<Usage> usages = new ArrayList<>();
        if (after.cpu == null || (before != null && before.cpu == null)) return usages;
        long totalTicks = after.cpu.total - (before == null ? 0 : before.cpu.total);
        if (totalTicks <= 0) return usages;
        for (Entry entry : after.entries.values()) {
            Entry old = before == null ? null : before.entries.get(entry.pid);
            boolean sameProcess = old != null && old.startTicks == entry.startTicks;
            long usedTicks = Math.max(0, entry.cpuTicks - (sameProcess ? old.cpuTicks : 0));
            usages.add(new Usage(entry, Math.min(100, 100.0 * usedTicks / totalTicks)));
        }
        Collections.sort(usages, new Comparator<Usage>() {
            @Override public int compare(Usage left, Usage right) { return Double.compare(right.percent, left.percent); }
        });
        return usages;
    }

    /**
     * 전체 사용률에서 목록의 합을 뺀 값. 두 시점 사이에 켜졌다 끝난 명령(root 상태 확인 등)과 인터럽트는
     * 어느 프로세스에도 잡히지 않으므로 여기에 나타난다. 계산할 수 없으면 -1
     */
    static double unlistedPercent(Snapshot before, Snapshot after, List<Usage> usages) {
        double unlisted = PerformanceStats.cpuPercent(before == null ? new PerformanceStats.Cpu(0, 0) : before.cpu, after.cpu);
        if (unlisted < 0) return -1;
        for (Usage usage : usages) unlisted -= usage.percent;
        return Math.max(0, unlisted);
    }

    /** "이름 12.3%(45MB), …" 형식. 0.1% 가 안 되는 것은 뺀다. */
    static String summary(List<Usage> usages, int limit) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(limit, usages.size()); i++) {
            Usage usage = usages.get(i);
            if (usage.percent < 0.1) break;
            if (text.length() > 0) text.append(", ");
            text.append(usage.entry.name).append(String.format(Locale.US, " %.1f%%", usage.percent));
            if (!usage.entry.kernelThread) text.append('(').append(usage.entry.memoryKb / 1024).append("MB)");
        }
        return text.length() == 0 ? "(읽지 못함)" : text.toString();
    }

    /** 부팅 뒤 켜진 순서. 한 줄이 너무 길면 기록이 잘리므로 여러 줄로 나눈다. */
    static List<String> startOrder(Snapshot snapshot, int lineLimit) {
        List<Entry> entries = new ArrayList<>();
        for (Entry entry : snapshot.entries.values()) if (!entry.kernelThread) entries.add(entry);
        Collections.sort(entries, new Comparator<Entry>() {
            @Override public int compare(Entry left, Entry right) {
                return left.startTicks < right.startTicks ? -1 : left.startTicks == right.startTicks ? left.pid - right.pid : 1;
            }
        });
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (Entry entry : entries) {
            String item = entry.startSeconds() + "초 " + entry.name;
            if (line.length() > 0 && line.length() + item.length() + 2 > lineLimit) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(", ");
            line.append(item);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }
}
