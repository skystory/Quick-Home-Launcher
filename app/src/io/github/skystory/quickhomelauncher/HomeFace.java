package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.text.Layout;
import android.text.StaticLayout;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

/** Live, accessible native controls on the shared landscape exported by render_chrome.py. */
final class HomeFace {
    private static final float DIVIDER_Y = 230, DIVIDER_GAP = 30;    // home_chrome.png 의 구분선
    private static final float LATE_NOTICE_X = 74, LATE_NOTICE_Y = 392, LATE_NOTICE_WIDTH = 520;
    private static final float WEATHER_SHADE_X = 975, WEATHER_SHADE_Y = 222, WEATHER_SHADE_RADIUS = 180, WEATHER_SHADE_STRETCH = 1.6f;
    private final Activity activity;
    private final FrameLayout canvas;
    private final float scale;
    private final FaceLayout design;
    final Typeface korean;
    private final Typeface semibold, digits;
    private final TextView greeting, profile, clock, period, date;
    private final TextView projectionTitle, device, protocol, temperature, weather, narration;
    private final TextView media;
    private String projectionDescription = "폰 프로젝션";
    private final View dot, projectionButton, clockTarget;
    private final ImageView weatherIcon, apGlyph, managerGlyph, wallpaperImage;
    private final ChromeImage chrome;
    private final View weatherShade;
    private final WallpaperMenu menu;
    private Wallpaper selectedWallpaper;
    private boolean wallpaperReady;
    private final AutoScene autoScene;
    private String reportedWallpaper = "";
    private final FaceLayout.Box deviceBox, modeBox, nameBox;
    private FaceLayout.Box weatherBox, tempBox, conditionBox, narrativeBox;    // 차가 있고 없음에 따라 바뀐다
    private boolean carShown;
    private WeatherFeed.Report weatherReport;
    private String weatherMessage = "";
    private Boolean profileVisible;
    private final TextView performance, lateNotice;

    HomeFace(Activity activity, final Runnable refreshClock, Runnable projection, final Runnable apDetails, final Runnable refreshAp, Runnable nemesis, Runnable home) {
        this.activity = activity;
        design = new FaceLayout(activity);
        korean = font("Pretendard-Regular.otf");
        semibold = font("Pretendard-SemiBold.otf");
        digits = font("Barlow-Light.ttf");
        Point size = new Point();
        activity.getWindowManager().getDefaultDisplay().getRealSize(size);
        scale = Math.min(size.x / 1280f, size.y / 456f);
        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(Color.rgb(10,16,32));
        selectedWallpaper = Wallpaper.selected(activity);
        wallpaperImage = new ImageView(activity);
        wallpaperImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        wallpaperImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        autoScene = new AutoScene(activity, new AutoScene.Screen() {
            public void show(Bitmap background, boolean withCar) {
                if (background == null) wallpaperImage.setImageResource(id("wallpaper_horizon"));
                else wallpaperImage.setImageBitmap(background);
                arrangeWeather(withCar);
            }
        });
        carShown = selectedWallpaper.automatic() && !selectedWallpaper.autoCar.isEmpty() && !SceneOptions.load(activity).hideCar;
        showWallpaper(true, false);
        final int fill = FrameLayout.LayoutParams.MATCH_PARENT;
        root.addView(wallpaperImage, new FrameLayout.LayoutParams(fill, fill));
        ImageView shade = image("wallpaper_shade");
        shade.setScaleType(ImageView.ScaleType.FIT_XY);
        root.addView(shade, new FrameLayout.LayoutParams(fill, fill));

        // The wallpaper follows the measured content window. Keep interaction geometry at its design aspect.
        canvas = new FrameLayout(activity);
        canvas.setClipChildren(false);
        root.addView(canvas,new FrameLayout.LayoutParams(px(1280),px(456),Gravity.CENTER));
        activity.setContentView(root);
        performance = new TextView(activity);
        // 날씨 아래의 빈 자리(설계 좌표 y 400~456)에 두 줄로 들어간다
        performance.setTypeface(korean); performance.setTextColor(0xffe6ebf2);
        performance.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(12, px(14)));
        performance.setIncludeFontPadding(false); performance.setGravity(Gravity.RIGHT);
        performance.setPadding(px(10), px(4), px(10), px(4));
        performance.setMaxLines(2); performance.setMaxWidth(px(560));
        GradientDrawable infoBackground = new GradientDrawable();
        infoBackground.setColor(0x8c0a1020); infoBackground.setCornerRadius(px(6));
        performance.setBackground(infoBackground);
        performance.setVisibility(View.GONE);
        FrameLayout.LayoutParams infoPlace = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.BOTTOM);
        infoPlace.rightMargin = px(24); infoPlace.bottomMargin = px(8);
        weatherShade = new View(activity);
        weatherShade.setBackground(weatherShadow());
        place(weatherShade,WEATHER_SHADE_X-WEATHER_SHADE_RADIUS,WEATHER_SHADE_Y-WEATHER_SHADE_RADIUS,WEATHER_SHADE_RADIUS*2,WEATHER_SHADE_RADIUS*2);
        weatherShade.setScaleX(WEATHER_SHADE_STRETCH);
        chrome = new ChromeImage(); chrome.setImageResource(id("home_chrome"));
        chrome.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        chrome.setScaleType(ImageView.ScaleType.FIT_XY); place(chrome,0,0,1280,456);

        greeting = label("#greeting","");
        profile = label("#profile-name","");
        clock = new DigitClock(); style(clock,box("#clock"),digits);
        clock.setSingleLine(true); place(clock,box("#clock"));
        period = label("#period",""); date = label("#date","");

        menu = new WallpaperMenu(activity,korean,semibold,scale,new WallpaperMenu.Listener() {
            public void applyClock(boolean use24Hour) {
                if (ClockFormat.save(HomeFace.this.activity,use24Hour)) {
                    refreshClock.run();
                } else {
                    Toast.makeText(HomeFace.this.activity,"시계 설정을 저장할 수 없습니다.",Toast.LENGTH_SHORT).show();
                }
            }
            public void saveLog() { LogExport.save(HomeFace.this.activity); }
            public void chooseHome() { HomeChooser.ask(HomeFace.this.activity); }
            public void applyApSource(boolean stock) {
                if (ApStatus.saveStockSource(HomeFace.this.activity,stock)) {
                    EventLog.write("설정", "Wi-Fi 표시: " + (stock ? "차량 내장 Wi-Fi" : "단풍 동글"));
                    refreshAp.run();
                } else {
                    Toast.makeText(HomeFace.this.activity,"Wi-Fi 표시 설정을 저장할 수 없습니다.",Toast.LENGTH_SHORT).show();
                }
            }
            public void applySafetyNotice(boolean on) {
                if (!StartupNotice.save(HomeFace.this.activity,on))
                    Toast.makeText(HomeFace.this.activity,"안전 안내 설정을 저장할 수 없습니다.",Toast.LENGTH_SHORT).show();
            }
            public void applySceneOptions(boolean again) {
                if (selectedWallpaper.automatic()) showWallpaper(false, again);
                else Toast.makeText(HomeFace.this.activity,"저장했습니다. 차량 배경이나 자동 풍경을 고르면 적용됩니다.",Toast.LENGTH_LONG).show();
            }
            public void apply(Wallpaper chosen) {
                if (chosen.save(HomeFace.this.activity)) {
                    selectedWallpaper = chosen;
                    EventLog.write("설정", "배경: " + chosen.id);
                    showWallpaper(false, true);
                } else {
                    Toast.makeText(HomeFace.this.activity,"배경화면을 저장할 수 없습니다.",Toast.LENGTH_SHORT).show();
                }
            }
        });
        clock.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        period.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        clockTarget = new ClockHoldTarget();
        clockTarget.setFocusable(true);
        clockTarget.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        clockTarget.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                menu.show(selectedWallpaper,ClockFormat.is24Hour(HomeFace.this.activity),ApStatus.stockSource(HomeFace.this.activity),
                        StartupNotice.enabled(HomeFace.this.activity));
                return true;
            }
        });
        StateListDrawable clockFocus = new StateListDrawable();
        clockFocus.addState(new int[]{android.R.attr.state_focused},highlight(0x107fa4de));
        clockTarget.setBackground(clockFocus);
        place(clockTarget,box("#clock-menu-trigger"));

        projectionTitle = label(".projection .title","폰 프로젝션");
        nameBox = box("#device-name"); modeBox = box("#connection-mode");
        deviceBox = box(".projection .action-copy");
        device = label("#device-name","");
        positionLabel(device,nameBox,nameBox.x,deviceBox.right() - nameBox.x);
        protocol = label("#connection-mode","");
        media = label("#now-playing","");
        media.setVisibility(View.GONE);
        media.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        dot = new View(activity); GradientDrawable indicator = new GradientDrawable();
        indicator.setShape(GradientDrawable.OVAL); indicator.setColor(Color.rgb(140,205,196));
        dot.setBackground(indicator);
        place(dot,modeBox.x,modeBox.centerY()-2.5f,5,5);

        weatherIcon = image("weather_unknown");
        temperature = label("#temperature","");
        weather = label("#weather-label","");
        narration = label("#narration","");
        narration.setSingleLine(false); narration.setMaxLines(3);
        narration.setEllipsize(TextUtils.TruncateAt.END);
        placeWeather();
        projectionButton = action("폰 프로젝션 열기","#projection-button",projection);
        apGlyph = image("ap_status_glyph"); placeToolbarGlyph(apGlyph,box("#ap-glyph"));
        apGlyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        apGlyph.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        // The AP slot's 72 px column, as tall as the two buttons beside it
        FaceLayout.Box apSlot = box("#ap-status"), row = box("#nemesis-button");
        place(target("네메시스 AP 문제 보기",apDetails),apSlot.x,row.y,apSlot.w,row.h);
        managerGlyph = image("nemesis_tools"); managerGlyph.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = px(design.shortcutInset());
        managerGlyph.setPadding(inset, inset, inset, inset);
        managerGlyph.setColorFilter(design.shortcutInk(), PorterDuff.Mode.SRC_IN);
        placeToolbarGlyph(managerGlyph,box("#nemesis-glyph"));
        action("네메시스 매니저 열기","#nemesis-button",nemesis);
        action("기본 홈 돌아가기","#home-button",home);
        root.addView(performance, infoPlace);

        // 폰 영역 바로 아래의 빈 자리. 누르면 Wi-Fi 상태를 열고 이번 연결에서는 다시 띄우지 않는다
        lateNotice = new TextView(activity);
        lateNotice.setTypeface(korean); lateNotice.setTextColor(0xffffdca3);
        lateNotice.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.max(12, px(14)));
        lateNotice.setIncludeFontPadding(false); lateNotice.setMaxLines(3);
        lateNotice.setPadding(px(10), px(5), px(10), px(5));
        GradientDrawable noticeBackground = new GradientDrawable();
        noticeBackground.setColor(0xb30a1020); noticeBackground.setCornerRadius(px(6));
        lateNotice.setBackground(noticeBackground);
        lateNotice.setVisibility(View.GONE); lateNotice.setFocusable(true);
        lateNotice.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { PhoneWatch.acknowledge(); lateNotice(null); apDetails.run(); }
        });
        FrameLayout.LayoutParams noticePlace = new FrameLayout.LayoutParams(-2, -2);
        noticePlace.leftMargin = px(LATE_NOTICE_X); noticePlace.topMargin = px(LATE_NOTICE_Y);
        lateNotice.setMaxWidth(px(LATE_NOTICE_WIDTH));
        canvas.addView(lateNotice, noticePlace);
    }

    /** null 이면 숨긴다. */
    void lateNotice(String text) {
        if (text != null && !TextUtils.equals(text, lateNotice.getText())) lateNotice.setText(text);
        lateNotice.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    /** 오른쪽 아래 정보를 누르거나 프로필 이름을 길게 누르면 프로세스 목록을 연다. */
    void systemMonitor(final Runnable open) {
        performance.setClickable(true);
        performance.setFocusable(true);
        performance.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) { open.run(); }
        });
        profile.setFocusable(true);
        profile.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View view) { open.run(); return true; }
        });
    }

    /** null 이면 숨긴다. */
    void systemInfo(String text) {
        performance.setText(text == null ? "" : text);
        performance.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    void apStatus(ApStatus.State state) {
        String tone;
        switch (state) {
            case READY: tone = "healthy"; break;
            case IDLE: case REPLUG: tone = "pending"; break;
            case WAITING: case UNKNOWN: tone = "unknown"; break;
            default: tone = "error";
        }
        int color = design.apColor(tone);
        apGlyph.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        apGlyph.setContentDescription("Wi-Fi 상태. " + state.label() + ". " + state.description());
    }

    void showSlowApps() { menu.showSlowApps(); }

    void nemesisIcon(Drawable installed) {
        if (installed == null) managerGlyph.setImageResource(id("nemesis_tools"));
        else managerGlyph.setImageBitmap(shortcutMask(installed));
    }

    private void showWallpaper(boolean opened, boolean chosen) {
        if (selectedWallpaper.automatic()) {
            autoScene.update(selectedWallpaper.autoCar, opened, chosen);
            return;
        }
        autoScene.stop();
        arrangeWeather(false);
        wallpaperReady = selectedWallpaper.show(wallpaperImage,false);
        if (wallpaperReady || selectedWallpaper.id.equals(reportedWallpaper)) return;
        reportedWallpaper = selectedWallpaper.id;
        EventLog.write("배경", "이미지를 읽지 못해 기본 배경으로 대신함: " + selectedWallpaper.id);
    }
    /**
     * 홈을 열 때와 분이 바뀔 때 부른다. 자동 배경은 시간대가 바뀌었으면 새로 고르고,
     * 고정 배경은 패키지 폴더가 늦게 준비됐을 때만 홈을 열면서 다시 읽는다.
     */
    void refreshWallpaper(boolean opened) {
        if (selectedWallpaper.automatic() || (opened && !wallpaperReady)) showWallpaper(opened, false);
    }

    // Android's SRC_IN alone flattens internal detail. Retain the installed logo's luminance as alpha.
    private static Bitmap shortcutMask(Drawable icon) {
        int width = Math.max(1, icon.getIntrinsicWidth());
        int height = Math.max(1, icon.getIntrinsicHeight());
        float scale = 128f / Math.max(width, height);
        width = Math.max(1, Math.round(width * scale));
        height = Math.max(1, Math.round(height * scale));
        Bitmap mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Rect previousBounds = new Rect(icon.getBounds());
        icon.setBounds(0, 0, width, height);
        try {
            icon.draw(new Canvas(mask));
        } finally {
            icon.setBounds(previousBounds);
        }
        int[] pixels = new int[width * height];
        mask.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) {
            int source = pixels[i];
            float luma = (0.2126f * Color.red(source) + 0.7152f * Color.green(source)
                    + 0.0722f * Color.blue(source)) / 255f;
            int alpha = Math.round(Color.alpha(source) * (0.08f + 0.92f * luma * luma));
            pixels[i] = Color.argb(alpha, 255, 255, 255);
        }
        mask.setPixels(pixels, 0, width, 0, 0, width, height);
        return mask;
    }

    private FaceLayout.Box box(String key) { return design.box(key); }
    private Typeface font(String path) { return Typeface.createFromAsset(activity.getAssets(),path); }

    void clock(String hello, String driver, String hhmm, String ampm, String day) {
        String title = driverTitle(driver);
        boolean show = !title.isEmpty();
        if (profileVisible == null || profileVisible.booleanValue() != show) {
            profile.setVisibility(show ? View.VISIBLE : View.GONE);
            heroLabel(greeting,"#greeting",show); heroLabel(clock,"#clock",show);
            heroLabel(period,"#period",show); heroLabel(date,"#date",show);
            place(clockTarget,show ? box("#clock-menu-trigger") : design.withoutProfile("#clock-menu-trigger"));
            profileVisible = show;
        }
        profile.setText(title); profile.setContentDescription(title + ". 길게 눌러 시스템 정보 열기"); greeting.setText(hello); clock.setText(hhmm); period.setText(ampm); date.setText(day);
        period.setVisibility(ampm.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        String clockDescription = ampm.isEmpty() ? hhmm : ampm + " " + hhmm;
        clockTarget.setContentDescription(clockDescription + ". 길게 눌러 런처 메뉴 열기");
    }

    static String driverTitle(String name) {
        if (name == null) return "";
        String base = name.trim().replaceAll("(?:\\s*님)+$","").trim();
        return base.isEmpty() ? "" : base + " 님";
    }

    private void heroLabel(TextView view, String key, boolean showProfile) {
        FaceLayout.Box reference = showProfile ? box(key) : design.withoutProfile(key);
        if (view == clock) place(view, reference);
        else positionLabel(view,reference,reference.x,reference.w+3);
    }

    void phone(String name, String mode) {
        boolean hasMode = !mode.isEmpty();
        String caption = !name.isEmpty() ? name : hasMode ? "연결된 휴대폰" : "연결된 기기 없음";
        float offset = hasMode ? 0 : (modeBox.y + modeBox.h - nameBox.y - nameBox.h)/2;
        projectionTitle.setTranslationY(px(offset)); device.setTranslationY(px(offset));
        media.setTranslationY(-px(offset));
        device.setText(caption); protocol.setText(mode);
        boolean connected = hasMode && !"연결 방식 선택".equals(mode);
        dot.setVisibility(connected ? View.VISIBLE : View.GONE);
        float labelX = modeBox.x + (connected ? 12 : 0);
        positionLabel(protocol,modeBox,labelX,deviceBox.right()-labelX);
        protocol.setVisibility(hasMode ? View.VISIBLE : View.GONE);
        String description = "폰 프로젝션. " + caption + (hasMode ? ". " + mode : "");
        if (("Apple CarPlay".equals(mode) || "Android Auto".equals(mode)) && !name.isEmpty())
            description = "Bluetooth로 확인한 연결 기기 " + name + ". 현재 프로젝션 " + mode;
        projectionDescription = description;
        describeProjection();
    }

    void nowPlaying(String text) {
        if (TextUtils.equals(media.getText(),text)) return;
        media.setText(text);
        media.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
        describeProjection();
    }

    private void describeProjection() {
        CharSequence track = media.getText();
        String description = projectionDescription;
        if (!TextUtils.isEmpty(track)) description += ". 현재 재생 중 " + track;
        projectionButton.setContentDescription(description + ". 열기");
    }

    /** 차가 없으면 차가 있던 자리에 날씨를 크게 보여 준다. */
    private void arrangeWeather(boolean withCar) {
        if (withCar == carShown) return;
        carShown = withCar;
        if (narration != null) placeWeather();    // 화면을 만드는 중이면 만들고 나서 한 번에 놓는다
    }

    private FaceLayout.Box weatherSlot(String key) { return carShown ? box(key) : design.withoutCar(key); }

    private void placeWeather() {
        weatherBox = weatherSlot(".weather"); tempBox = weatherSlot("#temperature");
        conditionBox = weatherSlot("#weather-label"); narrativeBox = weatherSlot("#narration");
        place(weatherIcon,weatherSlot("#weather-icon"));
        style(temperature,tempBox,digits); style(weather,conditionBox,korean); style(narration,narrativeBox,korean);
        int fontHeight = narration.getPaint().getFontMetricsInt(null);
        narration.setLineSpacing(Math.max(0,px(narrativeBox.lineHeight)-fontHeight),1);
        weatherShade.setVisibility(carShown ? View.GONE : View.VISIBLE);
        chrome.endDividerAt(carShown ? 0 : weatherBox.x - DIVIDER_GAP);
        if (weatherReport != null) weather(weatherReport,weatherMessage);
    }

    /** 밝은 풍경에서도 날씨 글자가 보이게 뒤를 은은하게 어둡게 한다. */
    private GradientDrawable weatherShadow() {
        GradientDrawable shadow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x8c060c16,0x4d060c16,0x00060c16});
        shadow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        shadow.setGradientRadius(px(WEATHER_SHADE_RADIUS));
        return shadow;
    }

    void weather(WeatherFeed.Report r, String message) {
        weatherReport = r; weatherMessage = message;
        String caption = r.condition.isEmpty() ? "날씨 정보 없음" : r.condition;
        String reading = Double.isNaN(r.tempC) ? "—" : Math.round(r.tempC) + "°";
        temperature.setText(reading); weather.setText(caption);
        weatherIcon.setImageResource(id("weather_" + Briefing.weatherKey(r.condition)));
        String brief = message.isEmpty() ? "차량 날씨 정보 수신 대기 중" : message;
        narration.setText(brief);
        float currentWidth = temperature.getPaint().measureText(reading)/scale;
        float gap = conditionBox.x - tempBox.right();
        float conditionX = tempBox.x + currentWidth + gap;
        positionLabel(temperature,tempBox,tempBox.x,currentWidth+3);
        positionLabel(weather,conditionBox,conditionX,weatherBox.right()-conditionX-8);
        StaticLayout lines = new StaticLayout(brief,narration.getPaint(),Math.max(1,px(narrativeBox.w)),
                Layout.Alignment.ALIGN_NORMAL,1f,0,false);
        float h = Math.min(3,lines.getLineCount()) * narrativeBox.lineHeight;
        float dy = Math.max(weatherBox.y-tempBox.y,(narrativeBox.h-h)/2);
        temperature.setTranslationY(px(dy)); weather.setTranslationY(px(dy));
        place(narration,narrativeBox.x,narrativeBox.y+dy,narrativeBox.w,h);
        narration.setContentDescription((r.place.isEmpty() ? "" : r.place + ". ") + brief);
    }

    private int id(String name) { return activity.getResources().getIdentifier(name,"drawable",activity.getPackageName()); }
    private int px(float value) { return Math.round(value*scale); }
    private void place(View view, FaceLayout.Box slot) { place(view,slot.x,slot.y,slot.w,slot.h); }
    // Match the center of the exported Home icon even when a scaled glyph has a fractional pixel origin.
    private void placeToolbarGlyph(ImageView glyph, FaceLayout.Box slot) {
        place(glyph, slot);
        glyph.setTranslationX((slot.x + slot.w / 2f) * scale - px(slot.x) - px(slot.w) / 2f);
        glyph.setTranslationY(slot.centerY() * scale - px(slot.y) - px(slot.h) / 2f);
    }
    private void place(View view,float x,float y,float w,float h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.max(1,px(w)),Math.max(1,px(h)));
        p.leftMargin = px(x); p.topMargin = px(y);
        if (view.getParent() == canvas) view.setLayoutParams(p); else canvas.addView(view,p);
    }
    private ImageView image(String resource) {
        ImageView v = new ImageView(activity); v.setImageResource(id(resource));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); return v;
    }
    private void positionLabel(TextView v,FaceLayout.Box slot,float x,float w) {
        float h = Math.max(slot.h,slot.fontSize*1.4f);
        place(v,x,slot.centerY()-h/2,w,h);
    }
    private void style(TextView v, FaceLayout.Box b, Typeface font) {
        v.setTypeface(font); v.setIncludeFontPadding(false); v.setGravity(Gravity.CENTER_VERTICAL);
        v.setTextColor(Color.WHITE); v.setTextSize(TypedValue.COMPLEX_UNIT_PX,b.fontSize*scale);
        // KitKat's TextView predates setLetterSpacing. Scale to the exported tracking.
        v.setTextScaleX(1+b.spacing/b.fontSize);
    }
    private TextView label(String key,String text) {
        FaceLayout.Box b = box(key);
        TextView t = new OutlinedLabel(); t.setText(text); t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END); style(t,b,b.weight >= 600 ? semibold : korean);
        // Static action labels occupy the web-measured slot before its chevron.
        // KitKat rounds glyph advances differently from the desktop renderer.
        float width = t.getPaint().measureText(text);
        float limit = px(b.w+2);
        if (width > limit && limit > 0) t.setTextScaleX(t.getTextScaleX()*limit/width);
        positionLabel(t,b,b.x,b.w+4); return t;
    }
    private View action(String text,String slot,final Runnable onClick) {
        View v = target(text,onClick); place(v,box(slot)); return v;
    }
    private View target(String text,final Runnable onClick) {
        View v = new View(activity); StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},highlight(0x237fa4de));
        states.addState(new int[]{android.R.attr.state_focused},highlight(0x157fa4de));
        v.setBackground(states); v.setFocusable(true); v.setContentDescription(text);
        v.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onClick.run(); } });
        return v;
    }
    private GradientDrawable highlight(int fill) {
        GradientDrawable d = new GradientDrawable(); d.setColor(fill); d.setCornerRadius(px(4));
        d.setStroke(Math.max(1,px(2)),Color.rgb(189,222,255)); return d;
    }

    /** A hold anywhere on the time/period opens the menu. Drags and extra pointers cancel it. */
    private final class ClockHoldTarget extends View {
        private float startX, startY;
        private boolean moved;
        private final int slop;

        ClockHoldTarget() {
            super(activity);
            slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                startX = event.getX(); startY = event.getY(); moved = false;
            } else if (!moved && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_POINTER_DOWN)) {
                float dx = event.getX() - startX, dy = event.getY() - startY;
                if (action == MotionEvent.ACTION_POINTER_DOWN || dx*dx + dy*dy > slop*slop) {
                    moved = true; cancelLongPress(); setPressed(false);
                }
            }
            return moved || super.onTouchEvent(event);
        }

        @Override public boolean onKeyDown(int key,KeyEvent event) {
            if (isActivationKey(key)) return true;
            return super.onKeyDown(key,event);
        }

        @Override public boolean onKeyUp(int key,KeyEvent event) {
            if (isActivationKey(key)) {
                if (!event.isCanceled()) performLongClick();
                return true;
            }
            return super.onKeyUp(key,event);
        }

        private boolean isActivationKey(int key) {
            return key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_SPACE;
        }
    }

    /** 가로 구분선과 고정 그림. 차 없이 쓸 때는 구분선이 날씨 앞에서 끝난다. */
    private final class ChromeImage extends ImageView {
        private float dividerEnd;    // 설계 좌표. 0이면 끝까지 그린다

        ChromeImage() { super(activity); }
        void endDividerAt(float x) { dividerEnd = x; invalidate(); }

        @Override protected void onDraw(Canvas target) {
            if (dividerEnd <= 0) { super.onDraw(target); return; }
            int save = target.save();
            target.clipRect(0,0,px(dividerEnd),getHeight());
            super.onDraw(target);
            target.restoreToCount(save);
            save = target.save();
            target.clipRect(px(dividerEnd),0,getWidth(),px(DIVIDER_Y - 4));    // 오른쪽에는 구분선 위의 홈 아이콘만 있다
            super.onDraw(target);
            target.restoreToCount(save);
        }
    }

    private final class OutlinedLabel extends TextView {
        OutlinedLabel() { super(activity); }
        @Override protected void onDraw(Canvas c) {
            Layout layout = getLayout();
            if (layout != null) {
                Paint p = getPaint();
                int color = p.getColor();
                Paint.Style style = p.getStyle();
                float width = p.getStrokeWidth();
                int save = c.save();
                try {
                    p.setColor(Color.BLACK); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f*scale);
                    c.translate(getCompoundPaddingLeft(),getBaseline()-layout.getLineBaseline(0));
                    layout.draw(c);
                } finally {
                    p.setColor(color); p.setStyle(style); p.setStrokeWidth(width);
                    c.restoreToCount(save);
                }
            }
            super.onDraw(c);
        }
    }

    /** KitKat has no tabular-nums font feature setting; keep the four digit cells at equal advances. */
    private final class DigitClock extends TextView {
        DigitClock() { super(activity); }
        @Override protected void onDraw(Canvas c) {
            String s = getText().toString();
            if (s.length() != 5) return;
            Paint p = getPaint(); p.setColor(getCurrentTextColor());
            float colon = p.measureText(":");
            float digit = (getWidth()-colon)/4f;
            float baseline = (getHeight()-p.ascent()-p.descent())/2f;
            float strokeWidth = p.getStrokeWidth();
            float x = 0;
            for (int i=0;i<s.length();i++) {
                float advance = i == 2 ? colon : digit;
                float centered = (advance-p.measureText(s,i,i+1))/2;
                p.setColor(Color.BLACK); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f*scale);
                c.drawText(s,i,i+1,x+centered,baseline,p);
                p.setColor(getCurrentTextColor()); p.setStyle(Paint.Style.FILL); p.setStrokeWidth(strokeWidth);
                c.drawText(s,i,i+1,x+centered,baseline,p);
                x += advance;
            }
        }
    }
}
