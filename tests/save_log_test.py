#!/usr/bin/env python3
"""save-log.sh 를 가짜 /storage 로 실행해 실제로 마운트된 USB 에만 저장하는지 확인한다."""
import os
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / 'package/bin/save-log.sh'
SHELL = os.environ.get('TEST_SHELL', 'mksh')
FILE_NAME = 'launcher-20261227-234601.log'
passed_count = 0

with tempfile.TemporaryDirectory() as temp:
    root = Path(temp)
    storage, commands, mount_table = root / 'storage', root / 'bin', root / 'mounts'
    commands.mkdir()
    for command in ('cat', 'mkdir', 'sync'):           # 차량 toolbox 에 있는 명령만 쓸 수 있게 한다
        (commands / command).symlink_to(f'/bin/{command}')
    for number in range(4):
        (storage / f'usb{number}').mkdir(parents=True)
    source = root / 'export.log'
    source.write_text('머리말\n기록\n')
    shell_path = subprocess.check_output(['sh', '-c', f'command -v {SHELL}'], text=True).strip()
    environment = dict(PATH=str(commands), STORAGE_ROOT=str(storage), MOUNT_TABLE=str(mount_table))

    def run(expected_result, *mounted, source_path=source, file_name=FILE_NAME, option=()):
        global passed_count
        mount_table.write_text('rootfs / rootfs ro 0 0\n' + ''.join(f'/dev/block/sda1 {storage}/{name} vfat rw 0 0\n' for name in mounted))
        completed = subprocess.run([shell_path, str(SCRIPT), str(source_path), file_name, *option], env=environment, capture_output=True, text=True, timeout=10)
        reply = dict(line.split('=', 1) for line in completed.stdout.splitlines())
        assert completed.returncode == 0 and reply.get('result') == expected_result, (completed, reply)
        passed_count += 1
        return reply

    run('no-usb')
    assert not any(storage.rglob('*.log')), '마운트되지 않은 폴더에 저장함'
    # 자동 저장은 전에 로그를 저장한 USB 에만 쓴다
    run('no-folder', 'usb0', option=['auto'])
    run('no-usb', option=['auto'])
    assert not any((storage / 'usb0').iterdir()), '다른 USB 에 폴더를 만듦'
    reply = run('saved', 'usb0')
    assert reply['path'] == f'usb0/Quick-Home-Launcher-logs/{FILE_NAME}'
    assert (storage / reply['path']).read_text() == source.read_text()
    assert run('saved', 'usb0', file_name='second.log')['path'].endswith('second.log')
    assert (storage / f'usb0/Quick-Home-Launcher-logs/{FILE_NAME}').exists(), '앞서 저장한 로그가 사라짐'
    assert run('saved', 'usb0', file_name='auto.log', option=['auto'])['path'].endswith('auto.log')
    assert run('saved', 'usb3', 'usb0', file_name='auto.log', option=['auto'])['path'].startswith('usb0/')
    run('no-folder', 'usb3', option=['auto'])
    assert run('saved', 'usb2')['path'].startswith('usb2/')
    # 쓸 수 없는 USB 는 건너뛰고 다음 USB 에 저장한다(폴더 자리에 파일이 있어 쓰기가 실패하는 경우)
    (storage / 'usb1/Quick-Home-Launcher-logs').write_text('파일')
    run('write-failed', 'usb1')
    assert run('saved', 'usb1', 'usb3')['path'].startswith('usb3/')
    run('no-source', 'usb0', source_path=root / 'none')
    assert source.exists()
print(f'{passed_count} save log cases passed ({SHELL})')
