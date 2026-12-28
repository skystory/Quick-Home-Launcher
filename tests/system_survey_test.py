#!/usr/bin/env python3
"""system-survey.sh 를 가짜 명령으로 실행해 이어 쓰기, 멈춘 명령 건너뛰기, 없는 명령 처리를 확인한다."""
import os
import subprocess
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / 'package/bin/system-survey.sh'
SHELL = os.environ.get('TEST_SHELL', 'mksh')
passed_count = 0


def expect(condition, title):
    global passed_count
    assert condition, title
    passed_count += 1


with tempfile.TemporaryDirectory() as temp:
    root = Path(temp)
    commands, debug, values = root / 'bin', root / 'debug', root / 'values'
    for folder in (commands, debug / 'clk', values):
        folder.mkdir(parents=True)
    for command in ('cat', 'ls', 'sleep'):             # 차량 toolbox 에 있는 명령만 쓸 수 있게 한다
        (commands / command).symlink_to(f'/bin/{command}')
    fake_commands = {'df': 'echo "/data 4G 1G"', 'service': 'echo "0 phone: [x]"',
                     'dumpsys': 'case $1 in battery) exec sleep 30;; cpuinfo) echo "Load: 1.0";; *) exit 3;; esac'}
    for name, body in fake_commands.items():
        (commands / name).write_text(f'#!/bin/sh\n{body}\n')
        (commands / name).chmod(0o755)
    (debug / 'clk/clk_summary').write_text('cpu 1400000000\n')
    (values / 'temp').write_text('51000\n둘째 줄\n')
    (values / 'with space').write_text('7')            # 줄바꿈이 없는 값
    report, denied = root / 'survey.log', root / 'denied.txt'
    denied.write_text(f'{values}/temp\n{values}/with space\n{values}/none\n')
    shell_path = subprocess.check_output(['sh', '-c', f'command -v {SHELL}'], text=True).strip()
    environment = dict(PATH=str(commands), DEBUG_ROOT=str(debug), COMMAND_LIMIT_SECONDS='1')

    def run(report_path):
        return subprocess.run([shell_path, str(SCRIPT), str(report_path), str(denied)], env=environment, capture_output=True, text=True, timeout=20)

    expect(run(root / 'none').stdout == 'result=no-source\n', '조사 파일이 없음')
    expect(not (root / 'none').exists(), '없는 파일을 만들지 않음')
    report.write_text('앱에서 읽은 부분\n')
    started = time.monotonic()
    completed = run(report)
    elapsed = time.monotonic() - started
    text = report.read_text()
    expect(completed.stdout == 'result=done\n' and completed.returncode == 0, completed)
    expect(text.startswith('앱에서 읽은 부분\n'), '앞부분을 지우지 않음')
    expect(f'{values}/temp = 51000\n' in text and f'{values}/with space = 7\n' in text, '값 읽기')
    expect(f'{values}/none = (빈 값 또는 읽지 못함)' in text, '없는 값')
    expect('== [root] service list ==\n0 phone: [x]' in text and 'Load: 1.0' in text, '명령 출력')
    expect('== [root] dumpsys battery ==\n(종료 코드 137)' in text and elapsed < 4, f'멈춘 명령 건너뛰기 {elapsed}')
    expect('dumpsys sensorservice ==\n(종료 코드 3)' in text, '실패한 명령')
    expect('cpu 1400000000' in text and 'suspend_stats' not in text, '있는 debug 파일만')
    expect(text.rstrip().endswith('== [root] 끝 =='), '끝까지 실행')
    expect(sorted(path.name for path in root.iterdir()) == ['bin', 'debug', 'denied.txt', 'survey.log', 'values'], '다른 파일을 만들지 않음')
print(f'{passed_count} system survey cases passed ({SHELL})')
