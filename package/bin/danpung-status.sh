#!/system/bin/sh
# 단풍(danpung) · 단풍전용와이파이드라이버(Danpung-Only-WiFidriver) 상태 읽기 — 읽기 전용
#   - 드라이버·단풍의 스크립트를 실행하거나 source 하지 않는다. 파일·속성·모듈·USB 에 아무것도 쓰지 않는다.
#   - mksh 내장 명령과 getprop 만 쓴다(Android 4.4 toolbox 에는 grep·sed·printf 등이 없음).
#   - 출력은 "키=값" 줄이고, 끝까지 읽었을 때만 마지막에 complete=yes 를 낸다.
# 아래 경로는 PC 시험에서만 바꾼다. 앱은 값을 넘기지 않는다.
DRIVER_APP=${DRIVER_APP:-/data/nemesis/apps/Danpung-Only-WiFidriver}
DRIVER_RUN=${DRIVER_RUN:-/data/local/tmp/Danpung-Only-WiFidriver}
DRIVER_SNAPSHOT=${DRIVER_SNAPSHOT:-/dev/.danpungwifi-apd.status}
DANPUNG_APP=${DANPUNG_APP:-/data/nemesis/apps/danpung}
PROC_ROOT=${PROC_ROOT:-/proc}
NET_ROOT=${NET_ROOT:-/sys/class/net}
USB_ROOT=${USB_ROOT:-/sys/bus/usb/devices}
USBFS_ROOT=${USBFS_ROOT:-/dev/bus/usb}
exec 2>/dev/null

boot_id=; read -r boot_id < "$PROC_ROOT/sys/kernel/random/boot_id"
[ -n "$boot_id" ] || exit 1
uptime_value=; read -r uptime_value uptime_rest < "$PROC_ROOT/uptime"
uptime_seconds=${uptime_value%%.*}
echo "boot=$boot_id"
echo "stamp=$uptime_seconds"

# --- 단풍: 설치 여부와 무선 감시 상태("1;시각ms;모드;aa;cp;ip"). 12초보다 오래된 값은 단풍도 버린다 ---
if [ -d "$DANPUNG_APP" ]; then
    echo 'danpung=yes'
    danpung_raw=$(getprop sys.danpung.wlan)
    case "$danpung_raw" in 1\;*\;*\;*)
        danpung_rest=${danpung_raw#1;}
        danpung_stamp_ms=${danpung_rest%%;*}
        danpung_rest=${danpung_rest#*;}
        danpung_mode=${danpung_rest%%;*}
        case "$danpung_stamp_ms" in ''|*[!0-9]*) ;; *)
            # mksh 정수는 32비트라 끝 세 자리를 떼어 초로 바꾼다
            danpung_stamp=${danpung_stamp_ms%???}
            danpung_age=$((uptime_seconds - ${danpung_stamp:-0}))
            [ "$danpung_age" -ge -1 ] && [ "$danpung_age" -le 12 ] && echo "danpung_mode=$danpung_mode" ;;
        esac ;;
    esac
else
    echo 'danpung=no'
fi

# --- 드라이버 패키지 ---
if [ ! -d "$DRIVER_APP" ]; then
    echo 'driver=no'
    echo 'complete=yes'
    exit 0
fi
echo 'driver=yes'

# pid 파일은 "pid 부팅id". 이번 부팅 것이고 살아 있을 때만 실행 중으로 본다
process_alive() {
    file_pid=; file_boot=
    [ -f "$1" ] && read -r file_pid file_boot < "$1"
    case "$file_pid" in ''|*[!0-9]*) return 1 ;; esac
    [ "$file_boot" = "$boot_id" ] && [ -d "$PROC_ROOT/$file_pid" ]
}
if process_alive "$DRIVER_RUN/service.pid"; then echo 'service=yes'; else echo 'service=no'; fi
# 데몬의 번호는 앱이 root 없이 데몬이 살아 있는지 지켜보는 데 쓴다
if process_alive "$DRIVER_RUN/apd.pid"; then echo 'daemon=yes'; echo "daemon_pid=$file_pid"; else echo 'daemon=no'; fi

if [ -d "$NET_ROOT/wlan0" ]; then
    echo 'wlan=yes'
    # wlan0 을 가진 USB 장치의 노드가 보이면 순정 AOA 요청에 노출된 상태(드라이버의 dongle_guard=exposed 와 같은 판정)
    usb_bus=; usb_device=
    read -r usb_bus < "$NET_ROOT/wlan0/device/../busnum"
    read -r usb_device < "$NET_ROOT/wlan0/device/../devnum"
    case "$usb_bus$usb_device" in ''|*[!0-9]*) ;; *)
        while [ ${#usb_bus} -lt 3 ]; do usb_bus=0$usb_bus; done
        while [ ${#usb_device} -lt 3 ]; do usb_device=0$usb_device; done
        [ -c "$USBFS_ROOT/$usb_bus/$usb_device" ] && echo 'exposed=yes' ;;
    esac
else
    echo 'wlan=no'
    # 드라이버가 지원하는 USB id 목록(ids_<모듈>='vid:pid ...')을 글자로만 읽어 꽂힌 동글과 대조한다
    plugged_ids=' '
    for vendor_file in "$USB_ROOT"/*/idVendor; do
        [ -f "$vendor_file" ] || continue
        vendor_id=; product_id=
        read -r vendor_id < "$vendor_file"
        read -r product_id < "${vendor_file%/idVendor}/idProduct"
        plugged_ids="$plugged_ids$vendor_id:$product_id "
    done
    dongle_module=; ids_seen=0
    while IFS= read -r script_line; do
        case "$script_line" in
            ids_*=\'*\')
                ids_seen=1
                module_name=${script_line#ids_}; module_name=${module_name%%=*}
                module_ids=${script_line#*\'}; module_ids=${module_ids%\'*}
                for supported_id in $module_ids; do
                    case "$plugged_ids" in *" $supported_id "*) dongle_module=$module_name; break ;; esac
                done
                [ -n "$dongle_module" ] && break ;;
            mod_meta*) break ;;                       # 목록 다음에 오는 함수: 더 읽을 필요 없음
        esac
    done < "$DRIVER_APP/wifi.sh"
    if [ -n "$dongle_module" ]; then
        echo 'dongle=yes'
        # 연속으로 실패해 드라이버 패키지가 쉬게 한 모듈
        if [ -f "$DRIVER_APP/off.$dongle_module" ] || [ -f "$DRIVER_RUN/off.$dongle_module" ]; then echo 'driver_off=yes'; fi
    elif [ $ids_seen -eq 1 ]; then
        echo 'dongle=no'
    fi
fi

# --- 핫스팟 데몬 스냅샷(5초마다 갱신, 15초 안의 것만). 필요한 항목만 골라 낸다 ---
set -f                                                # 값의 ? * 가 파일 이름으로 펼쳐지지 않게
snapshot_line=; snapshot_seconds=
if [ -r "$DRIVER_SNAPSHOT" ]; then
    {
        read -r snapshot_line
        snapshot_seconds=${snapshot_line#snapshot_up=}
        case "$snapshot_seconds" in ''|*[!0-9]*) ;; *)
            snapshot_age=$((uptime_seconds - snapshot_seconds))
            if [ $snapshot_age -ge -1 ] && [ $snapshot_age -le 15 ]; then
                echo 'snapshot=yes'
                while read -r snapshot_line; do
                    for snapshot_word in $snapshot_line; do
                        case "$snapshot_word" in
                            ap_state=*|ap_mode=*|acc_off=*|aa_link=*|aa_wake=*) echo "$snapshot_word" ;;
                        esac
                    done
                done
            fi ;;
        esac
    } < "$DRIVER_SNAPSHOT"
fi
echo 'complete=yes'
