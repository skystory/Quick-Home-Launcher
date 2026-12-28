#!/usr/bin/env python3
"""Execute the real safety request shell: immediate success and hung sender deadline."""
import os
from pathlib import Path
import subprocess
import tempfile
import time

cmd = subprocess.check_output(['java', '-cp', os.environ['TEST_CLASSES'], 'io.github.skystory.quickhomelauncher.StartupNoticeCheck', 'command'], text=True)
shell = os.environ.get('TEST_SHELL', '/bin/sh')
with tempfile.TemporaryDirectory() as temp:
    fake = Path(temp) / 'service'
    env = dict(os.environ, PATH=temp + ':' + os.environ['PATH'])
    fake.write_text('#!/bin/sh\necho "Result: Parcel(00000000)"\n'); fake.chmod(0o755)
    start = time.monotonic()
    result = subprocess.run([shell, '-c', cmd], env=env, capture_output=True, text=True, timeout=5)
    elapsed = time.monotonic() - start
    assert result.returncode == 0 and elapsed < 1.0, (result, elapsed)
    print(f'Successful sender exits immediately: {elapsed:.3f}s')
    fake.write_text('#!/usr/bin/python3\nimport time\ntime.sleep(20)\n')
    start = time.monotonic()
    result = subprocess.run([shell, '-c', cmd], env=env, capture_output=True, text=True, timeout=5)
    elapsed = time.monotonic() - start
    assert result.returncode != 0 and 2.8 < elapsed < 4.5, (result, elapsed)
    print(f'Hung private sender stopped: {elapsed:.3f}s')
    # 단풍의 "시동 안내 자동 확인"이 켜져 있으면 보내지 않고, 꺼져 있으면 보낸다
    danpung_dir = Path(temp) / 'danpung'; danpung_dir.mkdir()
    danpung_command = cmd.replace('/data/nemesis/apps/danpung', str(danpung_dir))
    fake.write_text('#!/bin/sh\necho "Result: Parcel(00000000)"\n')
    getprop = Path(temp) / 'getprop'
    for enabled, expected_text in (('1', 'skip danpung'), ('0', 'Parcel'), ('', 'Parcel')):
        getprop.write_text(f'#!/bin/sh\necho "{enabled}"\n'); getprop.chmod(0o755)
        result = subprocess.run([shell, '-c', danpung_command], env=env, capture_output=True, text=True, timeout=5)
        assert expected_text in result.stdout and (enabled != '1' or 'Parcel' not in result.stdout), (enabled, result)
    print('Danpung startup confirmation is not duplicated')
