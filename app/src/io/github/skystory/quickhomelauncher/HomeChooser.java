package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.IBinder;
import android.widget.Toast;
import java.io.InputStream;

/**
 * 런처 메뉴의 "기본 홈 다시 선택": 홈 버튼의 "항상" 선택을 지우고 HOME 을 열어 선택 창을 다시 띄운다.
 *
 * 앱은 자기 기본값만 지울 수 있다(PackageManager.clearPackagePreferredActivities). 다른 홈(순정 런처)이
 * 기본값이면 아래 main() 을 NEMESIS root 채널(/system/xbin/nemesis root -c)로 실행해 패키지 서비스에 직접 요청한다.
 * 실패하면 "기본값 지우기"를 누를 수 있게 그 앱의 시스템 설정 화면을 연다.
 */
final class HomeChooser {
    private static final String NEMESIS = "/system/xbin/nemesis";

    static void ask(final Activity activity) {
        final String holder = defaultHome(activity);
        if (holder == null) { openPicker(activity); return; }
        if (holder.equals(activity.getPackageName())) {
            activity.getPackageManager().clearPackagePreferredActivities(holder);
            openPicker(activity);
            return;
        }
        new Thread("quick-home-reset") {
            @Override public void run() {
                final boolean cleared = clearAsRoot(activity.getApplicationInfo().sourceDir, holder)
                        && defaultHome(activity) == null;
                activity.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        EventLog.write("설정", "기본 홈 다시 선택: " + holder + (cleared ? " 지움" : " 지우지 못함"));
                        if (cleared) openPicker(activity);
                        else openSettings(activity, holder);
                    }
                });
            }
        }.start();
    }

    /** NEMESIS 설정 "기본 홈으로 사용"을 켜거나 껐다. */
    static void applySetting(final boolean use) {
        BootBoost.background("home", new Runnable() {
            @Override public void run() { BootBoost.log("기본 홈", BootBoost.root(use ? "home-use" : "home-clear")); }
        });
    }

    /** 다른 홈 앱을 설치하면 안드로이드가 선택을 지운다. 설정이 켜져 있고 정해진 홈이 없을 때만 다시 정한다. */
    static void keepDefault(final Context context) {
        BootBoost.background("home", new Runnable() {
            @Override public void run() {
                if (PackageSettings.on(PackageSettings.DEFAULT_HOME) && defaultHome(context) == null) BootBoost.log("기본 홈", BootBoost.root("home-use"));
            }
        });
    }

    /** The package the home button opens without asking, or null when Android would ask. */
    static String defaultHome(Context context) {
        ResolveInfo r = context.getPackageManager().resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY);
        if (r == null || r.activityInfo == null) return null;
        String pkg = r.activityInfo.packageName;
        return "android".equals(pkg) ? null : pkg;   // "android" is the system's chooser
    }

    private static Intent home() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private static void openPicker(Activity activity) {
        try {
            activity.startActivity(home().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            toast(activity, "사용할 홈을 고르고 ‘항상’을 누르세요.");
        } catch (ActivityNotFoundException e) {
            toast(activity, "홈 선택 창을 열 수 없습니다.");
        }
    }

    private static void openSettings(Activity activity, String pkg) {
        try {
            activity.startActivity(new Intent("android.settings.APPLICATION_DETAILS_SETTINGS",
                    Uri.fromParts("package", pkg, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            toast(activity, "‘기본값 지우기’를 누른 뒤 홈 버튼을 누르세요.");
        } catch (ActivityNotFoundException e) {
            toast(activity, "기본 홈 설정을 지울 수 없습니다.");
        }
    }

    private static boolean clearAsRoot(String apk, String pkg) {
        if (!pkg.matches("[A-Za-z0-9_.]+") || apk.indexOf('\'') >= 0) return false;
        String command = "CLASSPATH='" + apk + "' exec app_process /system/bin " + HomeChooser.class.getName() + " " + pkg;
        try {
            Process p = new ProcessBuilder(NEMESIS, "root", "-c", command).redirectErrorStream(true).start();
            InputStream in = p.getInputStream();
            byte[] buf = new byte[512];
            StringBuilder out = new StringBuilder();
            for (int n; (n = in.read(buf)) > 0; ) out.append(new String(buf, 0, n, "UTF-8"));
            return p.waitFor() == 0 && out.toString().contains("cleared " + pkg);
        } catch (Exception e) {
            return false;
        }
    }

    /** Runs as root under app_process: clear the given package's default activities, like `pm` would. */
    public static void main(String[] args) throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "package");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
        pm.getClass().getMethod("clearPackagePreferredActivities", String.class).invoke(pm, args[0]);
        System.out.println("cleared " + args[0]);
    }

    private static void toast(Activity activity, String message) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
    }
}
