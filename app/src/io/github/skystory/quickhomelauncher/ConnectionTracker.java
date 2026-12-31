package io.github.skystory.quickhomelauncher;

/** 폰 연결을 본 순서와 시각만 다룬다. 시각은 모두 부팅 뒤 밀리초이고, 아직 없으면 NEVER */
final class ConnectionTracker {
    static final long NEVER = -1, LATE_AFTER_MS = 60000L;

    /** 이번 부팅에서 처음 연결된 때 */
    long firstBluetoothMs = NEVER, firstProjectionMs = NEVER;
    String firstProjection = "";
    /** 지금 이어지고 있는 블루투스 연결에서, 프로젝션을 기다리기 시작한 때 */
    private long waitingSinceMs = NEVER;
    private boolean projected;

    /** @param projection "Android Auto" 나 "Apple CarPlay". 연결되지 않았으면 빈 문자열 */
    void observe(long nowMs, boolean bluetooth, String projection) {
        boolean projecting = !projection.isEmpty();
        if (bluetooth && firstBluetoothMs == NEVER) firstBluetoothMs = nowMs;
        if (projecting && firstProjectionMs == NEVER) { firstProjectionMs = nowMs; firstProjection = projection; }
        if (!bluetooth && !projecting) { waitingSinceMs = NEVER; projected = false; return; }
        if (projecting) projected = true;
        if (bluetooth && waitingSinceMs == NEVER) waitingSinceMs = nowMs;
    }

    boolean bothConnected() { return firstBluetoothMs != NEVER && firstProjectionMs != NEVER; }

    /** 블루투스는 이어져 있는데 그동안 프로젝션이 한 번도 붙지 않았다. 붙었다가 끊은 것은 기다리는 것이 아니다. */
    boolean waiting() { return waitingSinceMs != NEVER && !projected; }
    boolean late(long nowMs) { return waiting() && nowMs - waitingSinceMs >= LATE_AFTER_MS; }
    long waitedMs(long nowMs) { return waiting() ? nowMs - waitingSinceMs : 0; }

    /** 시동이 꺼져 있던 동안은 기다린 것으로 세지 않는다. */
    void restartWaiting(long nowMs) { if (waiting()) waitingSinceMs = nowMs; }
}
