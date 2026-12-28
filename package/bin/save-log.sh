#!/system/bin/sh
# 런처 로그를 USB 에 저장한다. 앱이 NEMESIS root 채널로 부른다. 지우는 동작은 없다.
#   사용: sh save-log.sh <로그 파일> <저장할 파일 이름>
#   출력: result=saved + path=..., result=no-usb, result=write-failed, result=no-source
# 아래 경로는 PC 시험에서만 바꾼다.
STORAGE_ROOT=${STORAGE_ROOT:-/storage}
MOUNT_TABLE=${MOUNT_TABLE:-/proc/mounts}
exec 2>/dev/null
source_file=$1
target_name=$2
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
    [ -d "$target_dir" ] || mkdir "$target_dir"
    if cat "$source_file" > "$target_dir/$target_name"; then
        sync
        echo 'result=saved'
        echo "path=${target_dir#"$STORAGE_ROOT"/}/$target_name"
        exit 0
    fi
    result=write-failed
done
echo "result=$result"
