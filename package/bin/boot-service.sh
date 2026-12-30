#!/system/bin/sh
# 부팅 때 한 번 도는 NEMESIS 서비스. "부팅 빠르게(실험)"가 꺼져 있으면 바로 끝난다.
# 켜져 있으면 안드로이드가 뜰 즈음까지 기다렸다가 boot-boost.sh 를 돌리고, 일이 끝나면(약 2분) 끝난다.
# 아래 경로는 PC 시험에서만 바꾼다.
SETTINGS_FILE=${SETTINGS_FILE:-/data/nemesis/settings/Quick-Home-Launcher}
RUN_DIR=${RUN_DIR:-/data/local/tmp/Quick-Home-Launcher}
UPTIME_FILE=${UPTIME_FILE:-/proc/uptime}
PATH=$PATH:/system/bin:/system/xbin
START_SECONDS=9          # 이보다 일찍 자바를 띄우면 시스템이 뜨는 것을 늦춘다
LIMIT_SECONDS=40         # 이보다 늦게 불렸으면 부팅이 아니다(설치 직후, 서비스 다시 시작)

# 켜져 있거나, 지난 부팅에 되돌리지 못한 앱이 있을 때만 이어 간다
needed=0
[ -s "$RUN_DIR/slow-receivers" ] && needed=1
if [ -r "$SETTINGS_FILE" ]; then
    while IFS= read -r line; do
        case "$line" in boot-bluetooth=1|boot-slow=1) needed=1 ;; esac
    done < "$SETTINGS_FILE"
fi
[ "$needed" = 1 ] || exit 0
while read -r uptime idle < "$UPTIME_FILE"; do
    seconds=${uptime%%.*}
    [ "$seconds" -lt "$LIMIT_SECONDS" ] || exit 0
    [ "$seconds" -lt "$START_SECONDS" ] || break
    sleep 1
done
case "$0" in */*) script_dir=${0%/*} ;; *) script_dir=. ;; esac
exec sh "$script_dir/boot-boost.sh" boot
