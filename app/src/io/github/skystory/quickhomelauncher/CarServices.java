package io.github.skystory.quickhomelauncher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.io.File;

// 모드 번호·진입점·날씨 규격의 일부는 MIT 라이선스 코드에서 왔다. assets/THIRD-PARTY-MIT.txt 참고
final class CarServices {
    static final String NEMESIS = "com.nemesis.manager";
    /** 단풍전용와이파이드라이버의 상태 화면 앱 */
    static final String DRIVER_STATUS = "io.github.skystory.danpungwifi";
    static final String STOCK = "com.android.launcher3";
    static final String STATUS = "com_phoneprojection_status_change";
    private static final String PHONE_PROJECTION = "com.daudio.app.phoneprojection", PHONE_PROJECTION_SERVICE = "phoneprojection";
    static final long SETTINGS_GUARD_SECONDS = 150, SETTINGS_WARM_UP_SECONDS = 10;
    final Context context;
    String activePackage = "";
    boolean known, carplay, androidAuto;
    CarServices(Context context) { this.context = context; }

    private Object modeManager() throws Exception {
        return Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(context);
    }

    void readProjection() {
        known = carplay = androidAuto = false;
        try {
            Object service = modeManager();
            int[] modes = (int[]) service.getClass().getMethod("getAvailableMediaModes").invoke(service);
            if (modes == null) return;
            for (int mode : modes) {
                if (mode == 0x73) carplay = true;
                if (mode == 0x74) androidAuto = true;
            }
            known = true;
        } catch (Exception | LinkageError ignored) { /* 다른 기기이거나 맞지 않는 펌웨어 */ }
    }

    void status(Intent update) {
        if (!STATUS.equals(update.getAction())) return;
        String value = update.getStringExtra("PhoneProjection_PackageName");
        activePackage = value == null ? "" : value;
    }
    PhoneState phone(PhoneLink links) {
        readProjection();
        if (known && (!carplay && PhoneState.CARPLAY.equals(activePackage)
                || !androidAuto && PhoneState.ANDROID.equals(activePackage))) activePackage = "";
        return PhoneState.current(known,carplay,androidAuto,activePackage,links.hasBluetoothPhone(),
                links.bluetoothName());
    }

    Drawable nemesisIcon() {
        PackageManager pm = context.getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(NEMESIS,0);
            if (info.icon == 0 || info.icon == android.R.drawable.sym_def_app_icon) return null;
            Drawable icon = pm.getDrawable(info.packageName,info.icon,info);
            if (icon == null) return null;
            Drawable generic = pm.getDefaultActivityIcon();
            if (generic != null && icon.getConstantState() != null
                    && icon.getConstantState() == generic.getConstantState()) return null;
            // Some KitKat variants return a fresh BitmapDrawable for the same fallback image.
            if (generic instanceof BitmapDrawable && icon instanceof BitmapDrawable
                    && ((BitmapDrawable)icon).getBitmap().sameAs(((BitmapDrawable)generic).getBitmap())) return null;
            return icon;
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return null;
        }
    }

    void startNemesis() {
        // Official NEMESIS Manager exports its MAIN activity without a LAUNCHER category.
        Intent open = new Intent(Intent.ACTION_MAIN)
                .setClassName(NEMESIS,"com.nemesis.manager.MainActivity");
        context.startActivity(open);
    }

    boolean hasDriverStatus() {
        try {
            context.getPackageManager().getPackageInfo(DRIVER_STATUS, 0);
            return true;
        } catch (PackageManager.NameNotFoundException notInstalled) {
            return false;
        }
    }

    void startDriverStatus() {
        context.startActivity(new Intent(Intent.ACTION_MAIN)
                .setClassName(DRIVER_STATUS, DRIVER_STATUS + ".MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    void startStock() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(STOCK);
        ResolveInfo activity = context.getPackageManager().resolveActivity(home, 0);
        if (activity == null || activity.activityInfo == null || !STOCK.equals(activity.activityInfo.packageName))
            throw new android.content.ActivityNotFoundException();
        home.setClassName(STOCK, activity.activityInfo.name);
        context.startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /**
     * 폰 연결 설정(DeviceConnectionSettings)을 열어도 되는가. 부팅 직후 phoneprojection 이 준비되기 전에 열면 그 화면이 꺼진다.
     * 서비스가 등록되고 프로세스가 뜬 지 10초가 지나야 준비된 것으로 본다. 확인할 수 없는 차에서 영영 못 열지 않도록 부팅 뒤 150초까지만 막는다.
     */
    static boolean connectionSettingsReady(File processRoot, long uptimeSeconds) {
        if (uptimeSeconds >= SETTINGS_GUARD_SECONDS) return true;
        long startedSeconds = ProcessUsage.startSeconds(processRoot, PHONE_PROJECTION);
        return serviceRegistered(PHONE_PROJECTION_SERVICE) && startedSeconds >= 0 && uptimeSeconds - startedSeconds >= SETTINGS_WARM_UP_SECONDS;
    }

    /** 누르면 폰 연결 설정이 열리는 상태인가(CarPlay·Android Auto 가 아님) */
    boolean opensConnectionSettings(boolean useAndroidAuto) {
        return !useAndroidAuto && !carplay && !PhoneState.CARPLAY.equals(activePackage);
    }

    /** 확인할 방법이 없으면 등록된 것으로 보고 프로세스가 뜬 때만 따진다. */
    private static boolean serviceRegistered(String name) {
        try { return Class.forName("android.os.ServiceManager").getMethod("checkService", String.class).invoke(null, name) != null; }
        catch (Exception | LinkageError unavailable) { return true; }
    }

    void startPhone(boolean useAndroidAuto) throws Exception {
        if (useAndroidAuto) {
            try {
                Object mm = modeManager();
                Object result = mm.getClass().getMethod("launchMode", int.class, boolean.class)
                        .invoke(mm, 0x74, true);
                if (!Boolean.FALSE.equals(result)) return; // The stock launchMode returns void.
            } catch (Exception | LinkageError unavailable) {
                // Try the alternate mode-manager entry point.
            }
            try {
                Object mm = modeManager();
                if (Boolean.TRUE.equals(mm.getClass().getMethod("changeMode", Integer.class)
                        .invoke(mm, Integer.valueOf(0x74)))) return;
            } catch (Exception | LinkageError unavailable) {
                // The stock shortcut service can also handle the request directly.
            }
            Intent shortcut = new Intent("com.hkmc.intent.action.GPM_SHORTCUT")
                    .setPackage(PhoneState.ANDROID).putExtra("com.hkmc.mode.EXTRA_SHORTCUT_REASON", 3);
            if (context.startService(shortcut) == null) throw new IllegalStateException();
            return;
        }
        String target = opensConnectionSettings(false) ? PHONE_PROJECTION + "/.settings.ui.DeviceConnectionSettings" : "com.daudio.app.dipo/.ui.DipoActivity";
        context.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(target)));
    }
}
