package io.github.skystory.quickhomelauncher;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 자동 배경 설정: 차량 이미지를 뺄지, 어떤 풍경에서 고를지, 언제 바꿀지.
 * "차량 제외-범위-때"를 숫자로 이은 글자(예: 0-0-0) 하나로 저장한다. 업데이트할 때 scripts/preserve-vehicle.sh 가 그대로 옮긴다.
 */
final class SceneOptions {
    static final int RANGE_SEASON_AND_TIME = 0, RANGE_TIME = 1, RANGE_SEASON = 2, RANGE_ALL = 3;
    static final int WHEN_AUTO = 0, WHEN_OPENED = 1, WHEN_TIME_CHANGES = 2, WHEN_DAILY = 3, WHEN_NEVER = 4;
    static final String[] RANGE_LABELS = {"계절·시간 맞춤 (기본)", "시간대만 맞춤", "계절만 맞춤", "전체에서"};
    static final String[] WHEN_LABELS = {"자동 (기본)", "홈을 열 때마다", "시간대가 바뀔 때만", "하루에 한 번", "바꾸지 않음 (고정)"};

    private static final String KEY = "scene_options";
    private static final long REOPENED_AFTER_MS = 3 * 60 * 60 * 1000L;     // 자동: 오래 뒤에 홈을 다시 열면 새로 고른다
    private static final long OPENED_GAP_MS = 60 * 1000L;                  // 홈을 열 때마다: 잠깐 나갔다 온 것은 세지 않는다

    final boolean hideCar;
    final int range, when;

    SceneOptions(boolean hideCar, int range, int when) {
        this.hideCar = hideCar;
        this.range = range >= 0 && range < RANGE_LABELS.length ? range : RANGE_SEASON_AND_TIME;
        this.when = when >= 0 && when < WHEN_LABELS.length ? when : WHEN_AUTO;
    }

    static SceneOptions parse(String text) {
        if (text == null || !text.matches("[01]-[0-9]-[0-9]")) return new SceneOptions(false, RANGE_SEASON_AND_TIME, WHEN_AUTO);
        return new SceneOptions(text.charAt(0) == '1', text.charAt(2) - '0', text.charAt(4) - '0');
    }

    @Override public String toString() { return (hideCar ? 1 : 0) + "-" + range + "-" + when; }

    String describe() { return (hideCar ? "차량 제외, " : "") + "풍경 " + plain(RANGE_LABELS[range]) + ", 바꾸기 " + plain(WHEN_LABELS[when]); }
    private static String plain(String label) { return label.replaceAll(" \\(.*\\)", ""); }

    /** 이 시간대에 써도 되는 풍경인가 */
    boolean fits(int sceneMoment, int moment) {
        int times = AutoScene.TIMES.length;
        if (range == RANGE_ALL) return true;
        if (range == RANGE_TIME) return sceneMoment % times == moment % times;
        if (range == RANGE_SEASON) return sceneMoment / times == moment / times;
        return sceneMoment == moment;
    }

    /**
     * 지금 새 풍경을 골라야 하는가.
     * @param first 런처가 시작된 뒤 아직 고르지 않았다
     * @param opened 홈을 새로 열었다
     * @param lastMoment 마지막에 고른 시간대, lastDay 마지막에 고른 날. 고른 적이 없으면 둘 다 음수
     */
    boolean due(boolean first, boolean opened, int moment, int lastMoment, int day, int lastDay, long sinceChosenMs) {
        if (moment == AutoScene.UNKNOWN_MOMENT) return false;              // 부팅 직후 시계가 맞기 전에는 마지막 풍경 그대로
        if (lastMoment < 0) return true;
        switch (when) {
            case WHEN_NEVER: return false;
            case WHEN_DAILY: return day != lastDay;
            case WHEN_TIME_CHANGES: return moment != lastMoment;
            case WHEN_OPENED: return first || moment != lastMoment || (opened && sinceChosenMs >= OPENED_GAP_MS);
            default: return first || moment != lastMoment || (opened && sinceChosenMs >= REOPENED_AFTER_MS);
        }
    }

    /** 런처가 시작될 때마다 새 풍경을 고르는가 */
    boolean picksAtStart() { return when == WHEN_AUTO || when == WHEN_OPENED; }

    static SceneOptions load(Context context) {
        String saved = settings(context).getString(KEY, null);
        return parse(saved != null ? saved : Wallpaper.restoredSceneOptions());
    }

    boolean save(Context context) {
        boolean saved = settings(context).edit().putString(KEY, toString()).commit();
        EventLog.write("설정", "자동 배경: " + describe() + (saved ? "" : " (저장 실패)"));
        return saved;
    }

    private static SharedPreferences settings(Context context) { return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE); }
}
