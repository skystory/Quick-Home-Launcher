package io.github.skystory.quickhomelauncher;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 이 런처를 기본 홈으로 정하거나 뺀다. 홈 선택 창에서 "항상"을 누른 것과 같은 값을 안드로이드에 저장한다.
 * 앱 권한으로는 할 수 없어 package/bin/boot-boost.sh 가 root 로 실행한다(home-use, home-clear).
 */
public final class HomeRoot {
    static final String PACKAGE = "io.github.skystory.quickhomelauncher", ACTIVITY = PACKAGE + "/" + PACKAGE + ".QuickHomeLauncher";

    static final class Home {
        final String component;
        final int priority, match;
        Home(String component, int priority, int match) { this.component = component; this.priority = priority; this.match = match; }
    }

    /** 시험에서 바꿔 끼울 수 있게 안드로이드에 묻고 시키는 일을 모아 둔다. */
    interface Device {
        /** 홈으로 쓸 수 있는 화면 모두. 안드로이드가 고르는 순서대로 */
        List<Home> homes() throws Exception;
        /** 지금 홈 버튼이 여는 화면. 정해지지 않았으면 안드로이드의 선택 창 */
        String current() throws Exception;
        void use(List<String> choices, int match, String component) throws Exception;
        void clear(String packageName) throws Exception;
    }

    public static void main(String[] args) { BootBoostRoot.finish(args.length > 0 ? args[0] : "", new Car()); }

    static String run(String mode, Device device) throws Exception {
        if ("home-use".equals(mode)) return use(device);
        if ("home-clear".equals(mode)) return clear(device);
        return "fail 알 수 없는 명령: " + mode;
    }

    private static String use(Device device) throws Exception {
        List<Home> homes = device.homes();
        if (homes.isEmpty()) return "fail 홈 화면을 찾지 못함";
        // 안드로이드는 우선순위가 가장 높은 것 가운데서만 고르고, 그 목록이 저장할 때와 달라지면 다시 묻는다
        List<String> choices = new ArrayList<String>();
        int match = 0;
        for (Home home : homes) {
            match = Math.max(match, home.match);
            if (home.priority == homes.get(0).priority) choices.add(home.component);
        }
        if (!choices.contains(ACTIVITY)) return "fail 이 런처를 고를 수 없음. 먼저 뜨는 홈: " + homes.get(0).component;
        if (ACTIVITY.equals(device.current())) return "done 이미 기본 홈";
        device.use(choices, match, ACTIVITY);
        String current = device.current();
        return ACTIVITY.equals(current) ? "done 기본 홈으로 정함(홈 " + choices.size() + "개 가운데)" : "fail 정했지만 홈 버튼이 여는 화면은 " + current;
    }

    private static String clear(Device device) throws Exception {
        if (!ACTIVITY.equals(device.current())) return "done 이 런처가 기본 홈이 아니라 그대로 둠";
        device.clear(PACKAGE);
        return "done 기본 홈에서 뺌. 홈 버튼을 누르면 고를 수 있음";
    }

    /** 안드로이드 4.4 의 패키지 서비스 */
    private static final class Car implements Device {
        private static final int MATCH_DEFAULT_ONLY = 0x10000, OWNER_USER = 0;
        private final android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME);

        @Override public List<Home> homes() throws Exception {
            List<?> found = (List<?>)type().getMethod("queryIntentActivities", android.content.Intent.class, String.class, int.class, int.class)
                    .invoke(packages(), home, null, MATCH_DEFAULT_ONLY, OWNER_USER);
            List<Home> homes = new ArrayList<Home>();
            for (Object item : found) {
                android.content.pm.ResolveInfo info = (android.content.pm.ResolveInfo)item;
                homes.add(new Home(name(info), info.priority, info.match));
            }
            return homes;
        }

        @Override public String current() throws Exception {
            Object info = type().getMethod("resolveIntent", android.content.Intent.class, String.class, int.class, int.class)
                    .invoke(packages(), home, null, MATCH_DEFAULT_ONLY, OWNER_USER);
            return info == null ? "(없음)" : name((android.content.pm.ResolveInfo)info);
        }

        @Override public void use(List<String> choices, int match, String component) throws Exception {
            android.content.IntentFilter filter = new android.content.IntentFilter(android.content.Intent.ACTION_MAIN);
            filter.addCategory(android.content.Intent.CATEGORY_HOME);        // 이전 선택을 찾아 지울 때 첫 번째 것을 쓰므로 순서를 지킨다
            filter.addCategory(android.content.Intent.CATEGORY_DEFAULT);
            android.content.ComponentName[] set = new android.content.ComponentName[choices.size()];
            for (int i = 0; i < set.length; i++) set[i] = component(choices.get(i));
            for (Method method : type().getMethods()) {
                if (!method.getName().equals("replacePreferredActivity")) continue;
                if (method.getParameterTypes().length == 4) method.invoke(packages(), filter, match, set, component(component));
                else method.invoke(packages(), filter, match, set, component(component), OWNER_USER);
                return;
            }
            throw new NoSuchMethodException("replacePreferredActivity");
        }

        @Override public void clear(String packageName) throws Exception {
            type().getMethod("clearPackagePreferredActivities", String.class).invoke(packages(), packageName);
        }

        private static String name(android.content.pm.ResolveInfo info) { return info.activityInfo.packageName + "/" + info.activityInfo.name; }
        private static android.content.ComponentName component(String name) {
            return new android.content.ComponentName(BootBoostRoot.packageOf(name), BootBoostRoot.classOf(name));
        }
        private static Class<?> type() throws Exception { return Class.forName("android.content.pm.IPackageManager"); }
        private static Object packages() throws Exception { return BootBoostRoot.service("package", "android.content.pm.IPackageManager"); }
    }
}
