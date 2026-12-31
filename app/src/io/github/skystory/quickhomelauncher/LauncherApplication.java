package io.github.skystory.quickhomelauncher;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/** 앱 프로세스가 시작될 때 기록을 준비한다. */
public final class LauncherApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        EventLog.start(this);
        EventLog.write("앱", "시작: " + version(this) + ", 펌웨어 " + firmware());
        // 배경 목록(약 120KB)을 읽으므로 화면 스레드를 막지 않게 기록 스레드에서 한다
        EventLog.afterWrites(new Runnable() {
            @Override public void run() {
                try { EventLog.write("설정", settings(LauncherApplication.this)); }
                catch (RuntimeException unreadable) { EventLog.error("설정을 읽지 못함", unreadable); }
            }
        });
        BootReport.start(this);
        BootBoost.start(this);
        HomeChooser.keepDefault(this);
        PhoneWatch.start(this);
        UsbWatch.start(this);
    }

    /** DN823HEV.KOR… 형식의 차량 SW 버전. Build.PRODUCT 는 다른 값이라 쓰지 않는다. */
    static String firmware() {
        String product = systemProperty("ro.build.product");
        return product.isEmpty() ? android.os.Build.PRODUCT : product;
    }

    /** 읽을 수 없으면 빈 문자열 */
    static String systemProperty(String name) {
        try {
            Object value = Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, name);
            return value == null ? "" : value.toString();
        } catch (Exception | LinkageError unavailable) {
            return "";
        }
    }

    /** 문제를 찾을 때 필요한 현재 설정과 함께 쓰는 패키지의 버전 */
    static String settings(Context context) {
        Wallpaper wallpaper = Wallpaper.selected(context);
        return "배경 " + wallpaper.id + (wallpaper.available(context) ? "" : "(이미지 없음)")
                + (wallpaper.automatic() ? "(" + SceneOptions.load(context).describe() + ")" : "")
                + ", 시계 " + (ClockFormat.is24Hour(context) ? "24" : "12") + "시간제"
                + ", Wi-Fi 표시 " + (ApStatus.stockSource(context) ? "내장" : "단풍 동글")
                + ", 안전 안내 " + (StartupNotice.enabled(context) ? "자동" : "직접")
                + ", 부팅 빠르게(" + BootBoost.summary() + ")"
                + ", 기본 홈 " + HomeChooser.defaultHome(context)
                + ", 드라이버 " + packageVersion("Danpung-Only-WiFidriver") + ", 단풍 " + packageVersion("danpung");
    }

    private static String packageVersion(String packageId) {
        String metadata = PerformanceStats.read("/data/nemesis/apps/" + packageId + "/NEMESIS.data", false);
        return metadataValue(metadata, "package-version");
    }

    static String metadataValue(String metadata, String key) {
        for (String line : metadata.split("\n"))
            if (line.startsWith(key + "=")) return line.substring(key.length() + 1).replace("\"", "").trim();
        return "?";
    }

    static String version(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName + " (" + info.versionCode + ")";
        } catch (PackageManager.NameNotFoundException impossible) {
            return "?";
        }
    }
}
