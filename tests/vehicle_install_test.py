"""Run the actual NEMESIS hooks in a temporary staging tree and count property reads."""
from pathlib import Path
import json
import os
import sys
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
from package_release import vehicle_images  # noqa: E402

SHELL = os.environ.get('TEST_SHELL') or shutil.which('sh') or 'C:/Program Files/Git/bin/sh.exe'


def check_image_trim(run, prepare, root):
    """내 차 모델과 전에 쓰던 차종의 이미지만 남고, 차종을 모르면 모두 남는다."""
    table = vehicle_images()
    trims = [trim for line in table.splitlines() for trim in line.split('|')[1].split()]
    assert len(trims) == 145

    def names(trim):
        return {f'cars/{trim}_{light}.webp' for light in 'abc'} | {f'wallpapers/{trim}_thumb.webp'}

    shared = {'wallpapers/moonlit_ridge.webp', 'wallpapers/hyundai_logo_thumb.webp', 'wallpapers/auto_thumb.webp', 'scenes/winter_night_1.webp'}

    def trim_with(vehicle, complete=True):
        box = root / 'trim'
        shutil.rmtree(box, ignore_errors=True)
        for folder in ('cars', 'wallpapers', 'scenes'):
            (box / folder).mkdir(parents=True)
        for name in shared.union(*map(names, trims)):
            (box / name).touch()
        if complete:
            (box / 'NEMESIS.data').touch()
        (box / 'vehicle-images.txt').write_text(table)
        (box / 'vehicle').write_text(vehicle)
        run(prepare, box)
        assert (box / 'vehicle').read_text() == vehicle
        return {path.relative_to(box).as_posix() for folder in ('cars', 'wallpapers', 'scenes') for path in (box / folder).iterdir()}

    everything = shared.union(*map(names, trims))
    dn8 = shared.union(*(names(trim) for trim in ('sonata_dn8_gas_modern', 'sonata_dn8_gas_premium', 'sonata_dn8_gas_inspiration',
                                                  'sonata_dn8_nline', 'sonata_dn8_dnh')))
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\n') == dn8
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\nsonata_dn8_dnh-auto\n') == dn8
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\nforest-glass\n') == dn8
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\nk3_bdpe_gt_b\n') == dn8 | names('k3_bdpe_gt')
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\nk3_bdpe_gt-auto\n') == dn8 | names('k3_bdpe_gt')
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\nk3_bdpe_gt-auto\n1-3-4\nwinter_noon_2\n') == dn8 | names('k3_bdpe_gt')
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\n\n1-3-4\n\n') == dn8
    assert trim_with('k5_dl3|dl3_2023_hev_a\n') == shared.union(*(names('dl3_2023_' + trim) for trim in ('hev', 'gas', 'turbo')))
    assert trim_with('|\n') == everything
    assert trim_with('unknown_model|x_a\n') == everything
    assert trim_with('sonata_dn8|sonata_dn8_dnh_a\n', complete=False) == everything


def main():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        stage = root / 'stage'
        stage.mkdir()
        db = root / 'packages.db'
        calls = root / 'calls'
        calls.touch()
        shell = Path(SHELL)
        prepare = (ROOT / 'package/scripts/identify-vehicle.sh').read_text()
        prepare = prepare.replace('db=/data/nemesis/packages.db', 'db="$TEST_ROOT/packages.db"')
        preserve = (ROOT / 'package/scripts/preserve-vehicle.sh').read_text()
        preserve = preserve.replace('stage=/data/local/tmp/nemesis/stage/Quick-Home-Launcher', 'stage="$TEST_ROOT/stage"')
        preserve = preserve.replace('apps=${APPS_FILE:-/data/data/io.github.skystory.quickhomelauncher/files/boot-apps.txt}', 'apps="$TEST_ROOT/boot-apps.txt"')
        preserve = preserve.replace('prefs=/data/data/io.github.skystory.quickhomelauncher/shared_prefs/home_ui.xml', 'prefs="$TEST_ROOT/home_ui.xml"')
        (stage / 'scripts').mkdir()
        (stage / 'scripts/identify-vehicle.sh').write_text(prepare)
        shutil.copyfile(ROOT / 'package/vehicle-map.txt', stage / 'vehicle-map.txt')
        probe = root / 'getprop'
        probe.write_bytes(b'#!/bin/sh\nprintf "read\\n" >> "$TEST_ROOT/calls"\nprintf "%s\\n" "$TEST_PRODUCT"\n')
        probe.chmod(0o755)
        files = root / 'files'
        files.mkdir()
        env = dict(os.environ, FILES_DIR=files.as_posix(), PATH=str(root) + os.pathsep + os.environ['PATH'],
                   TEST_ROOT=root.as_posix(), TEST_PRODUCT='DL3HEV22.KOR.0000.V039.001.260902')
        def run(hook, cwd):
            # Android 4.4 mksh has no printf builtin or stock printf executable.
            hook = 'printf() { echo "printf: not found" >&2; return 127; };\n' + hook
            subprocess.run([str(shell), '-c', hook], cwd=cwd, env=env, check=True)
        def reads():
            return len(calls.read_text().splitlines())
        run(prepare, stage)
        assert reads() == 1 and (stage / 'vehicle').read_text().strip() == 'k5_dl3|dl3_2023_hev-auto'
        run(prepare, stage)
        assert reads() == 1
        installed = root / 'old'
        installed.mkdir()
        (stage / 'vehicle').rename(installed / 'vehicle')
        db.write_text('Quick-Home-Launcher|QuickHomeLauncher|0|application\n')
        run(preserve, installed)
        run(prepare, stage)
        assert reads() == 1 and (stage / 'vehicle').read_bytes() == (installed / 'vehicle').read_bytes()
        (root / 'home_ui.xml').write_text('<map>\n    <string name="wallpaper">forest-glass</string>\n</map>\n')
        run(preserve, installed)
        run(prepare, stage)
        assert reads() == 1 and (stage / 'vehicle').read_text().splitlines() == [
            'k5_dl3|dl3_2023_hev-auto', 'forest-glass', '', '', '']
        # 업데이트해도 자동 배경 설정과 고정한 풍경이 남는다. 순서가 바뀌거나 이상한 값이 섞여도 자리는 그대로다
        (root / 'home_ui.xml').write_text('<map>\n    <int name="scene_moment" value="13" />\n    <string name="scene">winter_noon_2</string>\n'
                                          '    <set name="boot_apps_seen">\n        <string>com.a|3</string>\n    </set>\n'
                                          '    <string name="scene_options">1-3-4</string>\n    <string name="wallpaper">dl3_2023_hev-auto</string>\n</map>\n')
        run(preserve, installed)
        run(prepare, stage)
        assert (stage / 'vehicle').read_text().splitlines() == ['k5_dl3|dl3_2023_hev-auto', 'dl3_2023_hev-auto', '1-3-4', 'winter_noon_2', '']
        (root / 'home_ui.xml').write_text('<map>\n    <string name="scene_options">1-0-0</string>\n    <string name="scene">$(x)</string>\n</map>\n')
        run(preserve, installed)
        run(prepare, stage)
        assert (stage / 'vehicle').read_text().splitlines() == ['k5_dl3|dl3_2023_hev-auto', '', '1-0-0', '', '']
        # 켜 둔 설정만 옮긴다. 꺼 둔 것과 모르는 이름은 옮기지 않는다
        (root / 'home_ui.xml').write_text('<map>\n    <boolean name="clock_24_hour" value="false" />\n    <boolean name="auto_dismiss_safety" value="true" />\n'
                                          '    <boolean name="other" value="true" />\n    <boolean name="ap_stock" value="true" />\n</map>\n')
        run(preserve, installed)
        run(prepare, stage)
        assert (stage / 'vehicle').read_text().splitlines() == ['k5_dl3|dl3_2023_hev-auto', '', '', '', 'auto_dismiss_safety ap_stock']
        assert not (stage / 'boot-apps.txt').exists()
        (root / 'boot-apps.txt').write_text('com.a|5|1\n')
        run(preserve, installed)
        assert (stage / 'boot-apps.txt').read_text() == 'com.a|5|1\n'
        # 로그와 연결 시간도 옮긴다. 없는 것은 건너뛴다
        assert not (stage / 'events.log').exists()
        (files / 'events.log').write_text('기록\n')
        (files / 'connection-times.txt').write_text('2026-12-31 06:46|1.10.0|35|42|Android Auto|끔\n')
        run(preserve, installed)
        for name in ('events.log', 'connection-times.txt'):
            assert (stage / name).read_bytes() == (files / name).read_bytes()
        assert not (stage / 'events.log.1').exists()
        (stage / 'vehicle').unlink()
        run(prepare, stage)
        assert reads() == 1 and (stage / 'vehicle').read_text().strip() == '|'
        db.write_text('')
        (stage / 'vehicle').unlink()
        env['TEST_PRODUCT'] = 'DL3.KOR.ccNC.001.002.260813'
        run(prepare, stage)
        assert reads() == 2 and (stage / 'vehicle').read_text().strip() == '|'
        run(prepare, stage)
        assert reads() == 2
        (stage / 'vehicle').unlink()
        official = json.loads((ROOT / 'docs/official-kr-gen5w.json').read_text(encoding='utf-8'))
        defaults = dict(line.split('|', 1) for line in (stage / 'vehicle-map.txt').read_text().splitlines())
        for row in official:
            env['TEST_PRODUCT'] = row['software']
            run(prepare, stage)
            assert (stage / 'vehicle').read_text().strip() == defaults.get(row['software'].split('.')[0], '|'), row
            (stage / 'vehicle').unlink()
        assert reads() == 2 + len(official)
        env['TEST_PRODUCT'] = 'DN823HEV.KOR.S5W_M.V040.001.261103'
        run(prepare, stage)
        assert (stage / 'vehicle').read_text() == 'sonata_dn8|sonata_dn8_dnh-auto\n'
        (stage / 'vehicle').unlink()
        probe.write_bytes(b'#!/bin/sh\nprintf "read\\n" >> "$TEST_ROOT/calls"\nexit 1\n')
        run(prepare, stage)
        run(prepare, stage)
        assert reads() == 4 + len(official) and (stage / 'vehicle').read_text().strip() == '|'
        check_image_trim(run, prepare, root)
        print(f'PASS: {len(official)} official firmware rows, first install, retry, upgrade, legacy update and property failure, image trim')


if __name__ == '__main__':
    main()
