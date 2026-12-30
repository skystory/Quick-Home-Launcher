package io.github.skystory.quickhomelauncher;

import java.util.Calendar;

/**
 * 프로필 이름 위에 나오는 인사말.
 * 비·눈·안개일 때는 안전 운전 문구를 먼저 보여 준다. 그 밖에는 시간대·요일·계절·날씨 문구가 돌아가며 나온다.
 * 같은 날 같은 시간대에는 날씨가 바뀌지 않는 한 같은 문구다. 문구는 이름 칸에 한 줄로 들어가게 18자까지 쓴다.
 */
final class Greeting {
    static final int NIGHT = 0, MORNING = 1, AFTERNOON = 2, EVENING = 3;
    static final int BY_TIME = 0, BY_WEEKDAY = 1, BY_SEASON = 2, BY_WEATHER = 3, TOPICS = 4;
    private static final double HOT = 30, COLD = -10;    // Briefing.message 의 "더워요"·"많이 추워요"와 같은 기준

    /** [시간대] */
    static final String[][] TIME = {
        {"편안한 밤 되세요", "반가워요, 깊은 밤이네요", "편안한 밤길 되세요", "오늘도 수고하셨어요"},
        {"좋은 아침입니다", "기분 좋은 출발 되세요", "반가워요, 좋은 아침이에요", "가뿐하게 하루를 열어요"},
        {"좋은 오후입니다", "오늘도 반가워요", "기분 좋은 드라이브 되세요", "여유로운 오후 보내세요"},
        {"좋은 저녁입니다", "편안한 저녁 드라이브 되세요", "오늘 하루 어땠나요?", "여유로운 저녁 보내세요"}
    };

    /** [일요일부터 토요일][아침, 오후, 저녁]. 밤에는 자정에 요일이 바뀌므로 쓰지 않는다. */
    static final String[][] WEEKDAY = {
        {"느긋한 일요일 아침이에요", "여유로운 일요일 보내세요", "일요일 저녁, 편히 쉬세요"},
        {"월요일, 힘차게 출발해요", "월요일 오후도 힘내세요", "월요일 고생 많으셨어요"},
        {"화요일, 오늘도 힘내세요", "활기찬 화요일 오후예요", "화요일도 수고하셨어요"},
        {"수요일, 한 주의 가운데예요", "이번 주도 절반 왔어요", "수요일 저녁도 편안하게"},
        {"목요일, 조금만 더 힘내요", "주말이 가까워지고 있어요", "목요일도 수고하셨어요"},
        {"기다리던 금요일이에요", "금요일 오후, 조금만 더요", "즐거운 금요일 저녁이에요"},
        {"즐거운 토요일 아침이에요", "신나는 토요일 보내세요", "즐거운 토요일 저녁이에요"}
    };

    /** [봄, 여름, 가을, 겨울] 아침부터 저녁까지 */
    static final String[][] SEASON_DAY = {
        {"따뜻한 봄날 보내세요", "봄바람이 반가운 계절이에요", "봄기운 가득한 하루 되세요", "꽃길 같은 하루 되세요"},
        {"시원한 여름 보내세요", "싱그러운 여름날이에요", "활기찬 여름날 되세요", "물 한 잔 챙겨 드세요"},
        {"선선한 가을날 보내세요", "가을빛 가득한 하루 되세요", "단풍길 드라이브 어떠세요?", "마음까지 넉넉한 가을이에요"},
        {"따뜻한 겨울날 보내세요", "따뜻하게 입고 나오셨나요?", "따뜻한 차 한 잔 어떠세요?", "포근한 하루 되세요"}
    };

    /** [봄, 여름, 가을, 겨울] 밤 */
    static final String[][] SEASON_NIGHT = {
        {"포근한 봄밤 되세요", "봄밤 드라이브 어떠세요?"},
        {"시원한 여름밤 되세요", "여름밤 드라이브 즐기세요"},
        {"고즈넉한 가을밤 되세요", "가을밤, 편안히 쉬세요"},
        {"포근한 겨울밤 되세요", "추운 밤, 따뜻하게 쉬세요"}
    };

    static final String[]
        RAIN = {"빗길이니 천천히 가세요", "비 오는 날, 안전 운전하세요", "우산 챙기셨나요?", "차간 거리를 넉넉히 두세요"},
        SNOW = {"눈길이니 천천히 가세요", "눈 오는 날, 안전 운전하세요", "길이 미끄러울 수 있어요", "브레이크는 미리, 부드럽게"},
        SLEET = {"길이 미끄러울 수 있어요", "눈비 오는 길, 천천히 가세요"},
        FOG = {"안개 낀 길, 천천히 가세요", "안개엔 전조등을 켜 주세요"},
        HEAT = {"더운 날, 물 자주 드세요", "무더위에 건강 챙기세요"},
        CHILL = {"많이 추워요, 따뜻하게 입으세요", "강추위에 건강 챙기세요"},
        CLEAR_DAY = {"맑은 하늘이 반겨 주네요", "드라이브하기 좋은 날씨예요", "맑은 날, 좋은 하루 되세요"},
        CLEAR_NIGHT = {"별이 보일 듯 맑은 밤이에요", "맑은 밤하늘이 예뻐요"},
        CLOUDY = {"흐린 날도 기분은 맑게", "구름 낀 날, 마음은 환하게"};

    /** 22시 밤, 5시 아침, 12시 오후, 18시 저녁 */
    static int period(int hour) {
        return hour < 5 || hour >= 22 ? NIGHT : hour < 12 ? MORNING : hour < 18 ? AFTERNOON : EVENING;
    }

    /** 오늘 이 시간대의 주제. 시간대마다 하루씩 어긋나 하루에 네 주제가 모두 나온다. */
    static int topic(int dayOfYear, int period) { return (dayOfYear + period) % TOPICS; }

    /** condition 이 비었거나 celsius 가 NaN 이면 날씨를 모르는 것으로 본다. */
    static String text(Calendar now, String condition, double celsius) {
        int dayOfYear = now.get(Calendar.DAY_OF_YEAR);
        int period = period(now.get(Calendar.HOUR_OF_DAY));
        Briefing.Sky sky = Briefing.sky(condition);

        String[] caution = caution(sky);
        if (caution != null) return pick(caution, dayOfYear + period);
        if (!AutoScene.clockReady(now)) return pick(TIME[period], dayOfYear);

        int topic = topic(dayOfYear, period);
        int turn = dayOfYear / TOPICS;    // 같은 주제는 나흘마다 돌아오므로 그때마다 다음 문구로 넘어간다
        switch (topic) {
            case BY_WEEKDAY:
                if (period != NIGHT) return WEEKDAY[now.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY][period - MORNING];
                break;
            case BY_SEASON:
                int season = AutoScene.season(now.get(Calendar.MONTH) + 1);
                return pick(period == NIGHT ? SEASON_NIGHT[season] : SEASON_DAY[season], turn);
            case BY_WEATHER:
                String[] weather = weather(sky, celsius, period);
                if (weather != null) return pick(weather, turn);
                break;
            default:
                break;
        }
        return pick(TIME[period], turn + topic);
    }

    /** 운전에 바로 영향을 주는 날씨. 없으면 null */
    private static String[] caution(Briefing.Sky sky) {
        switch (sky) {
            case RAIN: case SHOWER: case DRIZZLE: return RAIN;
            case SNOW: return SNOW;
            case SLEET: return SLEET;
            case FOG: return FOG;
            default: return null;
        }
    }

    /** 더위와 추위를 하늘 상태보다 먼저 본다. 어울리는 문구가 없으면 null */
    private static String[] weather(Briefing.Sky sky, double celsius, int period) {
        if (Math.round(celsius) >= HOT) return HEAT;
        if (Math.round(celsius) <= COLD) return CHILL;    // NaN 은 0으로 반올림되어 둘 다 아니다
        switch (sky) {
            case CLEAR: return period == NIGHT ? CLEAR_NIGHT : CLEAR_DAY;
            case MOSTLY_CLOUDY: case OVERCAST: return CLOUDY;
            default: return null;
        }
    }

    private static String pick(String[] choices, int turn) { return choices[turn % choices.length]; }

    private Greeting() {}
}
