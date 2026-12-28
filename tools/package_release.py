#!/usr/bin/env python3
"""NEMESIS 패키지 ZIP 과 USB 설치 ZIP 을 만들고 결과물을 다시 열어 확인한다.

사용: python3 tools/package_release.py   (먼저 android-launcher/build.sh 로 APK 를 만든다)"""
import hashlib
import io
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP_ID = 'io.github.skystory.quickhomelauncher'            # Android 앱 ID. 하이픈을 쓸 수 없어 패키지 ID 와 다르다
PACKAGE_ID = 'Quick-Home-Launcher'                     # NEMESIS 패키지 ID
APK_FILE = ROOT / 'android-launcher/out/QuickHomeLauncher.apk'
FIXED_TIME = (2026, 12, 27, 0, 0, 0)                 # 같은 입력이면 같은 ZIP 이 나오게
SCRIPT_NAMES = ('scripts/identify-vehicle.sh', 'scripts/preserve-vehicle.sh', 'bin/danpung-status.sh', 'bin/save-log.sh')


def build_zip(entries):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as archive:
        for name, data in entries.items():
            info = zipfile.ZipInfo(name, FIXED_TIME)
            info.create_system = 3                     # 유닉스 권한을 남긴다
            info.external_attr = (0o100755 if name.endswith('.sh') else 0o100644) << 16
            info.compress_type = zipfile.ZIP_STORED if name.endswith(('.apk', '.zip')) else zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    return buffer.getvalue()


def metadata_value(metadata, key):
    return re.search(rf'^{re.escape(key)}="?(.*?)"?$', metadata, re.M).group(1)


def verify(package_data, metadata, version):
    """배포물에 필요한 것이 들어 있고 버전·서명·줄바꿈이 맞는지 확인한다."""
    with zipfile.ZipFile(io.BytesIO(package_data)) as package:
        assert package.testzip() is None
        for name in SCRIPT_NAMES:
            assert (package.getinfo(name).external_attr >> 16) & 0o777 == 0o755, name
            assert b'\r' not in package.read(name), name
        with zipfile.ZipFile(io.BytesIO(package.read('app/QuickHomeLauncher.apk'))) as apk:
            manifest = apk.read('AndroidManifest.xml')
            for text in (APP_ID, version, 'io.github.skystory.quickhomelauncher.QuickHomeLauncher'):
                assert text.encode('utf-16le') in manifest or text.encode() in manifest, text
            assert any(name.startswith('META-INF/') and name.endswith('.RSA') for name in apk.namelist()), 'v1 서명 없음'
    assert metadata_value(metadata, 'id') == PACKAGE_ID
    assert metadata_value(metadata, 'package') == APP_ID
    assert len(metadata_value(metadata, 'short-desc')) <= 64
    assert len(metadata_value(metadata, 'detailed-desc')) <= 256


def main():
    metadata = (ROOT / 'package/NEMESIS.data').read_text(encoding='utf-8')
    version = metadata_value(metadata, 'package-version')
    package_entries = {'NEMESIS.data': metadata.encode(), 'app/QuickHomeLauncher.apk': APK_FILE.read_bytes()}
    for name in SCRIPT_NAMES + ('vehicle-map.txt',):
        package_entries[name] = (ROOT / 'package' / name).read_bytes()
    package_data = build_zip(package_entries)
    verify(package_data, metadata, version)

    package_path = f'packages/{PACKAGE_ID}.zip'
    usb_metadata = f'''[nemesis]
version=1.1
type=list
os="any"
models="any"

[package.0]
path={package_path}
name={metadata_value(metadata, 'name')}
short-desc="{metadata_value(metadata, 'short-desc')}"
'''
    usb_readme = f'''Quick-Home-Launcher {version}

1. 이 ZIP 을 FAT32 USB 최상위에 풀고 정차 상태에서 NEMESIS 로 설치합니다.
2. 홈 버튼을 누르고 Quick-Home-Launcher를 고른 뒤 '항상'을 누릅니다.

필요: NEMESIS 1.17.1 이상. 동글 상태 표시는 단풍과 단풍전용와이파이드라이버가 있을 때 동작합니다.
실차 확인 전입니다.
'''
    usb_data = build_zip({'NEMESIS.data': usb_metadata.encode(), 'README.txt': usb_readme.encode(), package_path: package_data})

    release_dir = ROOT / 'releases' / version
    release_dir.mkdir(parents=True, exist_ok=True)
    checksums = ''
    for name, data in ((f'Quick-Home-Launcher-{version}-NEMESIS.zip', package_data), (f'Quick-Home-Launcher-{version}-USB.zip', usb_data)):
        (release_dir / name).write_bytes(data)
        checksums += f'{hashlib.sha256(data).hexdigest()}  {name}\n'
    (release_dir / 'SHA256SUMS').write_text(checksums)
    print(checksums, end='')


if __name__ == '__main__':
    main()
