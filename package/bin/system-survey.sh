#!/system/bin/sh
# 앱 권한으로 읽지 못하는 시스템 정보를 조사 파일 뒤에 이어 적는다. 앱이 NEMESIS root 채널로 부른다.
#   사용: sh system-survey.sh <조사 파일> <앱이 못 읽은 경로 목록>
#   출력: result=done, result=no-source
# 읽기만 한다. 설정을 바꾸거나 파일을 지우지 않는다. 앱이 만든 조사 파일에만 쓴다.
# 아래 값은 PC 시험에서만 바꾼다.
COMMAND_LIMIT_SECONDS=${COMMAND_LIMIT_SECONDS:-8}
DEBUG_ROOT=${DEBUG_ROOT:-/sys/kernel/debug}
exec 2>/dev/null
report=$1
denied_list=$2
if [ ! -s "$report" ]; then echo 'result=no-source'; exit 0; fi

# 응답하지 않는 서비스가 있어도 정한 시간 뒤에는 다음으로 넘어간다
run_limited() {
    echo
    echo "== [root] $* =="
    "$@" < /dev/null &
    command_pid=$!
    ( sleep "$COMMAND_LIMIT_SECONDS"; kill -9 "$command_pid" ) > /dev/null < /dev/null &
    guard_pid=$!
    wait "$command_pid"
    command_status=$?
    kill -9 "$guard_pid"
    wait "$guard_pid"
    [ $command_status = 0 ] || echo "(종료 코드 $command_status)"
}

{
    echo
    echo '== [root] 앱 권한으로 읽지 못한 값 =='
    while read -r value_path; do
        first_line=
        read -r first_line < "$value_path"
        echo "$value_path = ${first_line:-(빈 값 또는 읽지 못함)}"
    done < "$denied_list"

    run_limited df
    run_limited service list
    run_limited dumpsys cpuinfo
    run_limited dumpsys battery
    run_limited dumpsys sensorservice
    run_limited ls "$DEBUG_ROOT"
    for debug_file in clk/clk_summary suspend_stats wakeup_sources; do
        [ -f "$DEBUG_ROOT/$debug_file" ] && run_limited cat "$DEBUG_ROOT/$debug_file"
    done
    echo
    echo '== [root] 끝 =='
} >> "$report"
echo 'result=done'
