package io.github.skystory.quickhomelauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.HashSet;
import java.util.Set;

/**
 * USB 를 꽂고 빼는 것을 본다.
 *   - USB 메모리를 새로 꽂으면 로그를 저장한다. 전에 로그를 저장한 적이 있는 USB(Quick-Home-Launcher-logs 폴더가 있는 것)에만 쓴다.
 *   - 무선랜 동글이 빠지면 빠진 순간의 상태를 로그에 적는다.
 * 방송이 왔을 때만 움직인다. 부팅할 때부터 꽂혀 있던 USB 에는 저장하지 않는다.
 */
final class UsbWatch {
    private static final long BOOT_BUSY_MS = 90000L, MOUNT_POLL_MS = 2000L, MOUNT_WAIT_MS = 40000L;
    private static UsbWatch instance;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Set<String> known = new HashSet<String>();
    private boolean ready;
    private long waitUntil;

    /** 앱 프로세스가 시작될 때 화면 스레드에서 부른다. */
    static void start(Context context) {
        if (instance != null) return;
        instance = new UsbWatch(context.getApplicationContext());
        instance.begin();
    }

    private UsbWatch(Context context) { this.context = context; }

    private void begin() {
        BroadcastReceiver changes = new BroadcastReceiver() {
            @Override public void onReceive(Context receiverContext, Intent intent) { changed(intent.getAction()); }
        };
        IntentFilter devices = new IntentFilter(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        devices.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        context.registerReceiver(changes, devices);
        IntentFilter volumes = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        volumes.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        volumes.addAction(Intent.ACTION_MEDIA_REMOVED);
        volumes.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        volumes.addDataScheme("file");
        context.registerReceiver(changes, volumes);
        handler.postDelayed(new Runnable() {
            @Override public void run() { known = mounted(); ready = true; }
        }, Math.max(0L, BOOT_BUSY_MS - SystemClock.elapsedRealtime()));
    }

    private void changed(String action) {
        if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) ApStatus.logUnplugged();
        if (!ready) return;
        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) waitUntil = SystemClock.elapsedRealtime() + MOUNT_WAIT_MS;
        look.run();
    }

    /** 꽂은 뒤 쓸 수 있게 되기까지 몇 초 걸린다. 그동안만 되풀이해서 본다. */
    private final Runnable look = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            Set<String> now = mounted();
            boolean added = added(known, now);
            known = now;
            if (added) {
                waitUntil = 0;
                if (!PackageSettings.off(PackageSettings.USB_LOG)) LogExport.saveAutomatically(context);
            } else if (SystemClock.elapsedRealtime() < waitUntil) handler.postDelayed(this, MOUNT_POLL_MS);
            else if (waitUntil > 0) { waitUntil = 0; ApStatus.checkDongle(context); }    // USB 메모리가 아니다. 동글을 다시 꽂았을 수 있다
        }
    };

    static boolean added(Set<String> before, Set<String> now) { return !before.containsAll(now); }

    private static Set<String> mounted() { return mounted(PerformanceStats.read("/proc/mounts", false)); }

    /** 지금 꽂혀 쓸 수 있는 USB 메모리의 위치(/storage/usb0~3) */
    static Set<String> mounted(String table) {
        Set<String> points = new HashSet<String>();
        for (String line : table.split("\n")) {
            String[] parts = line.split(" ");
            if (parts.length > 2 && parts[1].matches("/storage/usb[0-3]")) points.add(parts[1]);
        }
        return points;
    }
}
