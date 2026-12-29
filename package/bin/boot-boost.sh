#!/system/bin/sh
# "부팅 빠르게(실험)"의 root 부분을 돌린다. 본체는 앱 APK 안의 BootBoostRoot 이고 app_process 로 실행한다.
#   사용: sh boot-boost.sh boot | report | quiet-on | quiet-off | restore | check
#   출력: result=done|skip|fail 설명
# 아래 경로는 PC 시험에서만 바꾼다.
APP_PROCESS=${APP_PROCESS:-/system/bin/app_process}
RUN_DIR=${RUN_DIR:-/data/local/tmp/Quick-Home-Launcher}
ENVIRONMENT_FILE=${ENVIRONMENT_FILE:-/init.environ.rc}
case "$0" in */*) apk=${0%/*}/../app/QuickHomeLauncher.apk ;; *) apk=../app/QuickHomeLauncher.apk ;; esac
if [ ! -f "$apk" ]; then echo 'result=fail APK 가 없습니다'; exit 1; fi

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
exec "$APP_PROCESS" /system/bin io.github.skystory.quickhomelauncher.BootBoostRoot "$1"
