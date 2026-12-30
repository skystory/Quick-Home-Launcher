package io.github.skystory.quickhomelauncher;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class WallpaperMenu {
    interface Listener {
        void apply(Wallpaper wallpaper);
        /** 자동 배경 설정이 바뀌었다. again: 다른 풍경으로 바꾼다 */
        void applySceneOptions(boolean again);
        void applyClock(boolean use24Hour);
        void chooseHome();
        void saveLog();
        void applyApSource(boolean stock);
        void applySafetyNotice(boolean on);
    }

    private static final int PANEL = 0xff18222e;
    private static final int SURFACE = 0xff273543;
    private static final int EDGE = 0xff4c5b69;
    private static final int ACCENT = 0xffb8ddd9;
    private static final int TEXT = 0xfff1f5f7;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private final Activity context;
    private final Typeface regular, semibold;
    private final Listener listener;
    private final float scale;

    WallpaperMenu(Activity context, Typeface regular, Typeface semibold, float scale, Listener listener) {
        this.context = context;
        this.regular = regular;
        this.semibold = semibold;
        this.listener = listener;
        Point size = new Point();
        context.getWindowManager().getDefaultDisplay().getRealSize(size);
        // 메뉴는 여섯 줄이고 배율 1에서 523px 이다.
        // 여유를 두고 줄여 높이 456px 화면에도 들어가게 한다.
        this.scale = Math.min(Math.max(0.85f, scale), Math.min(size.x / 730f, size.y / 546f));
    }

    void show(final Wallpaper selected, final boolean use24Hour, final boolean stockAp, final boolean safetyAuto) {
        final Dialog dialog = newDialog("런처 메뉴");
        LinearLayout panel = panel(dialog, "런처 메뉴");
        TextView wallpapers = button("배경화면 변경", false);
        wallpapers.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        wallpapers.setPadding(px(18), 0, px(18), 0);
        panel.addView(wallpapers, new LinearLayout.LayoutParams(MATCH, px(56)));
        wallpapers.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                choose(selected, dialog);
            }
        });
        TextView clock = button("시계 설정", false);
        clock.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        clock.setPadding(px(18), 0, px(18), 0);
        LinearLayout.LayoutParams clockRow = new LinearLayout.LayoutParams(MATCH, px(56));
        clockRow.topMargin = px(8);
        panel.addView(clock, clockRow);
        clock.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseClock(use24Hour, dialog); }
        });
        // AP 아이콘이 볼 Wi-Fi: 단풍 동글 또는 차량 내장 Wi-Fi
        TextView wifi = button("Wi-Fi 표시", false);
        wifi.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        wifi.setPadding(px(18), 0, px(18), 0);
        LinearLayout.LayoutParams wifiRow = new LinearLayout.LayoutParams(MATCH, px(56));
        wifiRow.topMargin = px(8);
        panel.addView(wifi, wifiRow);
        wifi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseApSource(stockAp, dialog); }
        });
        // 시동 때 순정 안전 안내("동의함")를 자동으로 닫을지
        TextView safety = button("시동 안전 안내", false);
        safety.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        safety.setPadding(px(18), 0, px(18), 0);
        LinearLayout.LayoutParams safetyRow = new LinearLayout.LayoutParams(MATCH, px(56));
        safetyRow.topMargin = px(8);
        panel.addView(safety, safetyRow);
        safety.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { chooseSafetyNotice(safetyAuto, dialog); }
        });
        // 홈 버튼이 열 앱을 다시 고른다
        TextView home = button("기본 홈 다시 선택", false);
        home.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        home.setPadding(px(18), 0, px(18), 0);
        LinearLayout.LayoutParams homeRow = new LinearLayout.LayoutParams(MATCH, px(56));
        homeRow.topMargin = px(8);
        panel.addView(home, homeRow);
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                dialog.dismiss();
                listener.chooseHome();
            }
        });
        // 문제를 찾을 때 쓰는 기록을 USB 메모리에 저장한다
        TextView saveLog = button("로그 USB 저장", false);
        saveLog.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        saveLog.setPadding(px(18), 0, px(18), 0);
        LinearLayout.LayoutParams saveLogRow = new LinearLayout.LayoutParams(MATCH, px(56));
        saveLogRow.topMargin = px(8);
        panel.addView(saveLog, saveLogRow);
        saveLog.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                dialog.dismiss();
                listener.saveLog();
            }
        });
        TextView close = button("닫기", false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(px(104), px(48));
        cp.topMargin = px(14);
        cp.gravity = Gravity.RIGHT;
        panel.addView(close, cp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { dialog.dismiss(); }
        });
        present(dialog, 384);
    }

    private void chooseClock(boolean use24Hour, final Dialog menu) {
        final Dialog dialog = newDialog("시계 설정");
        LinearLayout panel = panel(dialog, "시계 설정");
        final RadioGroup formats = new RadioGroup(context);
        panel.addView(formats, new LinearLayout.LayoutParams(MATCH, WRAP));
        RadioButton twelve = clockOption("12시간제 (오전·오후)");
        final RadioButton twentyFour = clockOption("24시간제");
        formats.addView(twelve, new RadioGroup.LayoutParams(MATCH, px(54)));
        RadioGroup.LayoutParams row = new RadioGroup.LayoutParams(MATCH, px(54));
        row.topMargin = px(8);
        formats.addView(twentyFour, row);
        formats.check(use24Hour ? twentyFour.getId() : twelve.getId());
        actions(panel, dialog, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                menu.dismiss();
                listener.applyClock(twentyFour.isChecked());
            }
        });
        present(dialog, 412);
    }

    private void chooseApSource(boolean stockAp, final Dialog menu) {
        final Dialog dialog = newDialog("Wi-Fi 표시");
        LinearLayout panel = panel(dialog, "Wi-Fi 표시");
        final RadioGroup sources = new RadioGroup(context);
        panel.addView(sources, new LinearLayout.LayoutParams(MATCH, WRAP));
        RadioButton dongle = clockOption("단풍 동글 (USB 무선랜)");
        final RadioButton stock = clockOption("차량 내장 Wi-Fi");
        sources.addView(dongle, new RadioGroup.LayoutParams(MATCH, px(54)));
        RadioGroup.LayoutParams row = new RadioGroup.LayoutParams(MATCH, px(54));
        row.topMargin = px(8);
        sources.addView(stock, row);
        sources.check(stockAp ? stock.getId() : dongle.getId());
        actions(panel, dialog, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                menu.dismiss();
                listener.applyApSource(stock.isChecked());
            }
        });
        present(dialog, 412);
    }

    private void chooseSafetyNotice(boolean on, final Dialog menu) {
        final Dialog dialog = newDialog("시동 안전 안내");
        LinearLayout panel = panel(dialog, "시동 안전 안내");
        final RadioGroup choices = new RadioGroup(context);
        panel.addView(choices, new LinearLayout.LayoutParams(MATCH, WRAP));
        RadioButton manual = clockOption("직접 ‘동의함’ 누르기 (순정)");
        final RadioButton auto = clockOption("자동으로 닫기");
        choices.addView(manual, new RadioGroup.LayoutParams(MATCH, px(54)));
        RadioGroup.LayoutParams row = new RadioGroup.LayoutParams(MATCH, px(54));
        row.topMargin = px(8);
        choices.addView(auto, row);
        choices.check(on ? auto.getId() : manual.getId());
        actions(panel, dialog, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                menu.dismiss();
                listener.applySafetyNotice(auto.isChecked());
            }
        });
        present(dialog, 412);
    }

    /** NEMESIS 설정의 "천천히 시작할 앱 고르기". 프로세스와 앱 이름을 읽는 동안 화면이 멈추지 않게 뒤에서 읽고 연다. */
    void showSlowApps() {
        new Thread("quick-home-boot-apps") {
            @Override public void run() {
                BootApps.remember(context.getApplicationContext());
                final List<BootApps.App> apps = BootApps.list(context.getApplicationContext());
                context.runOnUiThread(new Runnable() {
                    @Override public void run() { if (!context.isFinishing()) chooseSlowApps(apps); }
                });
            }
        }.start();
    }

    private void chooseSlowApps(final List<BootApps.App> apps) {
        final Dialog dialog = newDialog("천천히 시작할 앱");
        LinearLayout panel = panel(dialog, "천천히 시작할 앱");
        TextView note = text(apps.isEmpty() ? "늦출 수 있는 앱을 아직 찾지 못했습니다. 헤드유닛을 다시 시작한 뒤 3분 안에 열어 보세요."
                : "후방카메라·공조·전화·내비처럼 늦추면 안 되는 앱은 빼고 보여 줍니다. 무슨 앱인지 모르면 체크하지 마세요.", 16, regular);
        note.setSingleLine(false);
        panel.addView(note, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        final List<CheckBox> checks = new ArrayList<>();
        for (BootApps.App app : apps)
            checks.add(checkOption(rows, app.label, app.packageName + " · 부팅 뒤 " + app.startSeconds + "초", app.slow));
        ScrollView scroll = new ScrollView(context);
        scroll.setScrollbarFadingEnabled(false);
        scroll.addView(rows);
        LinearLayout.LayoutParams viewport = new LinearLayout.LayoutParams(MATCH, px(apps.isEmpty() ? 0 : 300));
        viewport.topMargin = px(8);
        panel.addView(scroll, viewport);
        actions(panel, dialog, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                if (apps.isEmpty()) return;
                Set<String> chosen = new LinkedHashSet<>();
                for (int i = 0; i < checks.size(); i++) if (checks.get(i).isChecked()) chosen.add(apps.get(i).packageName);
                BootBoost.saveSlowChoice(context.getApplicationContext(), chosen);
            }
        });
        present(dialog, 678);
    }

    /** 체크 상자와 그 아래 설명 */
    private CheckBox checkOption(LinearLayout panel, String label, String description, boolean checked) {
        CheckBox option = checkBox(label, checked);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(MATCH, px(50));
        row.topMargin = px(8);
        panel.addView(option, row);
        TextView detail = text(description, 16, regular);
        detail.setSingleLine(false);
        detail.setPadding(px(12), px(4), px(12), 0);
        panel.addView(detail, new LinearLayout.LayoutParams(MATCH, WRAP));
        return option;
    }

    private CheckBox checkBox(String label, boolean checked) {
        CheckBox option = new CheckBox(context);
        option.setText(label);
        option.setSingleLine(true);
        option.setEllipsize(android.text.TextUtils.TruncateAt.END);
        option.setTypeface(regular);
        option.setTextColor(TEXT);
        option.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(20));
        option.setPadding(px(12), 0, px(12), 0);
        option.setBackground(control(SURFACE, EDGE, 7));
        option.setChecked(checked);
        return option;
    }

    private RadioButton clockOption(String label) {
        RadioButton option = new RadioButton(context);
        option.setId(View.generateViewId());
        option.setText(label);
        option.setSingleLine(true);
        option.setTypeface(regular);
        option.setTextColor(TEXT);
        option.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(20));
        option.setPadding(px(12), 0, px(12), 0);
        option.setBackground(control(SURFACE, EDGE, 7));
        return option;
    }

    private void choose(final Wallpaper initial, final Dialog menu) {
        final Dialog dialog = newDialog("배경화면 변경");
        final java.util.ArrayList<Wallpaper> path = new java.util.ArrayList<Wallpaper>();
        path.add(Wallpaper.root(context));
        final LinearLayout body = panel(dialog, "");
        body.removeAllViews();
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        final TextView title = text("", 23, semibold);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, MATCH, 1f));
        TextView back = button("‹ 뒤로", false);
        back.setBackground(control(0xff443d30, 0xffb09a6f, 22));
        header.addView(back, new LinearLayout.LayoutParams(px(86), px(44)));
        TextView close = button("× 닫기", false);
        close.setBackground(control(0xff483338, 0xffbb8587, 22));
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(px(86), px(44));
        closeParams.leftMargin = px(8);
        header.addView(close, closeParams);
        body.addView(header, new LinearLayout.LayoutParams(MATCH, px(48)));
        final android.widget.GridView grid = new android.widget.GridView(context);
        grid.setNumColumns(2);
        grid.setScrollbarFadingEnabled(false);
        grid.setHorizontalSpacing(px(10));
        grid.setVerticalSpacing(px(10));
        LinearLayout.LayoutParams viewport = new LinearLayout.LayoutParams(MATCH, px(218));
        viewport.topMargin = px(10);
        body.addView(grid, viewport);
        final TextView empty = text("차량 미확인\n현대·기아 메뉴에서 차종을 선택해 주세요", 20, regular);
        empty.setSingleLine(false);
        empty.setMaxLines(2);
        empty.setGravity(Gravity.CENTER);
        body.addView(empty, new LinearLayout.LayoutParams(MATCH, px(100)));
        final TextView apply = button("적용", true);
        LinearLayout footer = new LinearLayout(context);
        LinearLayout.LayoutParams footerRow = new LinearLayout.LayoutParams(MATCH, px(48));
        footerRow.topMargin = px(10);
        body.addView(footer, footerRow);
        // 자동 배경에만 쓰는 설정. 체크하면 바로 적용해 뒤에 보이는 화면으로 확인할 수 있다
        CheckBox hideCar = checkBox("차량 이미지 제외", SceneOptions.load(context).hideCar);
        footer.addView(hideCar, new LinearLayout.LayoutParams(px(232), MATCH));
        hideCar.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton box, boolean checked) {
                SceneOptions before = SceneOptions.load(context);
                applySceneOptions(new SceneOptions(checked, before.range, before.when), false);
            }
        });
        TextView random = button("무작위 설정  ›", false);
        LinearLayout.LayoutParams randomColumn = new LinearLayout.LayoutParams(px(176), MATCH);
        randomColumn.leftMargin = px(9);
        footer.addView(random, randomColumn);
        random.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseRandom(); }
        });
        footer.addView(new View(context), new LinearLayout.LayoutParams(0, MATCH, 1f));
        footer.addView(apply, new LinearLayout.LayoutParams(px(118), MATCH));
        class Directory extends android.widget.BaseAdapter {
            Wallpaper folder, pending;
            java.util.List<Wallpaper> items;
            void refresh() {
                folder = path.get(path.size() - 1);
                title.setText(folder.title);
                items = folder.installedChildren(context);
                pending = items.contains(initial) ? initial : null;
                boolean hasImages = !items.isEmpty() && !items.get(0).folder;
                apply.setVisibility(hasImages ? View.VISIBLE : View.INVISIBLE);
                apply.setEnabled(pending != null);
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                grid.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
                notifyDataSetChanged();
                grid.setSelection(0);
            }
            public int getCount() { return items.size(); }
            public Wallpaper getItem(int i) { return items.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View recycled, android.view.ViewGroup parent) {
                FrameLayout tile = (FrameLayout)recycled;
                if (tile == null) {
                    tile = new FrameLayout(context);
                    tile.setLayoutParams(new android.widget.AbsListView.LayoutParams(MATCH, px(104)));
                    tile.setPadding(px(3), px(3), px(3), px(3));
                    ImageView photo = new ImageView(context);
                    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    tile.addView(photo, new FrameLayout.LayoutParams(MATCH, MATCH));
                    TextView caption = text("", 19, semibold);
                    caption.setGravity(Gravity.BOTTOM | Gravity.LEFT);
                    caption.setPadding(px(13), 0, px(12), px(7));
                    caption.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[]{0x00101924, 0xe50a1119}));
                    tile.addView(caption, new FrameLayout.LayoutParams(MATCH, px(43), Gravity.BOTTOM));
                }
                Wallpaper item = getItem(i);
                Wallpaper cover = item.id.equals("defaults") ? initial : item;
                cover.show((ImageView)tile.getChildAt(0), true);
                boolean selected = !item.folder && item == pending;
                ((TextView)tile.getChildAt(1)).setText(item.title + (selected ? "  ✓" : ""));
                tile.setBackground(control(SURFACE, selected ? ACCENT : EDGE, 6));
                tile.setContentDescription(item.title + (selected ? ", 선택됨" : ""));
                return tile;
            }
            void up() {
                if (path.size() == 1) dialog.dismiss();
                else { path.remove(path.size() - 1); refresh(); }
            }
        }
        final Directory directory = new Directory();
        directory.refresh();
        grid.setAdapter(directory);
        grid.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> parent, View tile, int index, long id) {
                Wallpaper item = directory.getItem(index);
                if (item.folder) { path.add(item); directory.refresh(); }
                else { directory.pending = item; apply.setEnabled(true); directory.notifyDataSetChanged(); }
            }
        });
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { directory.up(); } });
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { dialog.dismiss(); menu.dismiss(); }
        });
        dialog.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            public boolean onKey(android.content.DialogInterface d, int key, android.view.KeyEvent event) {
                if (key != android.view.KeyEvent.KEYCODE_BACK) return false;
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) directory.up();
                return true;
            }
        });
        apply.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (directory.pending != null) {
                    listener.apply(directory.pending);
                    dialog.dismiss(); menu.dismiss();
                }
            }
        });
        present(dialog, 678);
    }

    /** 자동 배경의 풍경을 어디에서 언제 고를지 */
    private void chooseRandom() {
        final SceneOptions before = SceneOptions.load(context);
        final Dialog dialog = newDialog("무작위 설정");
        LinearLayout panel = panel(dialog, "무작위 설정");
        LinearLayout columns = new LinearLayout(context);
        panel.addView(columns, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout rangeColumn = column(columns, "어떤 풍경에서 고를까요", 0);
        LinearLayout whenColumn = column(columns, "언제 바꿀까요", px(12));
        final RadioGroup ranges = radios(rangeColumn, SceneOptions.RANGE_LABELS, before.range);
        final RadioGroup times = radios(whenColumn, SceneOptions.WHEN_LABELS, before.when);
        TextView another = button("지금 다른 풍경 보기", false);
        LinearLayout.LayoutParams anotherRow = new LinearLayout.LayoutParams(MATCH, px(48));
        anotherRow.topMargin = px(6);
        rangeColumn.addView(another, anotherRow);
        another.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { listener.applySceneOptions(true); }
        });
        TextView note = text("자동은 런처가 시작될 때, 시간대(아침·점심·저녁·밤)가 바뀔 때, 3시간 넘게 지나 홈을 다시 열 때 바꿉니다.", 16, regular);
        note.setSingleLine(false);
        LinearLayout.LayoutParams noteRow = new LinearLayout.LayoutParams(MATCH, WRAP);
        noteRow.topMargin = px(10);
        panel.addView(note, noteRow);
        actions(panel, dialog, new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                SceneOptions chosen = new SceneOptions(SceneOptions.load(context).hideCar, checkedIndex(ranges), checkedIndex(times));
                applySceneOptions(chosen, chosen.range != before.range);
            }
        });
        present(dialog, 678);
    }

    private void applySceneOptions(SceneOptions options, boolean again) {
        if (options.save(context)) listener.applySceneOptions(again);
        else Toast.makeText(context, "배경 설정을 저장할 수 없습니다.", Toast.LENGTH_SHORT).show();
    }

    private LinearLayout column(LinearLayout columns, String title, int leftMargin) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, WRAP, 1f);
        place.leftMargin = leftMargin;
        columns.addView(column, place);
        column.addView(text(title, 18, semibold), new LinearLayout.LayoutParams(MATCH, px(28)));
        return column;
    }

    private RadioGroup radios(LinearLayout column, String[] labels, int selected) {
        RadioGroup group = new RadioGroup(context);
        for (int i = 0; i < labels.length; i++) {
            RadioButton option = clockOption(labels[i]);
            RadioGroup.LayoutParams row = new RadioGroup.LayoutParams(MATCH, px(48));
            row.topMargin = i == 0 ? 0 : px(6);
            group.addView(option, row);
            if (i == selected) group.check(option.getId());
        }
        column.addView(group, new LinearLayout.LayoutParams(MATCH, WRAP));
        return group;
    }

    private static int checkedIndex(RadioGroup group) { return group.indexOfChild(group.findViewById(group.getCheckedRadioButtonId())); }

    private void actions(LinearLayout panel, final Dialog dialog, View.OnClickListener confirm) {
        LinearLayout footer = new LinearLayout(context);
        footer.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(MATCH, px(48));
        fp.topMargin = px(14);
        panel.addView(footer, fp);
        TextView cancel = button("취소", false);
        footer.addView(cancel, new LinearLayout.LayoutParams(px(104), MATCH));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        TextView apply = button("적용", true);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(px(118), MATCH);
        ap.leftMargin = px(9);
        footer.addView(apply, ap);
        apply.setOnClickListener(confirm);
    }

    private Dialog newDialog(String title) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        dialog.setCanceledOnTouchOutside(true);
        return dialog;
    }

    private LinearLayout panel(Dialog dialog, String title) {
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(22), px(17), px(22), px(18));
        body.setBackground(shape(PANEL, EDGE, 13));
        TextView heading = text(title, 27, semibold);
        heading.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(MATCH, px(38));
        hp.bottomMargin = px(12);
        body.addView(heading, hp);
        dialog.setContentView(body);
        return body;
    }

    private void present(Dialog dialog, int width) {
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        WindowManager.LayoutParams lp = window.getAttributes();
        lp.dimAmount = 0.68f;
        lp.width = px(width);
        lp.height = WRAP;
        lp.gravity = Gravity.CENTER;
        window.setAttributes(lp);
        dialog.show();
    }

    private TextView text(String label, int size, Typeface typeface) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTypeface(typeface);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size));
        view.setTextColor(TEXT);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        return view;
    }

    private TextView button(String label, boolean primary) {
        TextView view = text(label, 20, primary ? semibold : regular);
        view.setGravity(Gravity.CENTER);
        view.setFocusable(true);
        view.setClickable(true);
        view.setTextColor(primary ? PANEL : TEXT);
        view.setBackground(control(primary ? ACCENT : SURFACE, primary ? ACCENT : EDGE, 7));
        return view;
    }

    private StateListDrawable control(int fill, int edge, int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, shape(0xff769c9e, Color.WHITE, radius));
        states.addState(new int[] {android.R.attr.state_focused}, shape(fill, Color.WHITE, radius));
        states.addState(new int[0], shape(fill, edge, radius));
        return states;
    }

    private GradientDrawable shape(int fill, int edge, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(px(radius));
        bg.setStroke(px(2), edge);
        return bg;
    }

    private int px(float value) { return Math.round(value * scale); }
}
