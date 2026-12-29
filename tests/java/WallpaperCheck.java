package io.github.skystory.quickhomelauncher;

/** 배경 이미지 이름과 위치. 파일이 모두 들어 있는지는 tools/package_release.py 가 확인한다. */
public final class WallpaperCheck {
    private static void same(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("기대 " + expected + " / 실제 " + actual);
    }

    public static void main(String[] args) {
        same("sonata_dn8_dnh_b", Wallpaper.imageName("sonata_dn8_dnh_b", false));
        same("bronze_silk_thumb", Wallpaper.imageName("bronze-silk", true));
        same("/data/nemesis/apps/Quick-Home-Launcher/wallpapers", Wallpaper.IMAGE_FOLDER.getPath());
        System.out.println("3 wallpaper checks passed");
    }
}
