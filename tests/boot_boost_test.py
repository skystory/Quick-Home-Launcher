#!/usr/bin/env python3
"""부팅 서비스, root 실행 스크립트, 제거 훅의 되돌리기를 가짜 폴더에서 시험한다."""
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SHELL = shutil.which(os.environ.get('TEST_SHELL', 'mksh'))
RECEIVER = 'com.android.settings/com.android.settings.receivers.SearchReceiver'
WEATHER = 'com.hkmc.telematics.Weather/.Boot$Receiver'
PROGRAM = 'io.github.skystory.quickhomelauncher.BootBoostRoot'
passed = 0


def check(condition, name):
    global passed
    assert condition, name
    passed += 1


def car(folder, app_process='echo "result=done $3 $CLASSPATH $BOOTCLASSPATH $ANDROID_DATA"', pm='exit 0'):
    """설치 폴더·실행 폴더·가짜 명령을 만든다."""
    package, run_dir, commands = folder / 'package', folder / 'run', folder / 'commands'
    for made in (package / 'app', run_dir, commands):
        made.mkdir(parents=True)
    shutil.copytree(ROOT / 'package/bin', package / 'bin')
    shutil.copytree(ROOT / 'package/scripts', package / 'scripts')
    (package / 'app/QuickHomeLauncher.apk').write_text('apk')
    (folder / 'environment').write_text('export PATH /sbin\nexport BOOTCLASSPATH /system/framework/core.jar:/a b.jar\n')
    (folder / 'uptime').write_text('12.34 40.00\n')
    fake_commands = {
        'app_process': app_process,
        'pm': pm,
        'sh': f'exec {SHELL} "$@"',
        'sleep': f'echo "9.10 1.0" > "{folder}/uptime"',        # 한 번 기다리면 9초가 된 것으로
    }
    for name, body in fake_commands.items():
        command = commands / name
        command.write_text(f'#!{SHELL}\necho "{name} $*" >> "{folder}/calls"\n{body}\n')
        command.chmod(0o755)
    return package, run_dir, {
        'PATH': f'{commands}:/usr/bin:/bin', 'APP_PROCESS': str(commands / 'app_process'), 'RUN_DIR': str(run_dir),
        'ENVIRONMENT_FILE': str(folder / 'environment'), 'UPTIME_FILE': str(folder / 'uptime'), 'SETTINGS_FILE': str(folder / 'settings'), 'APPS_FILE': str(folder / 'boot-apps.txt')}


def run(script, environment, cwd, *arguments):
    return subprocess.run([SHELL, str(script), *arguments], env=environment, cwd=cwd, capture_output=True, text=True, timeout=30)


def calls(folder, name):
    log = folder / 'calls'
    return [line for line in log.read_text().splitlines() if line.startswith(name + ' ')] if log.exists() else []


def test_root_script(base):
    folder = base / 'run'
    package, run_dir, environment = car(folder)
    result = run(package / 'bin/boot-boost.sh', environment, '/', 'check')
    check(result.returncode == 0 and result.stdout.startswith('result=done check '), '출력 ' + result.stdout + result.stderr)
    check(calls(folder, 'app_process') == [f'app_process /system/bin {PROGRAM} check'], '실행할 클래스와 명령')
    check('/system/framework/core.jar:/a b.jar' in result.stdout and f'{run_dir}/var' in result.stdout, '빠진 환경 값 채우기')
    check((run_dir / 'var/dalvik-cache').is_dir(), '따로 쓰는 dex 폴더')
    (package / 'app/QuickHomeLauncher.apk').unlink()
    check('result=fail' in run(package / 'bin/boot-boost.sh', environment, '/', 'check').stdout, 'APK 없음')
    boot_log = run(package / 'bin/boot-boost.sh', environment, '/', 'boot').stdout
    check(re.fullmatch(r'부팅 뒤 [\d.]+초, 시계 \d{4}-\d\d-\d\d \d\d:\d\d:\d\d, result=fail APK 가 없습니다\n', boot_log), '부팅 때는 때를 앞에 ' + boot_log)


def test_boot_service(base):
    cases = (                                   # 이름, 설정, 되돌릴 기록, 부팅 뒤 시간, 실행 횟수
        ('꺼짐', None, None, '12.0 1.0', 0),
        ('모두 끔', '#changed\nboot-bluetooth=0\nboot-slow=0\nboot-quiet=settings\n', None, '12.0 1.0', 0),
        ('블루투스', 'default-home=1\nboot-bluetooth=1\nboot-slow=0\n', None, '12.0 1.0', 1),
        ('천천히', 'boot-bluetooth=0\nboot-slow=1\n', None, '12.0 1.0', 1),
        ('비슷한 이름', 'boot-bluetooth=10\nboot-slow-list=1\n', None, '12.0 1.0', 0),
        ('일찍 불림', 'boot-bluetooth=1\n', None, '3.05 1.0', 1),
        ('늦게 불림', 'boot-bluetooth=1\n', None, '300.5 1.0', 0),
        ('되돌릴 것만 남음', None, WEATHER + '=0\n', '12.0 1.0', 1))
    for name, config, record, uptime, expected in cases:
        folder = base / ('service ' + name)
        package, run_dir, environment = car(folder)
        (folder / 'uptime').write_text(uptime + '\n')
        if config is not None:
            (folder / 'settings').write_text(config)
        if record is not None:
            (run_dir / 'slow-receivers').write_text(record)
        result = run(package / 'bin/boot-service.sh', environment, '/')
        started = calls(folder, 'app_process')
        check(result.returncode == 0, '부팅 서비스 종료 코드 ' + name + result.stderr)
        check(started == [f'app_process /system/bin {PROGRAM} boot'] * expected, '부팅 서비스 실행 ' + name)
        check(len(calls(folder, 'sleep')) == (1 if name == '일찍 불림' else 0), '기다림 ' + name)


def test_uninstall_hook(base):
    clear = 'rm -f "$RUN_DIR/quiet-receivers" "$RUN_DIR/slow-receivers"'
    cases = (                                   # 이름, app_process, pm, 기록 있음, pm 횟수, 기록이 남는가
        ('기록 없음', clear, 'exit 0', False, 0, False),
        ('되돌림', clear, 'exit 0', True, 0, False),
        ('자바 실패', 'exit 1', 'exit 0', True, 2, False),
        ('둘 다 실패', 'exit 1', 'exit 1', True, 2, True))
    for name, app_process, pm, has_records, pm_calls, left in cases:
        folder = base / ('hook ' + name)
        package, run_dir, environment = car(folder, app_process, pm)
        records = [run_dir / 'quiet-receivers', run_dir / 'slow-receivers']
        if has_records:
            records[0].write_text(RECEIVER + '\n')
            records[1].write_text(WEATHER + '=0\n')
        result = run('scripts/preserve-vehicle.sh', environment, package)
        check(result.returncode == 0, '훅은 제거를 막지 않음 ' + name + result.stderr)
        check(len(calls(folder, 'app_process')) == (1 if has_records else 0), '되돌리기 실행 ' + name)
        check(calls(folder, 'pm') == ['pm enable ' + RECEIVER, 'pm enable ' + WEATHER][:pm_calls], 'pm 으로 되돌리기 ' + name)
        check([record.exists() for record in records] == [left, left], '기록 ' + name)


def test_default_home(base):
    cases = (                                   # 이름, 설정, app_process, 실행 횟수
        ('설정 파일 없음', None, 'echo "result=done"', 1),
        ('켜짐', 'default-home=1\n', 'echo "result=done"', 1),
        ('꺼짐', 'system-info=1\ndefault-home=0\n', 'echo "result=done"', 0),
        ('실패', 'default-home=1\n', 'echo "result=fail"; exit 1', 1))
    for name, settings, app_process, expected in cases:
        folder = base / ('home ' + name)
        package, _, environment = car(folder, app_process)
        if settings is not None:
            (folder / 'settings').write_text(settings)
        result = run('scripts/set-home.sh', environment, package)
        check(result.returncode == 0, '설치를 막지 않음 ' + name)
        check(calls(folder, 'app_process') == ['app_process /system/bin io.github.skystory.quickhomelauncher.HomeRoot home-use'] * expected, '기본 홈 ' + name)


def test_app_list_button(base):
    folder = base / 'button'
    package, _, environment = car(folder)
    check(run(package / 'bin/open-app-list.sh', environment, '/').returncode == 1, 'am 이 없으면 실패를 알림')
    command = folder / 'commands/am'
    command.write_text(f'#!{SHELL}\necho "am $*" >> "{folder}/calls"\necho Starting\n')
    command.chmod(0o755)
    result = run(package / 'bin/open-app-list.sh', environment, '/')
    check(result.returncode == 0 and result.stdout.count('\n') == 1, '한 줄만 보임')
    check(calls(folder, 'am') == ['am start -n io.github.skystory.quickhomelauncher/.QuickHomeLauncher --ez slow_apps true'], '여는 화면')


with tempfile.TemporaryDirectory() as temporary:
    test_root_script(Path(temporary))
    test_boot_service(Path(temporary))
    test_uninstall_hook(Path(temporary))
    test_default_home(Path(temporary))
    test_app_list_button(Path(temporary))
print(f'{passed} boot boost script cases passed ({SHELL})')
