#!/system/bin/sh
# 설치나 업데이트가 끝나면 이 런처를 기본 홈으로 정한다. NEMESIS Manager 의 설정에서 끄면 하지 않는다.
# 실패해도 설치는 그대로 두고, 홈 버튼을 누르면 안드로이드가 고르게 한다.
settings=${SETTINGS_FILE:-/data/nemesis/settings/Quick-Home-Launcher}
if [ -r "$settings" ]; then
    while IFS= read -r line; do
        [ "$line" != default-home=0 ] || exit 0
    done < "$settings"
fi
sh bin/boot-boost.sh home-use || echo 'home: not set'
exit 0
