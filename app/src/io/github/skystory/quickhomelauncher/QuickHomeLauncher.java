package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;

import android.graphics.PixelFormat;

import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;

import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

public final class QuickHomeLauncher extends Activity {
    private final Handler handler = new Handler();
    private CarServices car;
    private WeatherFeed feed;
    private NowPlayingFeed nowPlaying;
    private boolean visible;
    private HomeFace face;
    private PhoneLink links;
    private ProfileName profile;
    private ApStatus ap;
    private SystemMonitor monitor;
    private long weatherReceived;
    private WeatherFeed.Report currentWeather = new WeatherFeed.Report();
    private final Runnable tick = new Runnable() {
        public void run() { showClock(); face.refreshWallpaper(false); handler.postDelayed(this, 60000L - System.currentTimeMillis() % 60000L); }
    };
    private final Runnable request = new Runnable() {
        public void run() {
            if (SystemClock.elapsedRealtime() - weatherReceived >= 30 * 60 * 1000L) showWeather(new WeatherFeed.Report());
            feed.request();
            handler.postDelayed(this, 10 * 60 * 1000L);
        }
    };
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { car.status(i); showProjection(); }
    };

    /** 시계 맞춤(부팅 뒤 GPS·통신), 시간대 변경, 절전에서 깨어난 뒤의 분 바뀜을 바로 반영한다. */
    private final BroadcastReceiver clockChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            handler.removeCallbacks(tick);
            tick.run();
        }
    };

    private final BroadcastReceiver managerChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent.getData() != null && CarServices.NEMESIS.equals(intent.getData().getSchemeSpecificPart()))
                face.nemesisIcon(car.nemesisIcon());
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        car = new CarServices(this);
        StartupNotice.sync(this);
        getWindow().setFormat(PixelFormat.RGBA_8888);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        final Runnable nemesis = new Runnable() { public void run() {
            try { car.startNemesis(); }
            catch (ActivityNotFoundException e) { EventLog.error("NEMESIS Manager 열기", e); toast("네메시스 매니저를 찾을 수 없습니다."); }
            catch (SecurityException e) { EventLog.error("NEMESIS Manager 열기", e); toast("네메시스 매니저를 열 수 없습니다."); }
        }};
        face = new HomeFace(this, new Runnable() { public void run() { showClock(); } },
                new Runnable() { public void run() { enterProjection(); } },
                new Runnable() { public void run() { showApProblems(nemesis); } },
                new Runnable() { public void run() { ap.refresh(); } },
                nemesis,
                new Runnable() { public void run() {
                    try { car.startStock(); } catch (RuntimeException e) { EventLog.error("순정 홈 열기", e); toast("5W 기본 홈을 열 수 없습니다."); }
                }});
        ap = new ApStatus(this, new Runnable() { public void run() { updateApIcon(); } });
        face.apStatus(ap.state());
        monitor = new SystemMonitor(this, face);
        face.systemMonitor(new Runnable() { public void run() { monitor.show(); } });
        profile = new ProfileName(this,new Runnable() { public void run() { showClock(); } });
        links = new PhoneLink(this,new Runnable() { public void run() { showProjection(); } });
        nowPlaying = new NowPlayingFeed(this, new NowPlayingFeed.Listener() {
            public void onNowPlaying(String line) { face.nowPlaying(line); }
        });
        showWeather(new WeatherFeed.Report());
        feed = new WeatherFeed(this, new WeatherFeed.Listener() {
            public void onReport(WeatherFeed.Report report) {
                weatherReceived = SystemClock.elapsedRealtime();
                showWeather(report);
            }
        });
        openRequested(getIntent());
    }

    /** NEMESIS 설정의 단추(package/bin/open-app-list.sh)로 열렸으면 앱 목록을 띄운다. 화면을 다시 만들 때 또 띄우지 않게 표시를 지운다. */
    private void openRequested(Intent intent) {
        if (intent == null || !intent.getBooleanExtra("slow_apps", false)) return;
        intent.removeExtra("slow_apps");
        face.showSlowApps();
    }

    /** 홈 화면은 뒤로 가기로 닫지 않는다. 메뉴와 창은 저마다 뒤로 가기를 먼저 받아 닫힌다. */
    @Override public void onBackPressed() { }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        openRequested(intent);
    }

    private void showClock() {
        Calendar now = Calendar.getInstance(); Date d = now.getTime();
        int hour = now.get(Calendar.HOUR_OF_DAY);
        boolean use24Hour = ClockFormat.is24Hour(this);
        face.clock(Greeting.text(now, currentWeather.condition, currentWeather.tempC),profile.current(),
                ClockFormat.time(hour,now.get(Calendar.MINUTE),use24Hour),ClockFormat.period(hour,use24Hour),
                new SimpleDateFormat("M월 d일 EEEE",Locale.KOREA).format(d));
    }

    private void showWeather(WeatherFeed.Report report) {
        currentWeather = report;
        face.weather(report,Briefing.message(report.condition,report.tempC));
        showClock();    // 인사말도 날씨를 따른다
    }

    private void showProjection() {
        PhoneState phone = car.phone(links);
        renderPhone(phone.caption,phone.mode);
        nowPlaying.setPhone(phone.mode, phone.caption);
        updateApIcon();
    }
    private void updateApIcon() {
        car.readProjection();
        face.apStatus(car.known && (car.carplay || car.androidAuto) ? ApStatus.State.READY : ap.state());
        showLateNotice();
    }
    /** 블루투스는 연결됐는데 Android Auto 나 CarPlay 가 1분 넘게 붙지 않으면 알린다. */
    private void showLateNotice() {
        if ("ignition-off".equals(ap.report().reason)) PhoneWatch.ignitionOff();
        String projection = PhoneWatch.late();
        face.lateNotice(projection.isEmpty() || PackageSettings.off(PackageSettings.LATE_ALERT) ? null : PhoneWatch.message(projection, ap.report()));
    }
    void renderPhone(String deviceName, String platform) {
        face.phone(deviceName,platform);
    }
    private void enterProjection() {
        PhoneState phone = car.phone(links);
        if (phone.choose) {
            TextView title = new TextView(this);
            title.setText("폰 프로젝션"); title.setTypeface(face.korean); title.setTextSize(24);
            title.setPadding(20,16,20,12);
            new AlertDialog.Builder(this).setCustomTitle(title).setItems(new String[]{"Apple CarPlay","Android Auto"},
                    new DialogInterface.OnClickListener() { public void onClick(DialogInterface d,int item) { enter(item == 1 ? PhoneState.ANDROID_MODE : PhoneState.CARPLAY_MODE); } }).show();
        } else enter(phone.mode);
    }
    /** The AP icon's tap: the Wi-Fi status, cut down to what is not right. */
    private void showApProblems(final Runnable nemesis) {
        car.readProjection();
        boolean connected = car.known && (car.carplay || car.androidAuto);
        List<String> lines = ApStatus.problems(ap.report(), connected ? 1 : 0);
        TextView title = new TextView(this);
        title.setText(ApStatus.stockSource(this) ? "내장 Wi-Fi 상태" : "단풍 동글 Wi-Fi 상태"); title.setTypeface(face.korean); title.setTextSize(24);
        title.setPadding(20,16,20,12);
        TextView body = new TextView(this);
        body.setText(lines.isEmpty() ? ApStatus.ok(ap.report()) : TextUtils.join("\n", lines));
        body.setTypeface(face.korean); body.setTextSize(20); body.setLineSpacing(0, 1.25f);
        body.setPadding(24,8,24,8);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setCustomTitle(title).setView(body)
                .setPositiveButton("닫기", null);
        if (!lines.isEmpty()) dialog.setNeutralButton("네메시스", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) { nemesis.run(); }
        });
        if (!ApStatus.stockSource(this) && car.hasDriverStatus()) dialog.setNegativeButton("드라이버 상태", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                try { car.startDriverStatus(); }
                catch (RuntimeException unavailable) { EventLog.error("드라이버 상태 화면 열기", unavailable); toast("드라이버 상태 화면을 열 수 없습니다."); }
            }
        });
        dialog.show();
    }
    private void enter(String mode) {
        long uptimeSeconds = SystemClock.elapsedRealtime() / 1000L;
        if (car.opensConnectionSettings(PhoneState.ANDROID_MODE.equals(mode)) && !CarServices.connectionSettingsReady(new java.io.File("/proc"), uptimeSeconds)) {
            EventLog.write("폰", PhoneState.screenName(mode) + " 열지 않음: 차가 아직 준비 중");
            toast("폰 연결 설정을 준비 중입니다. 잠시 뒤 다시 눌러주세요.");
            return;
        }
        EventLog.write("폰", PhoneState.screenName(mode) + " 열기");
        try { car.startPhone(PhoneState.ANDROID_MODE.equals(mode)); } catch (Exception e) { EventLog.error("폰 프로젝션 열기", e); toast("폰 프로젝션 화면을 열 수 없습니다."); }
    }
    private void toast(String message) {
        Toast t = Toast.makeText(this,message,Toast.LENGTH_SHORT);
        TextView text = (TextView)t.getView().findViewById(android.R.id.message);
        if (text != null) text.setTypeface(face.korean);
        t.show();
    }
    @Override protected void onStart() {
        super.onStart();
        EventLog.write("화면", "홈 화면 열림");
        face.refreshWallpaper(true);
        IntentFilter f = new IntentFilter("com.hkmc.intent.action.MEDIA_MODE_AVAILABLE");
        f.addAction(CarServices.STATUS);
        registerReceiver(changes, f);
        IntentFilter clockFilter = new IntentFilter(Intent.ACTION_TIME_TICK);
        clockFilter.addAction(Intent.ACTION_TIME_CHANGED);
        clockFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(clockChanges, clockFilter);
        IntentFilter packages = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_REPLACED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        registerReceiver(managerChanges,packages);
        visible = true; face.nemesisIcon(car.nemesisIcon()); links.start();
        monitor.start(); ap.start(); profile.start(); tick.run(); showProjection();
        nowPlaying.start();
        PhoneWatch.listen(new Runnable() { public void run() { showLateNotice(); } });
        if (SystemClock.elapsedRealtime() - weatherReceived >= 30 * 60 * 1000L) showWeather(new WeatherFeed.Report());
        feed.start(); handler.postDelayed(request, 10 * 60 * 1000L);
    }
    @Override protected void onStop() {
        EventLog.write("화면", "홈 화면 닫힘");
        if (visible) {
            unregisterReceiver(changes);
            unregisterReceiver(clockChanges);
            unregisterReceiver(managerChanges);
        }
        PhoneWatch.listen(null);
        monitor.stop(); nowPlaying.stop();
        visible = false; ap.stop(); profile.stop(); links.stop(); car.activePackage = "";
        feed.stop(); handler.removeCallbacksAndMessages(null);
        super.onStop();
    }
}
