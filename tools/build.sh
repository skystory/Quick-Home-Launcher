#!/usr/bin/env bash
# Quick-Home-Launcher 빌드: javac → d8 → aapt → zipalign → apksigner → dist/ 에 설치 ZIP 2개 (Android 4.4 = API 19)
#   필요: JDK 17 이상, Python 3, zip, aapt·zipalign·apksigner (우분투 패키지 또는 Android SDK build-tools)
#   PLATFORM_JAR      android.jar (API 19 이상)
#   D8_JAR            com.android.tools.r8.D8 가 든 jar (build-tools 의 lib/d8.jar 등)
#   RELEASE_KEYSTORE  서명 키(기본 app/release.keystore). 업데이트하려면 늘 같은 키를 쓴다
#   BUILD_UNSIGNED=1  서명 없이 컴파일만 확인(설치 ZIP 은 만들지 않음)
set -eu
cd "$(dirname "$0")/../app"
: "${PLATFORM_JAR:?PLATFORM_JAR 에 android.jar 경로를 지정하세요}"
: "${D8_JAR:?D8_JAR 에 d8 이 든 jar 경로를 지정하세요}"
[ -z "${BUILD_TOOLS:-}" ] || PATH=$BUILD_TOOLS:$PATH
RELEASE_KEYSTORE=${RELEASE_KEYSTORE:-release.keystore}
KEYSTORE_PASSWORD=${KEYSTORE_PASSWORD:-quickhomelauncher}
KEY_ALIAS=quickhomelauncher

build_dir=$(mktemp -d)
trap 'rm -rf "$build_dir"' EXIT
mkdir -p "$build_dir/classes" "$build_dir/dex" out

javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM_JAR" -d "$build_dir/classes" src/io/github/skystory/quickhomelauncher/*.java
find "$build_dir/classes" -name '*.class' > "$build_dir/classes.txt"
java -cp "$D8_JAR" com.android.tools.r8.D8 --release --min-api 19 --lib "$PLATFORM_JAR" --output "$build_dir/dex" "@$build_dir/classes.txt"

# 배경은 기본(horizon)만 앱에 넣는다. 나머지는 tools/package_release.py 가 패키지의 wallpapers/ 에 넣어 /data 를 아낀다
mkdir -p "$build_dir/res/drawable-nodpi"
cp -r res/raw "$build_dir/res/"
for resource in res/drawable-nodpi/*; do
    case ${resource##*/} in
        wallpaper_horizon.webp|wallpaper_horizon_thumb.webp) ;;
        wallpaper_*.webp) continue ;;
    esac
    cp "$resource" "$build_dir/res/drawable-nodpi/"
done
aapt package -f -M AndroidManifest.xml -S "$build_dir/res" -A assets -I "$PLATFORM_JAR" -F "$build_dir/unsigned.apk"
(cd "$build_dir/dex" && zip -q "$build_dir/unsigned.apk" classes.dex)
zipalign -f 4 "$build_dir/unsigned.apk" "$build_dir/aligned.apk"

if [ "${BUILD_UNSIGNED:-0}" = 1 ]; then
    cp "$build_dir/aligned.apk" out/QuickHomeLauncher-unsigned.apk
    exit 0
fi
[ -f "$RELEASE_KEYSTORE" ] || { echo "서명 키가 없습니다: $RELEASE_KEYSTORE" >&2; exit 1; }
apksigner sign --ks "$RELEASE_KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KEYSTORE_PASSWORD" \
    --min-sdk-version 19 --v1-signing-enabled true --v2-signing-enabled true --v4-signing-enabled false \
    --out out/QuickHomeLauncher.apk "$build_dir/aligned.apk"
apksigner verify --verbose --min-sdk-version 19 out/QuickHomeLauncher.apk > "$build_dir/verify.txt"   # 실패하면 여기서 멈춘다
head -4 "$build_dir/verify.txt"
python3 ../tools/package_release.py
