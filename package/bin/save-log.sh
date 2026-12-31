#!/system/bin/sh
# 런처 로그를 USB 에 저장한다. 앱이 NEMESIS root 채널로 부른다. 지우는 동작은 없다.
#   사용: sh save-log.sh <로그 파일> <저장할 파일 이름> [auto]
#         auto: 전에 로그를 저장해 폴더가 있는 USB 에만 쓴다. 음악 USB 같은 다른 USB 는 건드리지 않는다
#   출력: result=saved + path=..., result=no-usb, result=no-folder, result=write-failed, result=no-source
# 아래 경로는 PC 시험에서만 바꾼다.
STORAGE_ROOT=${STORAGE_ROOT:-/storage}
MOUNT_TABLE=${MOUNT_TABLE:-/proc/mounts}
exec 2>/dev/null
source_file=$1
target_name=$2
save_mode=$3
if [ ! -s "$source_file" ] || [ -z "$target_name" ]; then echo 'result=no-source'; exit 0; fi

result=no-usb
for usb_root in "$STORAGE_ROOT/usb0" "$STORAGE_ROOT/usb1" "$STORAGE_ROOT/usb2" "$STORAGE_ROOT/usb3"; do
    # 마운트되지 않은 빈 폴더에 쓰면 헤드유닛 안에 저장되므로 실제로 꽂힌 USB 에만 쓴다
    mounted=no
    while read -r device_name mount_point mount_rest; do
        [ "$mount_point" = "$usb_root" ] && mounted=yes
    done < "$MOUNT_TABLE"
    [ $mounted = yes ] || continue
    target_dir=$usb_root/Quick-Home-Launcher-logs
    if [ ! -d "$target_dir" ]; then
        if [ "$save_mode" = auto ]; then [ "$result" = write-failed ] || result=no-folder; continue; fi
        mkdir "$target_dir"
    fi
    if cat "$source_file" > "$target_dir/$target_name"; then
        sync
        echo 'result=saved'
        echo "path=${target_dir#"$STORAGE_ROOT"/}/$target_name"
        exit 0
    fi
    result=write-failed
done
echo "result=$result"
