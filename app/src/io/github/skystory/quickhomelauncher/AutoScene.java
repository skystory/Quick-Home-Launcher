package io.github.skystory.quickhomelauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Random;

/**
 * 풍경을 무작위로 골라 내 차를 얹는다. 어떤 풍경에서 언제 고를지, 차를 뺄지는 SceneOptions 를 따른다.
 * 풍경(scenes/)은 모든 차종이 함께 쓰고, 차(cars/)는 차종마다 빛 방향이 다른 투명 이미지 세 장이다.
 * 풍경은 차 화면과 같은 1920×720 이고, 차를 놓을 자리는 scenes.json 에 있다.
 * 고를 때만 별도 스레드에서 한 장으로 합치므로 평소에는 CPU 를 쓰지 않는다.
 */
final class AutoScene {
    interface Screen {
        /** @param withCar 배경에 차가 그려져 있는가 */
        void show(Bitmap background, boolean withCar);
    }

    static final File SCENE_FOLDER = new File(RootCommand.PACKAGE_DIR, "scenes");
    static final File CAR_FOLDER = new File(RootCommand.PACKAGE_DIR, "cars");
    static final String[] SEASONS = {"봄", "여름", "가을", "겨울"};
    static final String[] TIMES = {"아침", "점심", "저녁", "밤"};
    static final int UNKNOWN_MOMENT = -1;
    private static final int FIRST_VALID_YEAR = 2025;                  // 부팅 직후 시계는 2015년이다
    private static final float BRIGHTEST = 0.94f, LEAST_GAIN = 0.55f;  // 흰 차가 하얗게 날아가지 않게

    static final class Scene {
        final String id, title, light;
        final int moment;
        final float[] tint;
        Scene(String id, String title, String light, int moment, float[] tint) {
            this.id = id; this.title = title; this.light = light; this.moment = moment; this.tint = tint;
        }
        String describe() { return SEASONS[moment / TIMES.length] + " " + TIMES[moment % TIMES.length] + " · " + title; }
    }

    /** 3~5월 봄, 6~8월 여름, 9~11월 가을, 12~2월 겨울. month 는 1~12 */
    static int season(int month) { return month % 12 / 3 == 0 ? 3 : month / 3 - 1; }

    /** 6시 아침, 11시 점심, 17시 저녁, 20시 밤 */
    static int time(int hour) { return hour < 6 || hour >= 20 ? 3 : hour < 11 ? 0 : hour < 17 ? 1 : 2; }

    /** 부팅 직후에는 시계가 옛날 날짜라서 날짜·계절·요일을 믿을 수 없다. */
    static boolean clockReady(Calendar now) { return now.get(Calendar.YEAR) >= FIRST_VALID_YEAR; }

    /** 계절과 시간대를 합친 번호. 시계가 아직 맞지 않으면 UNKNOWN_MOMENT */
    static int moment(Calendar now) {
        if (!clockReady(now)) return UNKNOWN_MOMENT;
        return season(now.get(Calendar.MONTH) + 1) * TIMES.length + time(now.get(Calendar.HOUR_OF_DAY));
    }

    /** 설정한 범위의 풍경 가운데 하나. 다른 것이 있으면 바로 전에 나온 것은 피한다. 시각을 모르면 전체에서 고른다. */
    static Scene choose(List<Scene> scenes, SceneOptions options, int moment, String lastId, Random random) {
        List<Scene> fitting = new ArrayList<Scene>();
        for (Scene scene : scenes)
            if (!scene.id.equals(lastId) && (moment == UNKNOWN_MOMENT || options.fits(scene.moment, moment))) fitting.add(scene);
        Scene last = find(scenes, lastId);
        return !fitting.isEmpty() ? fitting.get(random.nextInt(fitting.size())) : last != null ? last : scenes.get(0);
    }

    static Scene find(List<Scene> scenes, String id) {
        for (Scene scene : scenes) if (scene.id.equals(id)) return scene;
        return null;
    }

    /** 풍경 빛에 맞춘 색 배율. brightest 는 차에서 가장 밝은 부분(0~1) */
    static float[] gains(float[] tint, float brightest) {
        float strongest = Math.max(tint[0], Math.max(tint[1], tint[2])) * brightest;
        float limit = Math.min(1f, Math.max(LEAST_GAIN, BRIGHTEST / Math.max(strongest, 0.01f)));
        return new float[]{tint[0] * limit, tint[1] * limit, tint[2] * limit};
    }

    static List<Scene> scenes(JSONObject data) throws JSONException {
        List<Scene> scenes = new ArrayList<Scene>();
        JSONArray rows = data.getJSONArray("scenes");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            JSONArray tint = row.getJSONArray("tint");
            scenes.add(new Scene(row.getString("id"), row.getString("title"), row.getString("light"),
                    row.getInt("season") * TIMES.length + row.getInt("time"),
                    new float[]{(float)tint.getDouble(0), (float)tint.getDouble(1), (float)tint.getDouble(2)}));
        }
        return scenes;
    }

    // 화면을 다시 만들어도 같은 풍경이 이어지도록 프로세스가 살아 있는 동안 남긴다. 모두 화면 스레드에서만 쓴다
    private static JSONObject data;
    private static List<Scene> scenes;
    private static Scene current;
    private static boolean chosenHere;                                 // 런처가 시작된 뒤 한 번이라도 골랐는가
    private static boolean guessedHere;                                // 시계가 맞기 전에 지난번 시간대로 미리 골랐는가
    private static long chosenAt;
    private static Bitmap ready;
    private static String readyKey = "";
    private static final Random RANDOM = new Random();

    private final Context context;
    private final Screen screen;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String shownKey = "", requestedKey = "", failedKey = "";

    AutoScene(Context context, Screen screen) { this.context = context.getApplicationContext(); this.screen = screen; }

    /** 고정 배경으로 바꿨다. 합치던 것이 늦게 끝나도 화면에 넣지 않는다. */
    void stop() { shownKey = requestedKey = failedKey = readyKey = ""; ready = null; }

    /**
     * 바꿀 때가 됐으면 새로 고르고, 화면에 없으면 띄운다. 분마다 불러도 된다.
     * @param selectedCar 고른 배경의 차종 이미지 이름(sonata_dn8_dnh 등). 비어 있으면 풍경만
     * @param opened 홈을 새로 열었는지
     * @param again 사용자가 다시 골랐다. 다른 풍경으로 바꾼다
     */
    void update(String selectedCar, boolean opened, boolean again) {
        if (!load()) { screen.show(null, false); return; }
        SceneOptions options = SceneOptions.load(context);
        SharedPreferences settings = context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
        Calendar today = Calendar.getInstance();
        int moment = moment(today), day = today.get(Calendar.YEAR) * 1000 + today.get(Calendar.DAY_OF_YEAR);
        long now = SystemClock.elapsedRealtime();
        String lastId = settings.getString("scene", Wallpaper.restoredScene());
        // 업데이트 뒤에는 고른 때의 기록이 없다. 고정해 둔 풍경은 그대로 잇는다
        boolean keepsFixed = options.when == SceneOptions.WHEN_NEVER && find(scenes, lastId) != null;
        int lastMoment = settings.getInt("scene_moment", keepsFixed ? 0 : UNKNOWN_MOMENT);
        if (!chosenHere && !again && options.picksAtStart() && lastMoment != UNKNOWN_MOMENT) {
            if (moment == UNKNOWN_MOMENT && !guessedHere) {
                current = choose(scenes, options, lastMoment, lastId, RANDOM);
                guessedHere = true;
                chosenAt = now;
                settings.edit().putString("scene", current.id).apply();
            } else if (guessedHere && moment == lastMoment) {          // 시계가 맞고 보니 같은 시간대다. 미리 고른 풍경을 그대로 쓴다
                chosenHere = true;
                settings.edit().putInt("scene_day", day).apply();
            }
        }
        if (again || options.due(!chosenHere, opened, moment, lastMoment, day, settings.getInt("scene_day", 0), now - chosenAt)) {
            current = choose(scenes, options, moment, lastId, RANDOM);
            chosenAt = now;
            SharedPreferences.Editor chosen = settings.edit().putString("scene", current.id);
            if (moment != UNKNOWN_MOMENT) {
                chosenHere = true;
                chosen.putInt("scene_moment", moment).putInt("scene_day", day);
            }
            chosen.apply();
        } else if (current == null) {
            current = find(scenes, lastId);
            if (current == null) current = choose(scenes, options, moment, lastId, RANDOM);
        }
        String car = options.hideCar ? "" : selectedCar;
        String key = current.id + "|" + car;
        if (key.equals(shownKey) || key.equals(requestedKey) || (key.equals(failedKey) && !opened)) return;
        if (key.equals(readyKey)) { requestedKey = ""; shownKey = key; screen.show(ready, !car.isEmpty()); return; }
        requestedKey = key;
        compose(key, current, car);
    }

    private boolean load() {
        if (scenes != null) return true;
        try {
            data = new JSONObject(Wallpaper.asset(context, "scenes.json"));
            scenes = scenes(data);
            return true;
        } catch (IOException missing) { EventLog.error("풍경 목록 읽기", missing); }
        catch (JSONException broken) { EventLog.error("풍경 목록 읽기", broken); }
        return false;
    }

    private void compose(final String key, final Scene scene, final String car) {
        final String carImage = car.isEmpty() ? "" : car + "_" + scene.light;
        final JSONArray place = data.optJSONObject("cars") == null ? null : data.optJSONObject("cars").optJSONArray(carImage);
        new Thread("auto-scene") {
            @Override public void run() {
                long started = SystemClock.elapsedRealtime();
                Bitmap background = null;
                boolean withCar = false;
                try {
                    background = decode(new File(SCENE_FOLDER, scene.id + ".webp"), true);
                    if (background != null && place != null) withCar = draw(background, new File(CAR_FOLDER, carImage + ".webp"), place, scene.tint);
                } catch (OutOfMemoryError tooLarge) { background = null; }
                catch (RuntimeException broken) { EventLog.error("풍경 만들기", broken); background = null; }
                finish(key, scene, carImage, background, carImage.isEmpty() || withCar, SystemClock.elapsedRealtime() - started);
            }
        }.start();
    }

    private static Bitmap decode(File file, boolean mutable) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inMutable = mutable;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        Bitmap image = BitmapFactory.decodeFile(file.getPath(), options);
        return image == null || !mutable || image.isMutable() ? image : image.copy(Bitmap.Config.ARGB_8888, true);
    }

    private static boolean draw(Bitmap background, File carFile, JSONArray place, float[] tint) {
        Bitmap car = decode(carFile, false);
        if (car == null) return false;
        float[] gains = gains(tint, (float)place.optDouble(2, 1));
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                gains[0], 0, 0, 0, 0,
                0, gains[1], 0, 0, 0,
                0, 0, gains[2], 0, 0,
                0, 0, 0, 1, 0})));
        car.setDensity(background.getDensity());
        new Canvas(background).drawBitmap(car, place.optInt(0), place.optInt(1), paint);
        car.recycle();
        return true;
    }

    private void finish(final String key, final Scene scene, final String carImage, final Bitmap background, final boolean complete, final long elapsed) {
        handler.post(new Runnable() {
            public void run() {
                if (!key.equals(requestedKey)) return;                 // 그사이 다른 배경을 골랐다
                requestedKey = "";
                if (background == null || !complete) {
                    if (!key.equals(failedKey)) EventLog.write("배경", (background == null ? "풍경" : "차 이미지") + "를 읽지 못함: " + key);
                    failedKey = key;
                } else {
                    failedKey = "";
                    EventLog.write("배경", "자동: " + scene.describe() + (carImage.isEmpty() ? " · 차 없이" : "") + " (" + elapsed + "ms)");
                }
                if (background != null && complete) { ready = background; readyKey = shownKey = key; }
                screen.show(background, background != null && complete && !carImage.isEmpty());
            }
        });
    }
}
