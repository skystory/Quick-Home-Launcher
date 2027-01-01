package io.github.skystory.quickhomelauncher;

import java.util.Arrays;
import java.util.List;

/**
 * 동글 상태를 root 로 언제 확인할지 정한다. 시계도 차도 직접 읽지 않으므로 시험에서 시간을 흉내 낼 수 있다.
 *   - 5초마다 root 없이 읽은 단서(DongleHint)를 보고, 단서가 바뀌었으면 바로 확인한다.
 *   - 바뀐 것이 없으면 15초, 30초, 55초로 간격을 늘린다. 단서로 알 수 없는 변화도 60초 안에 화면에 나오게 하려는 것이다.
 *   - 좋아져도 단서가 바뀌지 않는 상태(HINTLESS_REASONS)는 15초보다 늦추지 않는다.
 *   - "준비 중"일 때와 부팅 직후에는 5초마다 확인한다.
 *   - 단서를 읽을 수 없는 차에서는 1.10.0 까지의 방식(5초마다, 같은 상태가 1분 이어지면 15초마다)을 쓴다.
 * 홈 화면을 열 때마다 새로 만들므로 열자마자 한 번 확인한다.
 */
final class ProbeSchedule {
    static final long TICK_MS = 5000L;
    static final long BOOT_BUSY_MS = ApStatus.BOOT_START_SECONDS * 1000L;
    static final long[] QUIET_INTERVALS_MS = {15000L, 30000L, 55000L};
    /** root 로 읽지 못함, 데몬이 멈춤, 드라이버의 기록이 멈춤. 다시 살아나도 root 로 보기 전에는 알 수 없다. */
    private static final List<String> HINTLESS_REASONS = Arrays.asList("", "daemon-stopped", "status-old");
    /** 단서를 읽을 수 없을 때 */
    static final long NO_HINT_STEADY_AFTER_MS = 60000L, NO_HINT_STEADY_INTERVAL_MS = 15000L;
    /** 단서만 바뀌고 판정은 그대로인 일이 이만큼 이어지면, 자주 흔들리는 값으로 보고 15초에 한 번만 확인한다. */
    static final int FRUITLESS_LIMIT = 3;
    private static final long TIMER_ERROR_MS = 1000L;

    private DongleHint lastHint;
    private String lastVerdict;
    private boolean waiting, confirmSoon;
    private long lastRootMs = -1, verdictSinceMs;
    private int quietLevel, fruitlessChanges;

    /** 지금 root 로 확인해야 하는가. hint 가 null 이면 단서를 읽을 수 없는 차 */
    boolean rootDue(DongleHint hint, long uptimeMs) {
        if (lastRootMs < 0 || waiting || uptimeMs < BOOT_BUSY_MS) return true;
        long elapsedMs = uptimeMs - lastRootMs + TIMER_ERROR_MS;
        if (hint == null)
            return elapsedMs >= (uptimeMs - verdictSinceMs >= NO_HINT_STEADY_AFTER_MS ? NO_HINT_STEADY_INTERVAL_MS : TICK_MS);
        if (!hint.sameDevices(lastHint)) return true;
        if (!hint.sameDetails(lastHint) && (fruitlessChanges < FRUITLESS_LIMIT || elapsedMs >= QUIET_INTERVALS_MS[0])) return true;
        return elapsedMs >= (confirmSoon ? TICK_MS : QUIET_INTERVALS_MS[quietLevel]);
    }

    /**
     * root 확인이 끝났다.
     * @param hint 확인하기 직전에 읽은 단서. 확인하는 사이에 바뀐 것은 다음 차례에 드러난다
     * @param verdict 화면에 보인 판정
     */
    void rootFinished(DongleHint hint, ApStatus.Report verdict, long startedMs) {
        String verdictText = verdict.state + "/" + verdict.reason;
        boolean first = lastRootMs < 0, verdictChanged = !verdictText.equals(lastVerdict);
        boolean devicesChanged = !first && hint != null && !hint.sameDevices(lastHint);
        boolean detailsChanged = !first && hint != null && !hint.sameDetails(lastHint);

        if (verdictChanged) { verdictSinceMs = startedMs; fruitlessChanges = 0; }
        else if (detailsChanged && !devicesChanged) fruitlessChanges++;

        if (first) {
            quietLevel = 0;
            confirmSoon = verdict.reason.isEmpty();            // 읽지 못했으면 곧 다시 읽는다
        } else if (verdictChanged || devicesChanged || detailsChanged) {
            quietLevel = 0;
            confirmSoon = fruitlessChanges < FRUITLESS_LIMIT;   // 드라이버의 기록은 5초마다 갱신되므로 바뀐 직후에는 한 번 더 본다
        } else if (confirmSoon) {
            confirmSoon = false;
        } else if (quietLevel < QUIET_INTERVALS_MS.length - 1) {
            quietLevel++;
        } else {
            fruitlessChanges = 0;                              // 오래 조용했다
        }
        if (HINTLESS_REASONS.contains(verdict.reason)) quietLevel = 0;
        waiting = verdict.state == ApStatus.State.WAITING;
        lastHint = hint;
        lastVerdict = verdictText;
        lastRootMs = startedMs;
    }
}
