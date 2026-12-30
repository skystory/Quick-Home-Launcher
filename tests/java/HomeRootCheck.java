package io.github.skystory.quickhomelauncher;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 기본 홈 지정. 안드로이드 4.4 의 규칙(우선순위, 저장한 목록이 달라지면 다시 물음)을 흉내 낸다. */
final class HomeRootCheck {
    private static int checks;
    private static void check(boolean ok, String name) { checks++; if (!ok) throw new AssertionError(name); }
    private static final String STOCK = "com.hkmc.home/com.hkmc.home.Home", OTHER = "com.other/com.other.Home", CHOOSER = "android/com.android.internal.app.ResolverActivity";

    private static final class FakeAndroid implements HomeRoot.Device {
        final List<HomeRoot.Home> homes = new ArrayList<HomeRoot.Home>();
        List<String> savedChoices;
        String saved;
        int savedMatch, uses;
        boolean ignores;
        FakeAndroid(HomeRoot.Home... homes) { this.homes.addAll(Arrays.asList(homes)); }
        private List<String> top() {
            List<String> top = new ArrayList<String>();
            for (HomeRoot.Home home : homes) if (home.priority == homes.get(0).priority) top.add(home.component);
            return top;
        }
        public List<HomeRoot.Home> homes() { return homes; }
        public String current() {
            if (homes.isEmpty()) return "(없음)";
            if (top().size() == 1) return top().get(0);
            boolean valid = saved != null && savedMatch == 0x108000 && top().size() == savedChoices.size() && savedChoices.containsAll(top());
            return valid ? saved : CHOOSER;
        }
        public void use(List<String> choices, int match, String component) { uses++; if (!ignores) { savedChoices = choices; savedMatch = match; saved = component; } }
        public void clear(String packageName) { if (saved != null && saved.startsWith(packageName + "/")) saved = null; }
    }

    private static HomeRoot.Home home(String component, int priority) { return new HomeRoot.Home(component, priority, 0x108000); }

    public static void main(String[] args) throws Exception {
        FakeAndroid car = new FakeAndroid(home(STOCK, 0), home(HomeRoot.ACTIVITY, 0), home("com.low/com.low.Home", -10));
        check(HomeRoot.run("home-use", car).startsWith("done 기본 홈으로 정함(홈 2개") && car.current().equals(HomeRoot.ACTIVITY), "처음 설치: 묻지 않고 정함");
        check(HomeRoot.run("home-use", car).equals("done 이미 기본 홈") && car.uses == 1, "이미 기본이면 다시 쓰지 않음");
        car.homes.add(home(OTHER, 0));
        check(!car.current().equals(HomeRoot.ACTIVITY), "다른 홈을 설치하면 안드로이드가 다시 물음");
        check(HomeRoot.run("home-use", car).startsWith("done") && car.current().equals(HomeRoot.ACTIVITY), "다시 정함");
        check(HomeRoot.run("home-clear", car).startsWith("done 기본 홈에서 뺌") && car.current().equals(CHOOSER), "설정을 끄면 고를 수 있음");
        car.saved = STOCK;
        check(HomeRoot.run("home-clear", car).contains("그대로 둠") && STOCK.equals(car.saved), "다른 홈이 기본이면 건드리지 않음");
        check(HomeRoot.run("home-use", car).startsWith("done") && car.current().equals(HomeRoot.ACTIVITY), "순정이 기본이었어도 바꿈");

        car = new FakeAndroid(home(STOCK, 5), home(HomeRoot.ACTIVITY, 0));
        check(HomeRoot.run("home-use", car).startsWith("fail 이 런처를 고를 수 없음") && car.uses == 0, "순정의 우선순위가 높으면 알림");
        check(HomeRoot.run("home-use", new FakeAndroid(home(STOCK, 0))).startsWith("fail"), "런처가 설치되지 않음");
        check(HomeRoot.run("home-use", new FakeAndroid()).startsWith("fail"), "홈이 없음");
        car = new FakeAndroid(home(STOCK, 0), home(HomeRoot.ACTIVITY, 0)); car.ignores = true;
        check(HomeRoot.run("home-use", car).startsWith("fail 정했지만"), "저장되지 않으면 알림");
        check(HomeRoot.run("x", car).startsWith("fail"), "모르는 명령");
        System.out.println(checks + " default home checks passed");
    }
}
