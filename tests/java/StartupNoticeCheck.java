package io.github.skystory.quickhomelauncher;

/** 시동 안전 안내: 응답 판정, 시동 감지, 재시도 검사 */
public final class StartupNoticeCheck {
    private static int cases;

    private static void expect(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        cases++;
    }

    static final class Fake implements StartupNotice.Sender {
        long time; int calls, readyAfter, cancelAfter = Integer.MAX_VALUE;
        String[] replies;
        Fake(String... replies) { this.replies = replies; }
        public long now() { return time; }
        public boolean active() { return calls < cancelAfter; }
        StartupNotice.Screen shown = StartupNotice.Screen.PENDING;   // 준비된 뒤의 상태
        int closesAfterCalls = 1; long closeDelay = 300, lastCallAt;
        public StartupNotice.Screen screen() {
            if (time < readyAfter) return StartupNotice.Screen.NOT_READY;
            boolean closed = shown == StartupNotice.Screen.PENDING && calls >= closesAfterCalls && time >= lastCallAt + closeDelay;
            return closed ? StartupNotice.Screen.CLOSED : shown;
        }
        public String send() { lastCallAt = time; return replies[Math.min(calls++, replies.length - 1)]; }
        public void pause(long ms) { time += ms; }
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("command")) { System.out.print(StartupNotice.command()); return; }
        expect(StartupNotice.outcome("Result: Parcel(00000000    '....')").equals("parcel-zero"), "parcel zero");
        expect(StartupNotice.outcome("Result: Parcel(fffffffb 00000026 00610043 006e006e '....&...C.a.n.n.')")
                .equals("boot-incomplete"), "pre-boot exception");
        expect(StartupNotice.outcome("Cannot broadcast before boot completed").equals("boot-incomplete"), "exception text");
        expect(StartupNotice.outcome("no service\n").equals("no-service"), "no factory service");
        expect(StartupNotice.outcome("Result: Parcel(00000001 '....')").equals("unverified"), "other reply");
        expect(StartupNotice.outcome(null).equals("unverified"), "no reply");

        expect(!StartupNotice.resumed(-1, 600000), "first tick is not a resume");
        expect(!StartupNotice.resumed(1000, 1000), "awake");
        expect(!StartupNotice.resumed(1000, 1000 + StartupNotice.RESUME_GAP_MS - 1), "short sleep");
        expect(StartupNotice.resumed(1000, 1000 + StartupNotice.RESUME_GAP_MS), "QuickBoot sleep");

        // 기다림은 Java 가 맡고, 셸은 한 번 요청하기만 한다
        String call = StartupNotice.command();
        expect(call.contains("service call com.hkmc.factory 82 & sender=$!"), "only private sender is guarded");
        expect(call.indexOf("service call") == call.lastIndexOf("service call"), "one call per shell");
        expect(call.contains("sleep 3; kill \"$sender\"") && !call.contains("killall"), "deadline never kills factory or launcher");
        expect(StartupNotice.POLL_MS <= 200, "checks at least five times a second");
        // 화면 상태: 순정이 쓰는 세 값으로 정한다
        StartupNotice.Screen pending = StartupNotice.Screen.PENDING, notReady = StartupNotice.Screen.NOT_READY;
        expect(StartupNotice.screen(true, true, "true", "true", "false") == pending, "notice is on screen");
        expect(StartupNotice.screen(true, true, "true", "true", "true") == StartupNotice.Screen.CLOSED, "already confirmed");
        expect(StartupNotice.screen(true, true, "false", "true", "false") == notReady && StartupNotice.screen(true, true, "true", "", "false") == notReady, "notice not drawn yet");
        expect(StartupNotice.screen(false, true, "true", "true", "false") == notReady && StartupNotice.screen(true, false, "true", "true", "false") == notReady, "service or boot not ready");
        expect(StartupNotice.screen(true, true, "", "", "") == StartupNotice.Screen.UNKNOWN, "car without the properties");

        String accepted = "Result: Parcel(00000000    '....')";
        Fake success = new Fake(accepted);
        expect(StartupNotice.dismiss(success).equals("closed") && success.calls == 1 && success.time == 300, "one request, closing confirmed");
        Fake wait = new Fake(accepted); wait.readyAfter = 1000;
        expect(StartupNotice.dismiss(wait).equals("closed") && wait.lastCallAt == 1000, "request as soon as the notice appears");
        Fake already = new Fake(accepted); already.shown = StartupNotice.Screen.CLOSED;
        expect(StartupNotice.dismiss(already).equals("already") && already.calls == 0, "nothing sent when already closed");
        Fake ignored = new Fake(accepted); ignored.closesAfterCalls = 3;
        expect(StartupNotice.dismiss(ignored).equals("closed") && ignored.calls == 3, "ask again while the notice stays");
        Fake retry = new Fake("Cannot broadcast before boot completed", "no service", "", accepted); retry.closesAfterCalls = 4;
        expect(StartupNotice.dismiss(retry).equals("closed") && retry.calls == 4, "retry failures");
        Fake stuck = new Fake(accepted); stuck.closesAfterCalls = 99;
        expect(StartupNotice.dismiss(stuck).equals("timeout") && stuck.calls == StartupNotice.MAX_ATTEMPTS, "requests are bounded");
        Fake absent = new Fake(""); absent.readyAfter = Integer.MAX_VALUE;
        expect(StartupNotice.dismiss(absent).equals("timeout") && absent.calls == 0, "missing service bounded");
        Fake unknown = new Fake("", accepted); unknown.shown = StartupNotice.Screen.UNKNOWN;
        expect(StartupNotice.dismiss(unknown).equals("parcel-zero") && unknown.calls == 2 && unknown.lastCallAt >= StartupNotice.UNKNOWN_WAIT_MS, "unknown car: wait, then accept the reply");
        Fake cancelled = new Fake(""); cancelled.cancelAfter = 1;
        expect(StartupNotice.dismiss(cancelled).equals("cancelled") && cancelled.calls == 1, "disable/destroy cancels sender");
        System.out.println(cases + " safety notice cases passed");
    }
}
