package io.github.skystory.quickhomelauncher;

import java.io.IOException;
import java.util.*;

/** "부팅 빠르게" 판정 검사. 차에 시키는 일은 흉내 낸다. */
final class BootBoostCheck {
    private static int checks;
    private static void check(boolean ok, String name) { checks++; if (!ok) throw new AssertionError(name); }

    private static final String WEATHER = "com.hkmc.telematics.Weather/.Boot", SPORTS = "com.hkmc.telematics.Sports/.Boot",
            NAVI = "com.mnsoft.navi/.Boot", BLUETOOTH = "com.android.bluetooth/.Boot", BT_SETTINGS = "com.android.btsettings/.Starter";

    private static final class FakeCar implements BootBoostRoot.Device {
        long now = 10000, systemReadyAt = 12000, bootDoneAt = 20000, bluetoothAt = 21000, settingsAppAt = Long.MAX_VALUE, cutAt = Long.MAX_VALUE;
        int power = 0;
        boolean queryFails;
        String refuses = "";
        final Map<String, List<String>> files = new HashMap<>();
        final Map<String, Integer> states = new LinkedHashMap<>();
        final List<String> events = new ArrayList<>();
        FakeCar() {
            for (String receiver : new String[]{NAVI, WEATHER, BLUETOOTH, BT_SETTINGS, SPORTS}) states.put(receiver, 0);
            for (String receiver : BootBoostRoot.QUIET_RECEIVERS) states.put(receiver, 0);
        }
        /** bluetooth, slow=패키지 */
        FakeCar config(String... lines) {
            List<String> settings = new ArrayList<>(Arrays.asList("# 주석", "default-home=1")), apps = new ArrayList<>();
            for (String line : lines) if (line.startsWith("slow=")) apps.add(line.substring(5) + "|30|1");
            settings.add("boot-bluetooth=" + (Arrays.asList(lines).contains("bluetooth") ? 1 : 0));
            settings.add("boot-slow=" + (apps.isEmpty() ? 0 : 1));
            files.put(BootBoostRoot.SETTINGS, settings);
            files.put(BootBoostRoot.APPS, apps);
            return this;
        }
        FakeCar quiet(String value) { now = 100000; files.put(BootBoostRoot.SETTINGS, Arrays.asList("boot-quiet=" + value)); return this; }
        /** 전원이 꺼졌다 켜진 다음 부팅. /dev 는 비워지고 저장된 상태는 남는다 */
        void reboot() { now = 10000; cutAt = Long.MAX_VALUE; events.clear(); files.remove(BootBoostRoot.BOOT_MARK); files.remove(BootBoostRoot.DRIVER_MARK); }
        public long sinceBootMs() { return now; }
        public void pause(long ms) throws InterruptedException { now += ms; if (now >= cutAt) throw new InterruptedException("전원 끊김"); }
        public boolean bootCompleted() { return now >= bootDoneAt; }
        public int power() { return power; }
        public boolean bluetoothOn() { return now >= bluetoothAt; }
        public boolean running(String name) { return name.equals(BootBoostRoot.SYSTEM_READY_APP) ? now >= systemReadyAt : now >= settingsAppAt; }
        public boolean exists(String path) { return files.containsKey(path); }
        public List<String> lines(String path) { List<String> found = files.get(path); return found == null ? new ArrayList<String>() : new ArrayList<>(found); }
        public void write(String path, List<String> lines) { files.put(path, new ArrayList<>(lines)); }
        public void delete(String path) { files.remove(path); }
        public List<String> bootReceivers() throws Exception {
            if (queryFails) throw new IOException("query");
            List<String> on = new ArrayList<>();
            for (Map.Entry<String, Integer> state : states.entrySet())
                if (!state.getKey().endsWith("SearchReceiver") && !BootBoostRoot.isDisabled(state.getValue())) on.add(state.getKey());
            return on;
        }
        public void sendBootCompleted(String receiver, boolean first) throws Exception {
            if (receiver.startsWith(refuses) && !refuses.isEmpty()) throw new IOException("refused");
            check(!Integer.valueOf(2).equals(states.get(receiver)), "꺼진 수신부에 보내지 않음 " + receiver);
            events.add((first ? "앞줄 " : "보냄 ") + BootBoostRoot.packageOf(receiver) + "@" + now / 1000);
        }
        public int receiverState(String receiver) { Integer state = states.get(receiver); return state == null ? -1 : state; }
        public void setReceiverState(String receiver, int state) throws Exception {
            if (receiver.startsWith(refuses) && !refuses.isEmpty()) throw new IOException("refused");
            check(now >= systemReadyAt, "시스템이 준비되기 전에는 바꾸지 않음");
            states.put(receiver, state);
            events.add((state == 2 ? "끔 " : "켬 ") + BootBoostRoot.packageOf(receiver) + "@" + now / 1000);
        }
        boolean allRestored() { for (int state : states.values()) if (state != 0) return false; return true; }
    }

    public static void main(String[] args) throws Exception {
        bluetooth();
        slow();
        quiet();
        serviceLog();
        apps();
        check(BootBoost.result("WARNING: linker\nresult=done 준비됨\n").equals("done 준비됨"), "출력에서 결과만");
        check(BootBoost.result("").startsWith("fail"), "응답 없음은 실패");
        System.out.println(checks + " boot boost checks passed");
    }

    private static String bootResult(FakeCar car) { return car.lines(BootBoostRoot.BOOT_RESULT).toString(); }

    private static void bluetooth() throws Exception {
        FakeCar car = new FakeCar().config("bluetooth");
        check(BootBoostRoot.run("boot", car).startsWith("done"), "부팅");
        check(car.events.size() == 2 && car.events.get(0).startsWith("앞줄 com.android.bluetooth@21") && car.events.get(1).startsWith("앞줄 com.android.btsettings@21"), "블루투스 앱에만 앞줄로 " + car.events);
        check(car.allRestored(), "다른 앱은 건드리지 않음");
        check(BootBoostRoot.run("boot", car).startsWith("skip") && car.events.size() == 2, "한 부팅에 한 번");

        car = new FakeCar().config("bluetooth"); car.now = 41000;
        check(BootBoostRoot.run("boot", car).startsWith("skip") && car.events.isEmpty(), "늦게 불리면 하지 않음");
        car = new FakeCar().config("bluetooth"); car.bluetoothAt = Long.MAX_VALUE;
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && bootResult(car).contains("블루투스가 켜지기를") && car.now < 47000, "블루투스가 안 켜짐");
        car = new FakeCar().config("bluetooth"); car.power = 255;
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && bootResult(car).contains("시동"), "시동 꺼짐");
        car = new FakeCar().config("bluetooth"); car.power = -1;
        BootBoostRoot.run("boot", car);
        check(car.events.size() == 2, "전원값을 모르면 보냄");
        car = new FakeCar().config("bluetooth"); car.settingsAppAt = 15000;
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && bootResult(car).contains("이미"), "순정이 먼저");
        car = new FakeCar().config("bluetooth"); car.queryFails = true;
        BootBoostRoot.run("boot", car);
        check(car.events.toString().contains("com.android.btsettings") && car.events.size() == 1, "못 물어보면 알려진 이름");
        car = new FakeCar().config("bluetooth"); car.refuses = "com.android.bluetooth";
        BootBoostRoot.run("boot", car);
        check(car.events.size() == 1 && bootResult(car).contains("실패"), "하나가 거절돼도 나머지는 보냄");

        car = new FakeCar().config("bluetooth");
        car.files.put(BootBoostRoot.DRIVER_APP, Arrays.asList("[nemesis]")); car.files.put(BootBoostRoot.DRIVER_SETTINGS, Arrays.asList("bt-early=1"));
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && bootResult(car).contains("드라이버"), "드라이버의 같은 기능이 켜져 있으면 맡김");
        car = new FakeCar().config("bluetooth");
        car.files.put(BootBoostRoot.DRIVER_APP, Arrays.asList("[nemesis]")); car.files.put(BootBoostRoot.DRIVER_SETTINGS, Arrays.asList("bt-early=0"));
        BootBoostRoot.run("boot", car);
        check(car.events.size() == 2, "드라이버 쪽이 꺼져 있으면 보냄");
    }

    private static void slow() throws Exception {
        FakeCar car = new FakeCar().config("slow=com.hkmc.telematics.Weather", "slow=com.hkmc.telematics.Sports");
        BootBoostRoot.run("boot", car);
        check(car.events.toString().equals("[끔 com.hkmc.telematics.Weather@12, 끔 com.hkmc.telematics.Sports@12, 켬 com.hkmc.telematics.Weather@90, 보냄 com.hkmc.telematics.Weather@90, "
                + "켬 com.hkmc.telematics.Sports@92, 보냄 com.hkmc.telematics.Sports@92]"), "알림 전에 끄고 90초 뒤 하나씩 " + car.events);
        check(car.allRestored() && !car.exists(BootBoostRoot.SLOW_RECORD), "모두 되돌림");
        car.now = 180000;
        check(BootBoostRoot.run("report", car).contains("깨움"), "결과 알림");

        car = new FakeCar().config("slow=com.hkmc.telematics.Weather"); car.bootDoneAt = 11000;
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && bootResult(car).contains("이미 부팅 알림"), "늦었으면 건드리지 않음");
        car = new FakeCar().config("slow=com.hkmc.telematics.Weather"); car.systemReadyAt = Long.MAX_VALUE; car.bootDoneAt = Long.MAX_VALUE;
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty() && car.allRestored(), "시스템이 준비되지 않으면 하지 않음");
        car = new FakeCar().config("slow=com.none");
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty(), "없는 앱");
        car = new FakeCar().config("slow=com.hkmc.telematics.Weather"); car.states.put(WEATHER, 1);
        BootBoostRoot.run("boot", car);
        check(car.states.get(WEATHER) == 1, "켜짐으로 정해져 있던 것은 켜짐으로 되돌림");
        car = new FakeCar().config("slow=com.hkmc.telematics.Weather"); car.states.put(WEATHER, 2);
        BootBoostRoot.run("boot", car);
        check(car.states.get(WEATHER) == 2 && car.events.isEmpty(), "원래 꺼져 있던 것은 건드리지 않음");
        car = new FakeCar().config("slow=com.hkmc.telematics.Weather", "slow=com.hkmc.telematics.Sports"); car.refuses = "com.hkmc.telematics.Weather";
        BootBoostRoot.run("boot", car);
        check(car.allRestored() && car.events.toString().contains("보냄 com.hkmc.telematics.Sports"), "하나가 거절돼도 나머지는 되돌림");
        check(!car.events.toString().contains("보냄 com.hkmc.telematics.Weather"), "끄지 못한 앱에는 다시 보내지 않음");

        car = new FakeCar().config("slow=com.hkmc.telematics.Weather"); car.cutAt = 50000;
        try { BootBoostRoot.run("boot", car); check(false, "전원 끊김"); } catch (InterruptedException cut) { /* 예상한 중단 */ }
        check(car.states.get(WEATHER) == 2 && car.exists(BootBoostRoot.SLOW_RECORD), "꺼 둔 채 전원이 끊김");
        car.files.remove(BootBoostRoot.SETTINGS);
        car.reboot();
        BootBoostRoot.run("boot", car);
        check(car.allRestored() && car.events.toString().contains("보냄 com.hkmc.telematics.Weather@90"), "다음 부팅에 설정이 꺼져 있어도 되돌림 " + car.events);

        car = new FakeCar().config("slow=com.hkmc.telematics.Weather");
        car.files.put(BootBoostRoot.APPS_BEFORE_UPDATE, car.files.remove(BootBoostRoot.APPS));
        BootBoostRoot.run("boot", car);
        check(car.events.toString().contains("보냄 com.hkmc.telematics.Weather@90"), "업데이트 직후에는 옮겨 둔 목록을 씀");
        car = new FakeCar().config("slow=com.hkmc.telematics.Weather");
        car.files.put(BootBoostRoot.SETTINGS, Arrays.asList("boot-slow=0"));
        BootBoostRoot.run("boot", car);
        check(car.events.isEmpty(), "목록이 있어도 꺼져 있으면 하지 않음");

        car = new FakeCar(); car.now = 200000; car.states.put(WEATHER, 2); car.files.put(BootBoostRoot.SLOW_RECORD, Arrays.asList(WEATHER + "=0", "망가진 줄"));
        check(BootBoostRoot.run("report", car).contains("남은 앱") && car.allRestored() && !car.exists(BootBoostRoot.SLOW_RECORD), "서비스가 죽었으면 확인할 때 되돌림");
        car.now = 200000;
        check(BootBoostRoot.run("report", car).startsWith("fail"), "결과가 없으면 알림");
    }

    /** 서비스 로그(boot-boost.log) 한 줄에 언제, 무엇이 됐는지 남는지 */
    private static void serviceLog() throws Exception {
        FakeCar car = new FakeCar().config("bluetooth", "slow=com.hkmc.telematics.Weather");
        car.files.get(BootBoostRoot.SETTINGS).add("boot-quiet=settings,soundsettings");
        car.states.put(BootBoostRoot.QUIET_RECEIVERS[1], 2);
        String log = BootBoostRoot.run("boot", car);
        check(log.startsWith("done ") && !log.contains("\n"), "result=done 형식과 한 줄 " + log);
        check(log.contains("블루투스 먼저 깨우기: done 부팅 뒤 ") && log.contains("덜 급한 앱 천천히 시작: done 부팅 뒤 "), "한 일과 때 " + log);
        check(log.contains("깨움: com.hkmc.telematics.Weather") && log.contains("쉬게 하기: fail 고른 앱 2개 가운데 1개"), "깨운 앱과 쉬는 앱 " + log);
        check(!bootResult(car).contains("쉬게 하기"), "설정 화면에 옮기는 결과는 그대로");

        log = BootBoostRoot.run("boot", new FakeCar().config("bluetooth"));
        check(log.contains("천천히 시작: 끔") && log.contains("쉬게 하기: 끔"), "끈 항목도 적음 " + log);
        FakeCar nothingChosen = new FakeCar();
        nothingChosen.files.put(BootBoostRoot.SETTINGS, Arrays.asList("boot-slow=1"));
        log = BootBoostRoot.run("boot", nothingChosen);
        check(log.contains("천천히 시작: skip 고른 앱이 없음") && !log.contains("천천히 시작: 끔"), "켰지만 고른 앱이 없음 " + log);
        check(BootBoostRoot.run("report", nothingChosen).startsWith("done"), "고른 앱이 없는 것은 실패가 아님");
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Seoul"));
        check(BootBoostRoot.logTime(92440, 1420038003000L).equals("부팅 뒤 92.4초, 시계 2015-01-01 00:00:03, "), "지난 시간이 앞 " + BootBoostRoot.logTime(92440, 1420038003000L));
    }

    private static void quiet() throws Exception {
        String all = "settingscommon,settings,soundsettings,buttonsettings,generalsettings";
        String common = BootBoostRoot.QUIET_RECEIVERS[0], settings = BootBoostRoot.QUIET_RECEIVERS[1], sound = BootBoostRoot.QUIET_RECEIVERS[2];
        for (String receiver : BootBoostRoot.QUIET_RECEIVERS) check(all.contains(BootBoostRoot.quietName(receiver)), "설정의 선택 값 " + receiver);

        FakeCar car = new FakeCar().quiet("soundsettings");
        check(BootBoostRoot.run("quiet", car).equals("done 1개를 쉬게 하고 0개를 되돌림"), "고른 것만");
        check(car.states.get(sound) == 2 && car.states.get(settings) == 0 && car.lines(BootBoostRoot.QUIET_RECORD).equals(Arrays.asList(sound)), "끈 것만 적음");
        car.quiet("settings,buttonsettings");
        check(BootBoostRoot.run("quiet", car).equals("done 2개를 쉬게 하고 1개를 되돌림"), "고른 것이 바뀜");
        check(car.states.get(sound) == 0 && car.states.get(settings) == 2 && car.lines(BootBoostRoot.QUIET_RECORD).size() == 2, "바뀐 것만 손댐");
        check(BootBoostRoot.run("quiet", car).equals("done 0개를 쉬게 하고 0개를 되돌림(이미 쉬던 앱 2개)") && car.lines(BootBoostRoot.QUIET_RECORD).size() == 2, "다시 해도 기록 유지");
        car.quiet("");
        check(BootBoostRoot.run("quiet", car).startsWith("done 0개를 쉬게 하고 2개") && car.allRestored() && !car.exists(BootBoostRoot.QUIET_RECORD), "모두 끔");

        car = new FakeCar().quiet(all); car.states.remove(common); car.states.put(settings, 3);
        check(BootBoostRoot.run("quiet", car).startsWith("done 3개"), "없는 앱과 원래 꺼진 앱은 건너뜀");
        check(!car.lines(BootBoostRoot.QUIET_RECORD).contains(settings), "원래 꺼진 것은 적지 않음");
        car.quiet(""); BootBoostRoot.run("quiet", car);
        check(car.states.get(settings) == 3 && car.states.get(sound) == 0, "우리가 끈 것만 되돌림");

        car = new FakeCar().quiet(all); car.refuses = "com.android.settings/";
        check(BootBoostRoot.run("quiet", car).startsWith("fail 4개"), "일부 실패");
        car.quiet(""); car.refuses = "com.android.soundsettings/";
        check(BootBoostRoot.run("quiet", car).startsWith("fail") && car.lines(BootBoostRoot.QUIET_RECORD).equals(Arrays.asList(sound)), "되돌리지 못한 것은 기록에 남김");
        car.refuses = "";
        car.quiet(all); car.states.put(WEATHER, 2); car.files.put(BootBoostRoot.SLOW_RECORD, Arrays.asList(WEATHER + "=0"));
        check(BootBoostRoot.run("restore", car).startsWith("done") && car.allRestored() && !car.exists(BootBoostRoot.SLOW_RECORD), "제거할 때는 설정과 상관없이 모두 되돌림");
        car = new FakeCar().quiet(""); car.files.put(BootBoostRoot.QUIET_RECORD, Arrays.asList("com.evil/.Receiver", "쓰레기")); car.states.put("com.evil/.Receiver", 2);
        BootBoostRoot.run("quiet", car);
        check(car.states.get("com.evil/.Receiver") == 2, "모르는 이름은 건드리지 않음");
    }

    private static Set<String> set(String... names) { return new TreeSet<>(Arrays.asList(names)); }

    private static void apps() {
        for (String name : new String[]{"com.hkmc.system.app.rearcamera", "com.daudio.app.dvrs", "com.android.phone", "com.android.bluetooth", "com.android.btsettings", "com.hkmc.bluetooth",
                "org.egmp.bluetoothpan", "com.google.android.projection.sink", "com.daudio.app.phoneprojection", "com.daudio.app.dipo", "com.tcc.iap2server", "com.hkmc.telematics.service.apps.climate",
                "com.hkmc.daudio.app.hev2", "com.mnsoft.navi", "com.mnsoft.navipopupservice", "com.android.vehiclesettings", "com.hkmc.telematics.service", "com.hkmc.telematics.common.db",
                "com.hkmc.telematics.apps.valetMode", "com.hkmc.wifisettings", "com.hkmc.system.app.DMClient", "com.android.systemui", "com.nemesis.manager", "kr.danpung.manager",
                "io.github.skystory.safedrivecarsender", "com.mobis.voicehandler", "com.mobis.tdmbtpegservice", "com.daudio.av.app.btaudio.ui", "android", "com.android.incallui", "com.android.providers.media"})
            check(BootApps.isProtected(name) && !BootApps.isCasual(name), "늦추지 않음 " + name);
        for (String name : new String[]{"com.hkmc.telematics.Weather", "com.hkmc.telematics.Sports", "com.daudio.app.voicememo", "com.daudio.app.musicstreaming", "com.hkmc.av.app.naturesound", "com.daudio.av.app.usbvideo"})
            check(BootApps.isCasual(name), "알아서 늦춤 " + name);
        for (String name : new String[]{"com.Kakaoi", "com.android.themesettings", "com.android.soundsettings", "com.hkmc.av.app.radioge", "com.daudio.av.app.usbmusic", "com.hkmc.av.app.mediagate"})
            check(!BootApps.isProtected(name) && !BootApps.isCasual(name), "사용자가 고름 " + name);

        Map<String, BootApps.Known> known = BootApps.parse(Arrays.asList("com.a|5|", "", "망가진 줄", "com.b|x|1", "com.c|7|2", "com.mnsoft.navi|9|1", "com.d|8|0"));
        check(BootApps.format(known).equals("com.a|5|\ncom.d|8|0\n"), "망가진 줄과 보호 앱은 버림 " + BootApps.format(known));

        known = new TreeMap<>();
        Map<String, Long> started = new HashMap<>();
        started.put("com.hkmc.telematics.Weather", 84L); started.put("com.Kakaoi", 21L); started.put("com.mnsoft.navi", 19L);
        started.put("com.hkmc.telematics.Sports", 400L); started.put("com.daudio.app.voicememo", 59L);
        Set<String> bootAware = set("com.hkmc.telematics.Weather", "com.Kakaoi", "com.mnsoft.navi", "com.hkmc.telematics.Sports");
        check(BootApps.merge(known, started, bootAware).equals(Arrays.asList("com.Kakaoi", "com.hkmc.telematics.Weather")), "부팅 때 떴고 알림을 받는 앱만");
        started.put("com.hkmc.telematics.Weather", 91L); started.put("com.Kakaoi", 20L);
        check(BootApps.merge(known, started, bootAware).isEmpty() && BootApps.format(known).equals("com.Kakaoi|20|\ncom.hkmc.telematics.Weather|84|\n"), "가장 이른 시각을 유지");
        check(BootApps.slow(known).equals(Arrays.asList("com.hkmc.telematics.Weather")), "기본으로 고름");
        known.get("com.Kakaoi").choice = "1"; known.get("com.hkmc.telematics.Weather").choice = "0";
        check(BootApps.slow(BootApps.parse(Arrays.asList(BootApps.format(known).split("\n")))).equals(Arrays.asList("com.Kakaoi")), "저장했다 읽어도 사용자 선택이 우선");
        for (int i = 0; i < 30; i++) known.put("com.game.a" + i, new BootApps.Known(30, ""));
        check(BootApps.slow(known).size() == 20, "너무 많이 늦추지 않음");
    }
}
