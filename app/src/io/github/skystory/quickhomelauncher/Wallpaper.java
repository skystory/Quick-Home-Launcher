package io.github.skystory.quickhomelauncher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.ImageView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 배경 목록과 선택. 기본 배경은 고정 이미지이고, 차량 배경은 AutoScene 이 계절·시간대에 맞는 풍경에 차를 얹어 만든다.
 * 앱에는 블루 호라이즌만 넣고 나머지 이미지는 패키지 폴더의 wallpapers/ 에서 읽는다.
 * NEMESIS 가 패키지 폴더를 oem_data 파티션에 두므로 1GB 뿐인 /data 를 아낀다.
 * 설치할 때 내 차 모델이 아닌 이미지는 지우므로(scripts/identify-vehicle.sh) 남아 있는 것만 메뉴에 보인다.
 */
final class Wallpaper {
    static final File IMAGE_FOLDER = new File(RootCommand.PACKAGE_DIR, "wallpapers");
    private static final String FALLBACK = "horizon";
    private static final String AUTO_SUFFIX = "-auto";                 // 차량 배경의 ID 는 차종 이름 뒤에 이것을 붙인 것
    final String id, title, image;
    final List<Wallpaper> children = new ArrayList<Wallpaper>();
    final boolean folder;
    /** 자동 배경에 얹을 차종(sonata_dn8_dnh 등). 풍경만 쓰면 빈 문자열, 자동 배경이 아니면 null */
    final String autoCar;

    private Wallpaper(String id, String title, String image, boolean folder) { this(id, title, image, folder, null); }

    private Wallpaper(String id, String title, String image, boolean folder, String autoCar) {
        this.id = id;
        this.title = title;
        this.image = image;
        this.folder = folder;
        this.autoCar = autoCar;
    }

    boolean automatic() { return autoCar != null; }

    private static final class Catalog {
        final Map<String, Wallpaper> entries = new LinkedHashMap<String, Wallpaper>();
        final Wallpaper defaults;
        final Wallpaper root = new Wallpaper("root", "배경화면 변경", "", true);
        String first = FALLBACK;

        Catalog(Context context) throws IOException, JSONException {
            JSONObject data = new JSONObject(asset(context, "wallpapers.json"));
            defaults = read(data.getJSONObject("defaults"));
            root.children.add(defaults);
            JSONArray brands = data.getJSONArray("brands");
            List<Wallpaper> brandFolders = new ArrayList<Wallpaper>();
            for (int i = 0; i < brands.length(); i++) brandFolders.add(read(brands.getJSONObject(i)));
            String[] seed = vehicleSelection();
            Wallpaper model = entries.get(seed[0]);
            Wallpaper mine = new Wallpaper("mine", "내 차량", model == null ? "" : model.image, true);
            if (model != null) {
                mine.children.addAll(model.children);
                Wallpaper seeded = entry(seed[1]);
                if (seeded != null) first = seeded.id;
            }
            Wallpaper restored = entry(seed[2]);
            if (restored != null && !restored.folder) first = restored.id;
            root.children.add(mine);
            if (data.getBoolean("showBrands")) root.children.addAll(brandFolders);
        }

        /** 1.4 까지의 차량 고정 배경(sonata_dn8_dnh_a·b·c)은 같은 차의 자동 배경으로 바꾼다. */
        private Wallpaper entry(String id) {
            return id == null ? null : entries.get(id.replaceAll("_[abc]$", AUTO_SUFFIX));
        }

        private Wallpaper read(JSONObject data) throws JSONException {
            JSONArray options = data.optJSONArray("children");
            Wallpaper node = new Wallpaper(data.getString("id"), data.getString("title"),
                    data.optString("image", ""), options != null, data.has("car") ? data.getString("car") : null);
            if (entries.put(node.id, node) != null) throw new JSONException("Duplicate wallpaper ID " + node.id);
            if (options != null) for (int i = 0; i < options.length(); i++) node.children.add(read(options.getJSONObject(i)));
            return node;
        }
    }

    private static Catalog catalog;
    /** 기록 스레드에서도 부른다. */
    private static synchronized Catalog catalog(Context context) {
        if (catalog == null) {
            try { catalog = new Catalog(context); }
            catch (Exception invalid) { throw new IllegalStateException("Invalid wallpaper catalog", invalid); }
        }
        return catalog;
    }

    static String asset(Context context, String name) throws IOException {
        StringBuilder text = new StringBuilder();
        BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open(name), "UTF-8"));
        try {
            String line;
            while ((line = reader.readLine()) != null) text.append(line);
        } finally { reader.close(); }
        return text.toString();
    }

    static Wallpaper root(Context context) { return catalog(context).root; }

    static Wallpaper selected(Context context) {
        Catalog data = catalog(context);
        Wallpaper saved = data.entries.get(settings(context).getString("wallpaper", data.first));
        return saved != null && !saved.folder ? saved : data.entries.get(FALLBACK);
    }

    /** 확장자를 뺀 이미지 이름. tools/package_release.py 가 넣는 파일 이름과 같아야 한다. */
    static String imageName(String image, boolean thumbnail) { return image.replace('-', '_') + (thumbnail ? "_thumb" : ""); }

    private static int resource(Context context, String imageName) {
        return context.getResources().getIdentifier("wallpaper_" + imageName, "drawable", context.getPackageName());
    }

    private static File file(String imageName) { return new File(IMAGE_FOLDER, imageName + ".webp"); }

    /** 이미지를 넣는다. 파일을 읽지 못하면 배경은 기본 배경으로, 작은 그림은 빈칸으로 두고 false */
    boolean show(ImageView view, boolean thumbnail) {
        if (image.isEmpty()) { view.setImageDrawable(null); return true; }
        String imageName = imageName(image, thumbnail);
        int builtIn = resource(view.getContext(), imageName);
        if (builtIn != 0) { view.setImageResource(builtIn); return true; }
        Bitmap bitmap = null;
        try { bitmap = BitmapFactory.decodeFile(file(imageName).getPath()); }
        catch (OutOfMemoryError tooLarge) { /* 아래에서 기본 배경으로 대신한다 */ }
        if (bitmap != null) { view.setImageBitmap(bitmap); return true; }
        if (thumbnail) view.setImageDrawable(null);
        else view.setImageResource(resource(view.getContext(), FALLBACK));
        return false;
    }

    /** 메뉴에 보일 하위 항목. 설치할 때 지운 차종은 빼고, 내 차만 남은 브랜드도 뺀다('내 차량'과 같은 내용). */
    List<Wallpaper> installedChildren(Context context) {
        if (!IMAGE_FOLDER.isDirectory()) return children;              // 패키지 폴더가 아직 준비되지 않았다
        List<Wallpaper> installed = new ArrayList<Wallpaper>();
        List<Wallpaper> mine = this == catalog(context).root ? children.get(1).children : null;
        for (Wallpaper child : children) {
            boolean brand = mine != null && children.indexOf(child) > 1;
            if (brand ? child.hasOtherModel(context, mine) : child.id.equals("mine") || child.installed(context)) installed.add(child);
        }
        return installed;
    }

    private boolean hasOtherModel(Context context, List<Wallpaper> mine) {
        for (Wallpaper model : children) if (!model.children.equals(mine) && model.installed(context)) return true;
        return false;
    }

    private boolean installed(Context context) {
        if (!folder) return available(context);
        for (Wallpaper child : children) if (child.installed(context)) return true;
        return false;
    }

    boolean available(Context context) {
        if (automatic()) return AutoScene.SCENE_FOLDER.isDirectory() && (autoCar.isEmpty() || new File(AutoScene.CAR_FOLDER, autoCar + "_a.webp").canRead());
        String imageName = imageName(image, false);
        return resource(context, imageName) != 0 || file(imageName).canRead();
    }

    boolean save(Context context) {
        return !folder && settings(context).edit().putString("wallpaper", id).commit();
    }
    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("home_ui", Context.MODE_PRIVATE);
    }

    private static String[] restored;
    /** 업데이트하기 전의 자동 배경 설정과 풍경. 없으면 빈 문자열 */
    static String restoredSceneOptions() { return vehicleSelection()[3]; }
    static String restoredScene() { return vehicleSelection()[4]; }
    /** 업데이트하기 전에 켜 둔 설정인가(안전 안내 자동 닫기, 24시간제, 내장 Wi-Fi 표시) */
    static boolean restoredSwitch(String key) { return (" " + vehicleSelection()[5] + " ").contains(" " + key + " "); }

    /** 설치 훅이 적어 둔 vehicle 파일: 모델과 기본 배경, 이어서 한 줄씩 업데이트 전의 배경·자동 배경 설정·풍경·켜 둔 설정 */
    private static synchronized String[] vehicleSelection() {
        if (restored == null) restored = readVehicle();
        return restored;
    }

    private static String[] readVehicle() {
        // The installer writes resolved catalog IDs once. The launcher never queries firmware.
        try {
            BufferedReader reader = new BufferedReader(new java.io.FileReader("/data/nemesis/apps/Quick-Home-Launcher/vehicle"));
            try {
                String line = reader.readLine();
                if (line != null) {
                    String[] parts = line.split("[|]", -1);
                    if (parts.length == 2) return new String[]{parts[0], parts[1], next(reader), next(reader), next(reader), next(reader)};
                }
            } finally { reader.close(); }
        } catch (IOException unavailable) { /* Existing installation or unrecognized vehicle. */ }
        return new String[]{"", "", "", "", "", ""};
    }

    private static String next(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        return line == null ? "" : line.trim();
    }
}
