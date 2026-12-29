package io.github.skystory.quickhomelauncher;

/** A projection protocol and an independently observed Bluetooth phone need not share an identity. */
final class PhoneState {
    static final String CARPLAY = "com.daudio.app.dipo", ANDROID = "com.google.android.projection.sink";
    static final String CARPLAY_MODE = "Apple CarPlay", ANDROID_MODE = "Android Auto";
    final String caption, mode;
    final boolean choose;
    private PhoneState(String caption, String mode, boolean choose) {
        this.caption = caption; this.mode = mode; this.choose = choose;
    }

    static PhoneState current(boolean known, boolean carplay, boolean androidAuto, String activePackage,
                              boolean bluetooth, String bluetoothName) {
        if (CARPLAY.equals(activePackage) && (!known || carplay)) {
            carplay = true; androidAuto = false;
        } else if (ANDROID.equals(activePackage) && (!known || androidAuto)) {
            carplay = false; androidAuto = true;
        }
        if (carplay && androidAuto) return new PhoneState(bluetooth ? bluetoothName : "", "연결 방식 선택", true);
        if (carplay || androidAuto) {
            String name = bluetooth ? bluetoothName : "";
            return new PhoneState(name, carplay ? CARPLAY_MODE : ANDROID_MODE, false);
        }
        if (bluetooth) return new PhoneState(bluetoothName, "Bluetooth", false);
        return new PhoneState(known ? "" : "연결 정보 없음", "", false);
    }

    /** 폰 영역을 눌렀을 때 열리는 화면 이름. 연결 전에는 CarServices.startPhone(false) 가 순정 연결 설정을 연다. */
    static String screenName(String mode) {
        return CARPLAY_MODE.equals(mode) || ANDROID_MODE.equals(mode) ? mode : "폰 연결 설정";
    }
}
