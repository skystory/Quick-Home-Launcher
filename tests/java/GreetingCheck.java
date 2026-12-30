package io.github.skystory.quickhomelauncher;

import java.util.Arrays;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.Set;

/** 인사말이 날짜·시간대·날씨에 맞는 묶음에서 나오는지 본다. */
public final class GreetingCheck {
    private static final int LONGEST = 18;
    private static int checks;

    private static void check(boolean passed, String what) {
        if (!passed) throw new AssertionError(what);
        checks++;
    }
    private static void eq(String expected, String value) { check(expected.equals(value), "expected " + expected + ", got " + value); }
    private static Calendar at(int year, int month, int day, int hour) { return new GregorianCalendar(year, month - 1, day, hour, 0); }
    private static void from(String[] choices, String value) { check(Arrays.asList(choices).contains(value), value + " 은(는) 다른 묶음의 문구"); }

    public static void main(String[] args) {
        int[] hours = {0, 4, 5, 11, 12, 17, 18, 21, 22, 23}, periods = {0, 0, 1, 1, 2, 2, 3, 3, 0, 0};
        for (int i = 0; i < hours.length; i++) check(Greeting.period(hours[i]) == periods[i], hours[i] + "시의 시간대");

        // 2026-12-30(수, 364일째): 밤은 시간대, 아침은 요일, 오후는 계절, 저녁은 날씨 차례
        from(Greeting.TIME[Greeting.NIGHT], Greeting.text(at(2026, 12, 30, 22), "맑음", -3));
        eq("수요일, 한 주의 가운데예요", Greeting.text(at(2026, 12, 30, 8), "맑음", -3));
        from(Greeting.SEASON_DAY[3], Greeting.text(at(2026, 12, 30, 13), "맑음", -3));
        from(Greeting.CLEAR_DAY, Greeting.text(at(2026, 12, 30, 19), "맑음", -3));
        from(Greeting.CLOUDY, Greeting.text(at(2026, 12, 30, 19), "흐림", -3));
        from(Greeting.CHILL, Greeting.text(at(2026, 12, 30, 19), "맑음", -10));
        from(Greeting.TIME[Greeting.EVENING], Greeting.text(at(2026, 12, 30, 19), "", Double.NaN));
        from(Greeting.TIME[Greeting.EVENING], Greeting.text(at(2026, 12, 30, 19), "구름 조금", 5));

        // 비·눈·안개는 차례와 상관없이 먼저 나온다. 예보("가능")는 지금 날씨가 아니다
        String[] conditions = {"비", "소나기", "drizzle", "눈", "진눈깨비", "안개"};
        String[][] cautions = {Greeting.RAIN, Greeting.RAIN, Greeting.RAIN, Greeting.SNOW, Greeting.SLEET, Greeting.FOG};
        for (int i = 0; i < conditions.length; i++)
            for (int hour = 0; hour < 24; hour += 6) from(cautions[i], Greeting.text(at(2026, 7, 1, hour), conditions[i], 32));
        check(!Arrays.asList(Greeting.SNOW).contains(Greeting.text(at(2026, 12, 30, 19), "Chance of snow", -2)), "예보를 눈으로 봄");

        // 시계가 맞기 전(2015년)에는 요일·계절을 쓰지 않는다. 비는 시계와 상관없다
        for (int day = 1; day <= 8; day++) from(Greeting.TIME[Greeting.MORNING], Greeting.text(at(2015, 1, day, 9), "맑음", 20));
        from(Greeting.RAIN, Greeting.text(at(2015, 1, 1, 9), "비", 20));

        // 2년 동안 하루 네 주제가 모두 나오고, 같은 시간대에는 문구가 그대로이고, 모든 문구가 한 번은 나온다
        Set<String> shown = new HashSet<String>();
        String[] skies = {"맑음", "흐림", "비", "눈", "진눈깨비", "안개", ""};
        double[] temperatures = {33, 12, -12, Double.NaN};
        for (Calendar date = at(2027, 1, 1, 0); date.get(Calendar.YEAR) < 2029; date.add(Calendar.DAY_OF_YEAR, 1)) {
            int dayOfYear = date.get(Calendar.DAY_OF_YEAR);
            Set<Integer> topics = new HashSet<Integer>();
            for (int period = 0; period < 4; period++) topics.add(Greeting.topic(dayOfYear, period));
            check(topics.size() == Greeting.TOPICS, "하루의 주제");
            int[][] samePeriods = {{5, 11}, {12, 17}, {18, 21}, {22, 23}, {0, 4}};
            for (int[] range : samePeriods) for (String sky : skies) for (double temperature : temperatures) {
                Calendar first = (Calendar) date.clone(), last = (Calendar) date.clone();
                first.set(Calendar.HOUR_OF_DAY, range[0]); last.set(Calendar.HOUR_OF_DAY, range[1]); last.set(Calendar.MINUTE, 59);
                String text = Greeting.text(first, sky, temperature);
                check(text.equals(Greeting.text(last, sky, temperature)), "같은 시간대에 문구가 바뀜");
                shown.add(text);
            }
        }
        int written = 0;
        String[][][] groups = {Greeting.TIME, Greeting.WEEKDAY, Greeting.SEASON_DAY, Greeting.SEASON_NIGHT, {Greeting.RAIN, Greeting.SNOW,
                Greeting.SLEET, Greeting.FOG, Greeting.HEAT, Greeting.CHILL, Greeting.CLEAR_DAY, Greeting.CLEAR_NIGHT, Greeting.CLOUDY}};
        for (String[][] group : groups) for (String[] choices : group) for (String text : choices) {
            written++;
            check(shown.contains(text), "나오지 않는 문구: " + text);
            check(text.length() <= LONGEST, "긴 문구: " + text);
        }
        System.out.println(checks + " greeting checks passed (" + written + " lines)");
    }
}
