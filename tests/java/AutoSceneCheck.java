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

    /** 범위마다 나올 수 있는 풍경 수. 6 은 여름 저녁 */
    private static void ranges(List<AutoScene.Scene> scenes, Random random) {
        int[] expected = {4, 16, 16, 64};
        for (int range = 0; range < expected.length; range++) {
            Set<String> seen = new HashSet<String>();
            String last = "";
            for (int i = 0; i < 3000; i++) {
                AutoScene.Scene chosen = AutoScene.choose(scenes, new SceneOptions(false, range, 0), 6, last, random);
                if (chosen.id.equals(last)) throw new AssertionError("같은 풍경이 이어짐 " + last);
                if (range == SceneOptions.RANGE_TIME && chosen.moment % 4 != 2) throw new AssertionError("시간대 " + chosen.id);
                if (range == SceneOptions.RANGE_SEASON && chosen.moment / 4 != 1) throw new AssertionError("계절 " + chosen.id);
                last = chosen.id;
                seen.add(last);
            }
            eq(expected[range], seen.size());
        }
    }

    private static void options() {
        for (String text : new String[]{"0-0-0", "1-3-4", "0-2-1"}) eq(text, SceneOptions.parse(text).toString());
        for (String broken : new String[]{null, "", "2-0-0", "0-0", "0-0-0-0", "a-b-c", "-1-0-0"}) eq("0-0-0", SceneOptions.parse(broken).toString());
        eq("1-0-0", SceneOptions.parse("1-9-9").toString());
        eq("차량 제외, 풍경 전체에서, 바꾸기 바꾸지 않음", SceneOptions.parse("1-3-4").describe());
    }

    private static boolean due(int when, boolean first, boolean opened, int moment, int lastMoment, int day, int lastDay, long minutes) {
        return new SceneOptions(false, 0, when).due(first, opened, moment, lastMoment, day, lastDay, minutes * 60000L);
    }

    private static void due() {
        for (int when = 0; when < SceneOptions.WHEN_LABELS.length; when++)      // 런처가 시작될 때 새로 고르는 방식만 시계보다 먼저 고른다
            eq(due(when, true, false, 0, 0, 1, 1, 0), new SceneOptions(false, 0, when).picksAtStart());
        final int today = 2026364, yesterday = 2026363, noon = 13, evening = 14;
        for (int when = 0; when < SceneOptions.WHEN_LABELS.length; when++) {
            eq(false, due(when, true, true, AutoScene.UNKNOWN_MOMENT, noon, today, yesterday, 999));    // 시계가 맞기 전
            eq(true, due(when, true, false, noon, -1, today, 0, 0));                                    // 처음 설치
            eq(false, due(when, false, false, noon, noon, today, today, 999));                          // 켜 둔 채 1분마다 확인
        }
        // 런처 시작, 시간대 바뀜, 5분 뒤 홈, 4시간 뒤 홈, 날짜 바뀜, 잠깐 나갔다 옴
        boolean[][] expected = {
            {true, true, false, true, false, false},
            {true, true, true, true, false, false},
            {false, true, false, false, false, false},
            {false, false, false, false, true, false},
            {false, false, false, false, false, false}};
        for (int when = 0; when < expected.length; when++) {
            boolean[] actual = {
                due(when, true, false, noon, noon, today, today, 0), due(when, false, false, evening, noon, today, today, 1),
                due(when, false, true, noon, noon, today, today, 5), due(when, false, true, noon, noon, today, today, 240),
                due(when, false, false, noon, noon, today, yesterday, 1), due(when, false, true, noon, noon, today, today, 0)};
            for (int i = 0; i < actual.length; i++)
                if (actual[i] != expected[when][i]) throw new AssertionError(SceneOptions.WHEN_LABELS[when] + " " + i);
            checks += actual.length;
        }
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
        SceneOptions basic = SceneOptions.parse("");
        for (int moment = 0; moment < 16; moment++) {
            Set<String> seen = new HashSet<String>();
            String last = "";
            for (int i = 0; i < 200; i++) {
                AutoScene.Scene chosen = AutoScene.choose(scenes, basic, moment, last, random);
                if (chosen.moment != moment || chosen.id.equals(last)) throw new AssertionError(moment + " " + last + " → " + chosen.id);
                last = chosen.id;
                seen.add(last);
            }
            eq(4, seen.size());
        }
        eq(true, AutoScene.choose(scenes, basic, AutoScene.UNKNOWN_MOMENT, "", random) != null);
        eq(false, AutoScene.choose(scenes, basic, AutoScene.UNKNOWN_MOMENT, "9_2", random).id.equals("9_2"));
        eq("3_1", AutoScene.choose(scenes.subList(12, 13), basic, 3, "3_1", random).id);
        eq("9_2", AutoScene.find(scenes, "9_2").id);
        eq(true, AutoScene.find(scenes, "없음") == null);
        ranges(scenes, random);
        options();
        due();

        float[] dark = AutoScene.gains(new float[]{1.7f, 1.7f, 1.5f}, 0.5f), white = AutoScene.gains(new float[]{1.7f, 1.7f, 1.5f}, 0.9f);
        eq(1.7f, dark[0]);
        eq(true, white[0] * 0.9f <= 0.951f && white[0] >= 1.0f && Math.abs(white[2] / white[0] - 1.5f / 1.7f) < 0.001f);
        eq(1.0f, AutoScene.gains(new float[]{1, 1, 1}, 0.8f)[0]);
        System.out.println(checks + " auto scene checks passed");
    }
}
