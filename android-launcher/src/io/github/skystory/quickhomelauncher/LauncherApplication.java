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
        EventLog.write("앱", "시작: " + version(this) + ", 펌웨어 " + android.os.Build.PRODUCT);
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
