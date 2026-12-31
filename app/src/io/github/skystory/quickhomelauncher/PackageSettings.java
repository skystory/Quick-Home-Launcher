package io.github.skystory.quickhomelauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * NEMESIS Manager 의 패키지 설정(NEMESIS.data 의 [setting.N], 1.18 이상). 값은 NEMESIS 가 파일에 두고 업데이트해도 남긴다.
 * 앱은 파일을 읽기만 하고, 바꿀 때는 nemesis setting set 을 부른다. 옛 NEMESIS 에는 파일이 없어 빈 문자열이 나온다.
 */
final class PackageSettings {
    static final String FILE = "/data/nemesis/settings/Quick-Home-Launcher";
    static final String DEFAULT_HOME = "default-home", SYSTEM_INFO = "system-info", BOOT_BLUETOOTH = "boot-bluetooth", BOOT_SLOW = "boot-slow",
            BOOT_SLOW_LIST = "boot-slow-list", BOOT_QUIET = "boot-quiet", BOOT_RESULT = "boot-result",
            BOOT_TIMES = "boot-times", LATE_ALERT = "late-alert", USB_LOG = "usb-log";
    private static final long TIMEOUT_MS = 20000L;
    private static final int INFO_LIMIT = 180;                         // 한글로 540바이트. 명령 하나에 들어가는 길이

    static boolean available() { return new File(FILE).exists(); }
    static String value(String key) { return value(PerformanceStats.read(FILE, false), key); }
    static boolean on(String key) { return value(key).equals("1"); }
    /** 기본으로 켜진 설정을 껐는가. 설정이 없는 옛 NEMESIS 에서는 켜진 것으로 본다. */
    static boolean off(String key) { return value(key).equals("0"); }

    /** 한 줄에 키=값. 없으면 빈 문자열 */
    static String value(String text, String key) {
        if (text != null) for (String line : text.split("\n")) if (line.startsWith(key + "=")) return line.substring(key.length() + 1).trim();
        return "";
    }

    /** 여러 개를 고르는 설정의 값(쉼표로 이어짐) */
    static List<String> words(String value) { return value.isEmpty() ? new ArrayList<String>() : new ArrayList<String>(Arrays.asList(value.split(","))); }

    /** 화면 스레드에서 부르지 않는다. */
    static boolean save(String key, String value) { return set("", key, value); }

    /** 설정 화면에 보일 안내 글. 화면 스레드에서 부르지 않는다. */
    static void info(String key, String text) {
        if (available() && !value(key).equals(infoText(text))) set("--quiet ", key, infoText(text));
    }

    static String infoText(String text) {
        String line = text.replaceAll("['\\\\\\p{Cntrl}]+", " ").replaceAll(" +", " ").trim();
        return line.length() > INFO_LIMIT ? line.substring(0, INFO_LIMIT - 1) + "…" : line;
    }

    private static boolean set(String option, String key, String value) {
        return RootCommand.run("/system/xbin/nemesis setting set " + option + "Quick-Home-Launcher " + key + " '" + value + "'", TIMEOUT_MS).contains("ok");
    }

    /** NEMESIS Manager 에서 설정을 바꾸면 불린다. 바뀐 키와 값이 문자열로 들어 있다. */
    public static final class Changed extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            StringBuilder changes = new StringBuilder();
            boolean boot = false;
            if (intent.getExtras() != null) for (String key : intent.getExtras().keySet()) {
                if (key.startsWith("nemesis.")) continue;
                changes.append(changes.length() == 0 ? "" : ", ").append(key).append('=').append(intent.getExtras().get(key));
                boot |= key.startsWith("boot-");
            }
            EventLog.write("설정", "NEMESIS 설정 바뀜: " + changes);
            if (intent.hasExtra(DEFAULT_HOME)) HomeChooser.applySetting(on(DEFAULT_HOME));
            if (boot) BootBoost.apply(context.getApplicationContext());
        }
    }
}
