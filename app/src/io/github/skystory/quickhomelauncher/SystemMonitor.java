package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * 홈 화면 오른쪽 아래의 시스템 정보와, 누르면 열리는 프로세스 목록.
 * 홈 화면이 보일 때만 재고, 화면을 떠나면 스레드가 끝난다.
 */
final class SystemMonitor {
    private static final String KEY = "system_info_overlay";
    private static final long FIRST_SAMPLE_MS = 1000L, OVERLAY_PERIOD_MS = 5000L, LIST_PERIOD_MS = 3000L;
    private static final int OVERLAY_PROCESSES = 3, LIST_ROWS = 9;
    private static final int TEXT = 0xffe6ebf2, DIM = 0xff9fb0c6, ACCENT = 0xff8ccdc4, ROW = 0xff24303f;

    private final Activity activity;
    private final HomeFace face;
    private final Handler main = new Handler();
    private final float scale;
    private boolean visible, overlay;
    private Thread sampler;
    private int generation;

    // 열려 있는 목록 창. 닫혀 있으면 null
    private Dialog listDialog;
    private TextView listSummary;
    private final TextView[][] listCells = new TextView[LIST_ROWS][4];
    private volatile boolean listOpen;

    SystemMonitor(Activity activity, HomeFace face) {
        this.activity = activity;
        this.face = face;
        Point size = new Point();
        activity.getWindowManager().getDefaultDisplay().getRealSize(size);
        scale = Math.min(1.5f, Math.min(size.x / 860f, size.y / 470f));
        overlay = savedOverlay();
    }

    /** 홈을 열 때마다 설정을 다시 읽어 NEMESIS Manager 에서 바꾼 것을 바로 따른다. */
    void start() {
        visible = true;
        overlay = savedOverlay();
        updateSampling();
    }

    /** NEMESIS 설정이 없는 옛 버전에서는 앱에 저장한 값을 쓴다. */
    private boolean savedOverlay() {
        String chosen = PackageSettings.value(PackageSettings.SYSTEM_INFO);
        return chosen.isEmpty() ? activity.getSharedPreferences("home_ui", 0).getBoolean(KEY, true) : chosen.equals("1");
    }

    void stop() {
        visible = false;
        if (listDialog != null) listDialog.dismiss();
        updateSampling();
    }

    static boolean needsSampling(boolean visible, boolean overlay, boolean listOpen) { return visible && (overlay || listOpen); }

    /** 한 번 잴 때마다 만드는 결과 */
    private static final class Sample {
        final String system, unlisted;
        final List<ProcessUsage.Usage> usages;
        Sample(ProcessUsage.Snapshot before, ProcessUsage.Snapshot after, String wifi) {
            system = systemText(before, after) + (wifi.isEmpty() ? "" : "   " + wifi);
            usages = ProcessUsage.compare(before, after);
            unlisted = "목록 밖 " + PerformanceStats.percent(ProcessUsage.unlistedPercent(before, after, usages));
        }
    }

    private void updateSampling() {
        if (!overlay) face.systemInfo(null);
        if (!needsSampling(visible, overlay, listOpen)) {
            generation++;
            if (sampler != null) sampler.interrupt();
            sampler = null;
            return;
        }
        if (sampler != null) return;
        if (overlay && !listOpen) face.systemInfo("시스템 정보 확인 중");
        final int token = ++generation;
        sampler = new Thread("quick-home-system-info") {
            @Override public void run() {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                ProcessUsage reader = new ProcessUsage(new File("/proc"));
                ProcessUsage.Snapshot previous = reader.read();
                long[] previousTraffic = DeviceStats.wifiTraffic();
                long previousMs = SystemClock.elapsedRealtime();
                long waitMs = FIRST_SAMPLE_MS;
                while (!isInterrupted()) {
                    try { Thread.sleep(waitMs); } catch (InterruptedException stopped) { return; }
                    ProcessUsage.Snapshot latest = reader.read();
                    long[] latestTraffic = DeviceStats.wifiTraffic();
                    long latestMs = SystemClock.elapsedRealtime();
                    publish(token, new Sample(previous, latest, DeviceStats.trafficText(previousTraffic, latestTraffic, latestMs - previousMs)));
                    previous = latest;
                    previousTraffic = latestTraffic;
                    previousMs = latestMs;
                    waitMs = listOpen ? LIST_PERIOD_MS : OVERLAY_PERIOD_MS;
                }
            }
        };
        sampler.start();
    }

    private void publish(final int token, final Sample sample) {
        main.post(new Runnable() {
            @Override public void run() {
                if (!visible || token != generation) return;
                if (overlay) face.systemInfo(sample.system + "\n" + topText(sample.usages));
                if (listOpen) showRows(sample);
            }
        });
    }

    private static String systemText(ProcessUsage.Snapshot before, ProcessUsage.Snapshot after) {
        String temperature = DeviceStats.temperatureText(DeviceStats.temperature());
        return "CPU " + PerformanceStats.percent(PerformanceStats.cpuPercent(before.cpu, after.cpu))
                + "   RAM " + DeviceStats.memoryText(PerformanceStats.read("/proc/meminfo", false))
                + (temperature.isEmpty() ? "" : "   " + temperature);
    }

    /** 가장 많이 쓰는 것 세 개. 긴 앱 이름은 뒤쪽만 보인다. */
    static String topText(List<ProcessUsage.Usage> usages) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(OVERLAY_PROCESSES, usages.size()); i++) {
            ProcessUsage.Usage usage = usages.get(i);
            if (usage.percent < 0.5) break;
            if (text.length() > 0) text.append(" · ");
            text.append(shortName(usage.entry.name)).append(String.format(Locale.US, " %.0f%%", usage.percent));
        }
        return text.length() == 0 ? "많이 쓰는 프로세스 없음" : text.toString();
    }

    static String shortName(String name) {
        String label = ProcessUsage.label(name);
        if (!label.equals(name)) return label;
        int dot = name.lastIndexOf('.', name.lastIndexOf('.') - 1);
        String shorter = name.indexOf('.') > 0 && dot > 0 ? name.substring(dot + 1) : name;
        return shorter.length() > 18 ? shorter.substring(0, 17) + "…" : shorter;
    }

    // ---- 프로세스 목록 창 ----

    void show() {
        if (listOpen || !visible) return;
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle("시스템 정보");
        dialog.setCanceledOnTouchOutside(true);

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(22), px(14), px(22), px(14));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xf5141c28);
        background.setCornerRadius(px(12));
        background.setStroke(Math.max(1, px(1)), 0xff3a4a5e);
        panel.setBackground(background);

        listSummary = text("확인 중", 20, ACCENT);
        panel.addView(listSummary, new LinearLayout.LayoutParams(-1, px(34)));
        panel.addView(row(new TextView[]{text("프로세스", 14, DIM), text("CPU", 14, DIM), text("메모리", 14, DIM), text("부팅 뒤 CPU", 14, DIM)}, false));
        for (int i = 0; i < LIST_ROWS; i++) {
            listCells[i] = new TextView[]{text("", 16, TEXT), text("", 16, TEXT), text("", 16, TEXT), text("", 16, TEXT)};
            panel.addView(row(listCells[i], i % 2 == 0));
        }

        LinearLayout buttons = new LinearLayout(activity);
        final TextView overlayButton = button(overlay ? "화면 표시 끄기" : "화면 표시 켜기");
        overlayButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (saveOverlay(!overlay)) overlayButton.setText(overlay ? "화면 표시 끄기" : "화면 표시 켜기");
            }
        });
        TextView logButton = button("로그에 남기기");
        logButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { writeLog(); }
        });
        TextView closeButton = button("닫기");
        closeButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dialog.dismiss(); }
        });
        for (TextView button : new TextView[]{overlayButton, logButton, closeButton}) {
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, px(46), 1);
            place.leftMargin = place.rightMargin = px(4);
            buttons.addView(button, place);
        }
        LinearLayout.LayoutParams buttonRow = new LinearLayout.LayoutParams(-1, -2);
        buttonRow.topMargin = px(10);
        panel.addView(buttons, buttonRow);

        dialog.setContentView(panel);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface dismissed) {
                listOpen = false;
                listDialog = null;
                latestSample = null;
                updateSampling();
            }
        });
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        WindowManager.LayoutParams place = window.getAttributes();
        place.width = px(820);
        place.height = -2;
        place.gravity = Gravity.CENTER;
        place.dimAmount = 0.6f;
        window.setAttributes(place);

        listDialog = dialog;
        listOpen = true;
        dialog.show();
        // 이미 재고 있으면 5초를 기다리지 않게 새로 시작한다
        generation++;
        if (sampler != null) sampler.interrupt();
        sampler = null;
        updateSampling();
    }

    private Sample latestSample;

    private void showRows(Sample sample) {
        latestSample = sample;
        String clock = DeviceStats.clockText();
        listSummary.setText(sample.system + (clock.isEmpty() ? "" : "   " + clock) + "   부하 " + DeviceStats.load() + "   " + sample.unlisted);
        for (int i = 0; i < LIST_ROWS; i++) {
            boolean filled = i < sample.usages.size();
            ProcessUsage.Usage usage = filled ? sample.usages.get(i) : null;
            String label = filled ? ProcessUsage.label(usage.entry.name) : "";
            listCells[i][0].setText(!filled || label.equals(usage.entry.name) ? label : label + "  " + usage.entry.name);
            listCells[i][1].setText(filled ? String.format(Locale.US, "%.1f%%", usage.percent) : "");
            listCells[i][2].setText(filled && !usage.entry.kernelThread ? usage.entry.memoryKb / 1024 + "MB" : "");
            listCells[i][3].setText(filled ? duration(usage.entry.cpuSeconds()) : "");
        }
    }

    static String duration(long seconds) { return seconds < 60 ? seconds + "초" : seconds / 60 + "분 " + seconds % 60 + "초"; }

    private void writeLog() {
        if (latestSample == null) return;
        EventLog.write("시스템", latestSample.system.replaceAll(" +", " ") + " " + DeviceStats.clockText() + " 부하 " + DeviceStats.load()
                + " | " + ProcessUsage.summary(latestSample.usages, 15) + " | " + latestSample.unlisted);
        Toast.makeText(activity, "로그에 남겼습니다. '로그 USB 저장'으로 꺼낼 수 있습니다.", Toast.LENGTH_SHORT).show();
    }

    private boolean saveOverlay(boolean on) {
        if (!activity.getSharedPreferences("home_ui", 0).edit().putBoolean(KEY, on).commit()) {
            Toast.makeText(activity, "시스템 정보 설정을 저장하지 못했습니다.", Toast.LENGTH_SHORT).show();
            return false;
        }
        overlay = on;
        EventLog.write("설정", "시스템 정보 표시 " + (on ? "켜기" : "끄기"));
        updateSampling();
        if (PackageSettings.available()) saveToNemesis(on);
        return true;
    }

    /** NEMESIS Manager 에도 같은 값이 보이게 한다. */
    private void saveToNemesis(final boolean on) {
        new Thread("quick-home-setting") {
            @Override public void run() {
                if (PackageSettings.save(PackageSettings.SYSTEM_INFO, on ? "1" : "0")) return;
                main.post(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(activity, "NEMESIS 설정에 저장하지 못했습니다. 잠시 뒤 다시 해 주세요.", Toast.LENGTH_SHORT).show();
                        overlay = savedOverlay();
                        updateSampling();
                    }
                });
            }
        }.start();
    }

    /** 이름은 넓게, 숫자 세 칸은 오른쪽 정렬 */
    private LinearLayout row(TextView[] cells, boolean shaded) {
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(px(8), 0, px(8), 0);
        if (shaded) row.setBackgroundColor(ROW);
        float[] weights = {5f, 1f, 1.2f, 1.6f};
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) cells[i].setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
            row.addView(cells[i], new LinearLayout.LayoutParams(0, px(26), weights[i]));
        }
        return row;
    }

    private TextView button(String title) {
        TextView button = text(title, 18, TEXT);
        button.setGravity(Gravity.CENTER);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xff2c3a4c);
        background.setCornerRadius(px(8));
        button.setBackground(background);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(activity);
        Typeface font = face.korean;
        view.setTypeface(font);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private int px(float value) { return Math.round(value * scale); }
}
