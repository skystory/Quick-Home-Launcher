#!/system/bin/sh
# On upgrade NEMESIS has already extracted the incoming package before calling this hook.
set -eu
stage=/data/local/tmp/nemesis/stage/Quick-Home-Launcher
if [ -f vehicle ] && [ -f "$stage/scripts/identify-vehicle.sh" ]; then
    # pm uninstall clears Android preferences before the incoming preinstall hook.
    prefs=/data/data/io.github.skystory.quickhomelauncher/shared_prefs/home_ui.xml
    saved=
    if [ -r "$prefs" ]; then
        while IFS= read -r line; do
            case "$line" in
                *'<string name="wallpaper">'*'</string>'*)
                    value=${line#*'<string name="wallpaper">'}
                    value=${value%%'</string>'*}
                    case "$value" in ''|*[!a-z0-9_-]*) ;; *) saved=$value ;; esac
                    break
                    ;;
            esac
        done < "$prefs"
    fi
    if [ -n "$saved" ]; then
        IFS= read -r seed < vehicle
        { echo "$seed"; echo "$saved"; } > "$stage/vehicle"
    else
        cp vehicle "$stage/vehicle"
    fi
    chmod 0644 "$stage/vehicle"
fi

# "부팅 빠르게(실험)"로 꺼 둔 순정 앱의 수신부를 처음 상태로 되돌린다. 우리가 끈 기록이 있을 때만
run_dir=${RUN_DIR:-/data/local/tmp/Quick-Home-Launcher}
if [ -s "$run_dir/quiet-receivers" ] || [ -s "$run_dir/slow-receivers" ]; then
    sh bin/boot-boost.sh restore || echo 'boot boost: trying pm enable'
    for record in "$run_dir/quiet-receivers" "$run_dir/slow-receivers"; do
        [ -s "$record" ] || continue
        failed=0
        while IFS= read -r receiver; do
            case "$receiver" in */*) pm enable "${receiver%=[01]}" < /dev/null || failed=1 ;; esac
        done < "$record"
        [ "$failed" = 1 ] || rm -f "$record"
    done
fi
