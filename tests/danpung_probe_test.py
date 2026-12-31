#!/usr/bin/env python3
"""danpung-status.sh 를 가짜 /proc·/sys·패키지 폴더로 실행해 출력과 '읽기 전용'을 확인한다.

드라이버 저장소의 진짜 wifi.sh 로도 확인하려면 DRIVER_WIFI_SH 에 경로를 준다."""
import hashlib
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PROBE = ROOT / 'package/bin/danpung-status.sh'
SHELL = os.environ.get('TEST_SHELL', 'mksh')
SAMPLE_WIFI_SH = """#!/system/bin/sh
touch "$TEST_ROOT/executed"
all_modules='8851bu 88x2bu'
ids_8851bu='0bda:b831 0bda:b851'
ids_88x2bu='2357:012d 0bda:b812'
mod_meta() {
"""
SNAPSHOT_BODY = """ap_state=13 ap_mode=2 wifi_state=1
security=WPA2-PSK psk_len_ok=1
hostapd=1 projection=0 clients=1 hal_gated=1
acc_off=? acc_from=전원_서비스
aa_wake=연결됨(순정)
aa_link=연결됨 aa_drops=0
"""
passed_count = 0

with tempfile.TemporaryDirectory() as temp:
    root = Path(temp)
    driver_app, driver_run, danpung_app = root / 'driver', root / 'run', root / 'danpung'
    proc, net, usb, usbfs, commands = root / 'proc', root / 'net', root / 'usb', root / 'usbfs', root / 'bin'
    for folder in (driver_app, driver_run, danpung_app, proc / 'sys/kernel/random', proc / '71', proc / '72', net, usb, usbfs, commands):
        folder.mkdir(parents=True)
    snapshot = root / 'apd.status'
    property_file = root / 'danpung.prop'
    (commands / 'getprop').write_text('#!/bin/sh\n[ "$1" = sys.danpung.wlan ] && cat "$TEST_ROOT/danpung.prop"\n')
    (commands / 'getprop').chmod(0o755)
    real_wifi_sh = os.environ.get('DRIVER_WIFI_SH')
    (driver_app / 'wifi.sh').write_text(Path(real_wifi_sh).read_text() if real_wifi_sh else SAMPLE_WIFI_SH)
    environment = dict(PATH=str(commands), TEST_ROOT=str(root), DRIVER_APP=str(driver_app), DRIVER_RUN=str(driver_run),
                       DRIVER_SNAPSHOT=str(snapshot), DANPUNG_APP=str(danpung_app), PROC_ROOT=str(proc), NET_ROOT=str(net),
                       USB_ROOT=str(usb), USBFS_ROOT=str(usbfs))
    # PATH 에는 가짜 getprop 만 있다. 스크립트가 다른 외부 명령을 쓰면 여기서 드러난다
    environment['PATH'] = str(commands)
    (commands / 'cat').symlink_to('/bin/cat')
    shell_path = subprocess.check_output(['sh', '-c', f'command -v {SHELL}'], text=True).strip()

    def healthy():
        (proc / 'sys/kernel/random/boot_id').write_text('boot-a\n')
        (proc / 'uptime').write_text('500.99 20.0\n')
        (driver_run / 'service.pid').write_text('71 boot-a\n')
        (driver_run / 'apd.pid').write_text('72 boot-a\n')
        snapshot.write_text('snapshot_up=496\n' + SNAPSHOT_BODY)
        property_file.write_text('1;498500;stock;hit;zero;4\n')

    def tree():
        return {str(path.relative_to(root)): os.readlink(path) if path.is_symlink() else hashlib.sha256(path.read_bytes()).hexdigest()
                for path in root.rglob('*') if path.is_symlink() or path.is_file()}

    def run(**expected):
        global passed_count
        before = tree()
        result = subprocess.run([shell_path, '-c', PROBE.read_text()], env=environment, capture_output=True, text=True, timeout=5)
        assert result.returncode == 0, result
        actual = dict(line.split('=', 1) for line in result.stdout.splitlines())
        assert actual.get('complete') == 'yes', actual
        for key, value in expected.items():
            assert actual.get(key) == value, (key, value, actual)
        assert before == tree(), '상태 읽기가 파일을 바꿈'
        assert ('daemon_pid' in actual) == (actual.get('daemon') == 'yes'), actual
        assert not {'security', 'psk_len_ok', 'acc_from'} & set(actual), actual
        passed_count += 1

    # 정상: wlan0 과 동글이 있고 모두 이번 부팅 기록
    healthy()
    dongle = usb / '1-1'; interface = dongle / '1-1:1.0'; interface.mkdir(parents=True)
    for name, value in (('idVendor', '0bda'), ('idProduct', 'b831'), ('busnum', '1'), ('devnum', '5')):
        (dongle / name).write_text(value + '\n')
    (net / 'wlan0').mkdir(); (net / 'wlan0/device').symlink_to(interface)
    run(driver='yes', danpung='yes', danpung_mode='stock', service='yes', daemon='yes', daemon_pid='72', wlan='yes', exposed=None,
        snapshot='yes', ap_state='13', ap_mode='2', acc_off='?', aa_link='연결됨', aa_wake='연결됨(순정)')
    # 가드가 만든 빈 폴더는 보호된 상태, 문자 장치 노드가 보이면 노출된 상태
    (usbfs / '001/005').mkdir(parents=True)
    run(exposed=None)
    (usbfs / '001/005').rmdir(); (usbfs / '001/005').symlink_to('/dev/null')
    run(exposed='yes')
    (usbfs / '001/005').unlink()
    # 오래된 스냅샷·단풍 속성, 망가진 값
    snapshot.write_text('snapshot_up=480\n' + SNAPSHOT_BODY)
    property_file.write_text('1;480000;stock;hit;zero;4\n')
    run(snapshot=None, ap_state=None, aa_link=None, danpung_mode=None)
    snapshot.write_text('snapshot_up=\n' + SNAPSHOT_BODY)
    property_file.write_text('garbage\n')
    run(snapshot=None, danpung_mode=None)
    snapshot.unlink(); property_file.write_text('\n')
    run(snapshot=None, danpung_mode=None, danpung='yes')
    # 32비트를 넘는 밀리초(부팅 뒤 25일)도 초로 계산
    healthy()
    (proc / 'uptime').write_text('2200000.10 1.0\n'); property_file.write_text('1;2199998000;idle;off;off;0\n')
    run(danpung_mode='idle', stamp='2200000')
    # 지난 부팅의 pid 파일, 죽은 프로세스
    healthy()
    (driver_run / 'service.pid').write_text('71 boot-old\n'); (driver_run / 'apd.pid').write_text('99 boot-a\n')
    run(service='no', daemon='no')
    (driver_run / 'service.pid').unlink()
    run(service='no')
    # wlan0 이 없을 때: 지원 동글 있음, 쉬게 한 드라이버, 지원하지 않는 장치
    healthy()
    (net / 'wlan0/device').unlink(); (net / 'wlan0').rmdir()
    run(wlan='no', dongle='yes', driver_off=None)
    (driver_app / 'off.88x2bu').touch()
    run(dongle='yes', driver_off=None)
    (driver_app / 'off.8851bu').touch()
    run(dongle='yes', driver_off='yes')
    (dongle / 'idProduct').write_text('b812\n')
    run(dongle='yes', driver_off='yes')
    (dongle / 'idVendor').write_text('1d6b\n')
    run(dongle='no', driver_off=None)
    # 설치되지 않은 경우
    danpung_app.rmdir()
    run(danpung='no', danpung_mode=None)
    environment['DRIVER_APP'] = str(root / 'none')
    run(driver='no', wlan=None)
    assert not (root / 'executed').exists(), '드라이버 스크립트를 실행함'
print(f'{passed_count} danpung probe fixtures passed ({SHELL})')
