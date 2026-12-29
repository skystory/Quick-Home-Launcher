#!/system/bin/sh
# NEMESIS 1.17: preinstall runs in staging; the existing DB row survives until postinstall.
set -eu
umask 022
# 1) 차종을 알아내 vehicle 에 적고  2) 다른 모델의 이미지를 이 임시 폴더에서 지운다.
#    NEMESIS 는 이 훅이 끝난 뒤에 임시 폴더를 설치 폴더로 옮기므로, 지운 이미지는 차에 남지 않는다.
db=/data/nemesis/packages.db

identify() {
    [ ! -f vehicle ] || return 0
    selection='|'
    existing=0
    if [ -r "$db" ]; then
        while IFS='|' read -r id rest; do
            if [ "$id" = Quick-Home-Launcher ]; then existing=1; break; fi
        done < "$db"
    elif [ -e "$db" ]; then
        existing=1
    fi
    if [ "$existing" = 0 ]; then
        firmware=$(getprop ro.build.product 2>/dev/null) || firmware=''
        case "$firmware" in
            *.KOR.0000.V*|*.KOR.S5W_M.V*)
                product=${firmware%%.*}
                while IFS='|' read -r code model default; do
                    if [ "$code" = "$product" ]; then selection="$model|$default"; break; fi
                done < vehicle-map.txt
                ;;
        esac
    fi
    # Catalog IDs contain no echo options or escape sequences; stock mksh has no printf.
    echo "$selection" > vehicle.tmp
    mv vehicle.tmp vehicle
}

# 내 차와 같은 모델(트림 포함), 업데이트 전에 쓰던 차종만 남긴다. 차종을 모르면 아무것도 지우지 않는다.
keep_my_images() {
    [ -f NEMESIS.data ] && [ -f vehicle-images.txt ] && [ -d cars ] && [ -d wallpapers ] || return 0
    saved=
    { IFS='|' read -r model default; IFS= read -r saved || :; } < vehicle
    [ -n "$model" ] || return 0
    keep=
    while IFS='|' read -r id trims; do
        if [ "$id" = "$model" ]; then keep=" $trims "; break; fi
    done < vehicle-images.txt
    [ -n "$keep" ] || return 0
    case "$saved" in
        *-auto) keep="$keep${saved%-auto} " ;;
        *_[abc]) keep="$keep${saved%_[abc]} " ;;          # 1.4 까지의 고정 배경
    esac
    while IFS='|' read -r id trims; do
        for trim in $trims; do
            case "$keep" in *" $trim "*) continue ;; esac
            case "$trim" in ''|*[!a-z0-9_]*) continue ;; esac
            rm -f cars/"$trim"_[abc].webp wallpapers/"$trim"_thumb.webp
        done
    done < vehicle-images.txt
}

identify
keep_my_images || echo "vehicle images: not trimmed"
