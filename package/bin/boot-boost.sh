#!/system/bin/sh
# 앱 APK 안의 root 프로그램을 app_process 로 돌린다.
#   BootBoostRoot("부팅 빠르게"): sh boot-boost.sh boot | report | quiet | restore | check
#   HomeRoot(기본 홈):            sh boot-boost.sh home-use | home-clear
#   출력: result=done|skip|fail 설명 (boot 는 앞에 "부팅 뒤 92.4초, 시계 …, "가 붙어 서비스 로그에 남는다)
# 아래 경로는 PC 시험에서만 바꾼다.
APP_PROCESS=${APP_PROCESS:-/system/bin/app_process}
RUN_DIR=${RUN_DIR:-/data/local/tmp/Quick-Home-Launcher}
ENVIRONMENT_FILE=${ENVIRONMENT_FILE:-/init.environ.rc}
UPTIME_FILE=${UPTIME_FILE:-/proc/uptime}
case "$0" in */*) apk=${0%/*}/../app/QuickHomeLauncher.apk ;; *) apk=../app/QuickHomeLauncher.apk ;; esac
if [ ! -f "$apk" ]; then
    log_time=
    if [ "$1" = boot ]; then read -r uptime idle < "$UPTIME_FILE"; log_time="부팅 뒤 ${uptime}초, 시계 $(date '+%Y-%m-%d %H:%M:%S'), "; fi
    echo "${log_time}result=fail APK 가 없습니다"
    exit 1
fi

# 서비스 환경에는 자바 실행에 필요한 값이 없을 수 있다
[ -n "$ANDROID_ROOT" ] || export ANDROID_ROOT=/system
if [ -z "$BOOTCLASSPATH" ] && [ -r "$ENVIRONMENT_FILE" ]; then
    while read -r word name value; do
        [ "$word" = export ] && [ "$name" = BOOTCLASSPATH ] && export BOOTCLASSPATH="$value"
    done < "$ENVIRONMENT_FILE"
fi
# 최적화된 dex 를 따로 둔다. 순정 dalvik-cache 의 앱 파일을 root 가 고치지 않게
mkdir -p "$RUN_DIR/var/dalvik-cache" 2>/dev/null
export ANDROID_DATA="$RUN_DIR/var"
export CLASSPATH="$apk"
case "$1" in home-*) program=HomeRoot ;; *) program=BootBoostRoot ;; esac
exec "$APP_PROCESS" /system/bin io.github.skystory.quickhomelauncher.$program "$1"
