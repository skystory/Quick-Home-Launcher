package io.github.skystory.quickhomelauncher;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** 계절·시간대 구분, 무작위 고르기, 밝기 제한. 이미지가 모두 있는지는 tools/package_release.py 가 확인한다. */
public final class AutoSceneCheck {
    private static int checks;
    private static void eq(Object expected, Object value) {
        if (!expected.equals(value)) throw new AssertionError("기대 " + expected + " / 실제 " + value);
        checks++;
    }
    private static int moment(int year, int month, int hour, int minute) {
        return AutoScene.moment(new GregorianCalendar(year, month - 1, 15, hour, minute));
    }

    public static void main(String[] args) {
        int[] seasons = {3, 3, 0, 0, 0, 1, 1, 1, 2, 2, 2, 3};
        for (int month = 1; month <= 12; month++) eq(seasons[month - 1], AutoScene.season(month));
        int[][] times = {{0, 3}, {5, 3}, {6, 0}, {10, 0}, {11, 1}, {16, 1}, {17, 2}, {19, 2}, {20, 3}, {23, 3}};
        for (int[] row : times) eq(row[1], AutoScene.time(row[0]));
        eq(12, moment(2026, 12, 6, 0));
        eq(15, moment(2027, 1, 5, 59));
        eq(0, moment(2027, 3, 10, 59));
        eq(6, moment(2027, 8, 19, 59));
        eq(AutoScene.UNKNOWN_MOMENT, moment(2015, 1, 0, 0));

        List<AutoScene.Scene> scenes = new ArrayList<AutoScene.Scene>();
        for (int moment = 0; moment < 16; moment++) for (int i = 1; i <= 4; i++)
            scenes.add(new AutoScene.Scene(moment + "_" + i, "", "a", moment, new float[]{1, 1, 1}));
        Random random = new Random(7);
        for (int moment = 0; moment < 16; moment++) {
            Set<String> seen = new HashSet<String>();
            String last = "";
            for (int i = 0; i < 200; i++) {
                AutoScene.Scene chosen = AutoScene.choose(scenes, moment, last, random);
                if (chosen.moment != moment || chosen.id.equals(last)) throw new AssertionError(moment + " " + last + " → " + chosen.id);
                last = chosen.id;
                seen.add(last);
            }
            eq(4, seen.size());
        }
        eq("9_2", AutoScene.choose(scenes, AutoScene.UNKNOWN_MOMENT, "9_2", random).id);
        eq(true, AutoScene.choose(scenes, AutoScene.UNKNOWN_MOMENT, "", random) != null);
        eq("3_1", AutoScene.choose(scenes.subList(12, 13), 3, "3_1", random).id);

        float[] dark = AutoScene.gains(new float[]{1.7f, 1.7f, 1.5f}, 0.5f), white = AutoScene.gains(new float[]{1.7f, 1.7f, 1.5f}, 0.9f);
        eq(1.7f, dark[0]);
        eq(true, white[0] * 0.9f <= 0.951f && white[0] >= 1.0f && Math.abs(white[2] / white[0] - 1.5f / 1.7f) < 0.001f);
        eq(1.0f, AutoScene.gains(new float[]{1, 1, 1}, 0.8f)[0]);
        System.out.println(checks + " auto scene checks passed");
    }
}
