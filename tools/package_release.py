#!/usr/bin/env python3
"""NEMESIS 패키지 ZIP 과 USB 설치 ZIP 을 dist/ 에 만들고 결과물을 다시 열어 확인한다.

tools/build_app.py 가 서명한 APK 를 만든 뒤 자동으로 실행한다. 따로 실행해도 된다."""
import hashlib
import io
import json
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP_ID = 'io.github.skystory.quickhomelauncher'            # Android 앱 ID. 하이픈을 쓸 수 없어 패키지 ID 와 다르다
PACKAGE_ID = 'Quick-Home-Launcher'                     # NEMESIS 패키지 ID
APK_FILE = ROOT / 'app/out/QuickHomeLauncher.apk'
IMAGE_DIR = ROOT / 'app/res/drawable-nodpi'
IMAGE_PREFIX = 'wallpaper_'
SCENE_IMAGES = ROOT / 'app/scene-images.zip'    # 풍경(scenes/), 투명 차 이미지(cars/), 차종 메뉴 그림(wallpapers/)
PHOTO_CREDITS = ROOT / 'docs/PHOTO-CREDITS.md'
DIST_DIR = ROOT / 'dist'
FIXED_TIME = (2026, 12, 27, 0, 0, 0)                 # 같은 입력이면 같은 ZIP 이 나오게
SCRIPT_NAMES = ('scripts/identify-vehicle.sh', 'scripts/preserve-vehicle.sh', 'bin/danpung-status.sh', 'bin/save-log.sh',
                'bin/system-survey.sh', 'bin/boot-boost.sh', 'bin/boot-service.sh',
                'bin/open-app-list.sh', 'scripts/set-home.sh')
METADATA_LIMITS = {'short-desc': 64, 'changelog': 64, 'detailed-desc': 256}     # 넘으면 NEMESIS 가 설치를 거부한다(글자 수)

ICON_MAX_BYTES = 256 * 1024                                                  # 스토어는 아이콘이 없거나 이보다 크면 거부한다


def build_zip(entries):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, 'w') as archive:
        for name, data in entries.items():
            info = zipfile.ZipInfo(name, FIXED_TIME)
            info.create_system = 3                     # 유닉스 권한을 남긴다
            info.external_attr = (0o100755 if name.endswith('.sh') else 0o100644) << 16
            info.compress_type = zipfile.ZIP_STORED if name.endswith(('.apk', '.zip', '.webp')) else zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    return buffer.getvalue()


def metadata_value(metadata, key):
    return re.search(rf'^{re.escape(key)}="?(.*?)"?$', metadata, re.M).group(1)


def check_metadata(metadata):
    for key, limit in METADATA_LIMITS.items():
        length = len(metadata_value(metadata, key))
        if length > limit:
            raise SystemExit(f'package/NEMESIS.data 의 {key} 가 {length}자입니다. {limit}자까지 쓸 수 있습니다')
    icon_name = metadata_value(metadata, 'favicon')
    icon_data = (ROOT / 'package' / icon_name).read_bytes()
    if not icon_data.startswith((b'\x89PNG', b'\xff\xd8')) or len(icon_data) > ICON_MAX_BYTES:
        raise SystemExit(f'package/{icon_name} 은 256KB 이하의 PNG 또는 JPEG 여야 합니다')


def check_settings(metadata):
    """NEMESIS 설정 정의에 틀린 곳이 있으면 패키지 전체가 설치되지 않는다(examples/package-settings/README.md 의 규칙)."""
    sections = [dict(line.split('=', 1) for line in block.split('\n')[1:] if '=' in line)
                for block in re.split(r'\n(?=\[)', metadata) if block.startswith('[setting.')]
    keys = [setting['key'] for setting in sections]
    assert len(keys) == len(set(keys)) and all(re.fullmatch(r'[A-Za-z0-9_][A-Za-z0-9_-]{0,31}', key) for key in keys), keys
    by_key = dict(zip(keys, sections))
    for key, setting in by_key.items():
        assert setting['type'] in ('checkbox', 'multi', 'info', 'button', 'page') and 0 < len(setting['title']) <= 64, key
        assert len(setting.get('summary', '')) <= 256 and len(setting.get('button', '')) <= 16, key
        assert setting.get('applies', 'now') in ('now', 'restart') and setting.get('default', '0') in ('0', '1'), key
        assert 'page' not in setting or by_key[setting['page']]['type'] == 'page', key
        assert setting['type'] != 'button' or setting['run'] in SCRIPT_NAMES, key
        if 'show-if' in setting:
            assert setting['show-if'].split('=')[0] in by_key, key
    source = (ROOT / 'app/src/io/github/skystory/quickhomelauncher')
    for key in re.findall(r'_?[A-Z_]+ = "([a-z-]+)"', (source / 'PackageSettings.java').read_text(encoding='utf-8')):
        assert key in by_key, f'앱이 읽는 설정이 NEMESIS.data 에 없습니다: {key}'
    quiet_words = [choice.split(':')[0] for choice in by_key['boot-quiet']['choices'].split('|')]
    receivers = re.findall(r'"com\.android\.(\w+)/com\.android\.\w+\.receivers\.SearchReceiver"', (source / 'BootBoostRoot.java').read_text(encoding='utf-8'))
    assert quiet_words == receivers, (quiet_words, receivers)
    assert all(len(line.encode()) <= 1000 for line in metadata.split('\n'))


def catalog_images():
    """배경 목록이 쓰는 모든 이미지 파일 이름(Wallpaper.imageName 과 같은 규칙)"""
    catalog = json.loads((ROOT / 'app/assets/wallpapers.json').read_text(encoding='utf-8'))
    names = set()

    def add(node):
        if node.get('image'):
            name = node['image'].replace('-', '_')
            names.add(f'{name}_thumb.webp')
            if 'children' not in node and 'car' not in node:         # 고정 배경만 큰 이미지를 그대로 쓴다
                names.add(f'{name}.webp')
        for child in node.get('children', ()):
            add(child)

    add(catalog['defaults'])
    for brand in catalog['brands']:
        add(brand)
    return names


def scene_images():
    """자동 배경 목록이 쓰는 모든 이미지 파일 이름(AutoScene 과 같은 규칙)"""
    scenes = json.loads((ROOT / 'app/assets/scenes.json').read_text(encoding='utf-8'))
    return {f"scenes/{scene['id']}.webp" for scene in scenes['scenes']} | {f'cars/{image}.webp' for image in scenes['cars']}


def vehicle_images():
    """설치 훅이 다른 모델의 이미지를 지울 때 보는 표. 한 줄에 '모델|트림 트림 …'"""
    catalog = json.loads((ROOT / 'app/assets/wallpapers.json').read_text(encoding='utf-8'))
    return ''.join(f"{model['id']}|{' '.join(trim['car'] for trim in model['children'])}\n"
                   for brand in catalog['brands'] for model in brand['children'])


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
            built_in = {Path(name).name[len(IMAGE_PREFIX):] for name in apk.namelist() if Path(name).name.startswith(IMAGE_PREFIX) and name.endswith('.webp')}
            assert built_in == {'horizon.webp', 'horizon_thumb.webp'}, built_in
            assert any(name.startswith('META-INF/') and name.endswith('.RSA') for name in apk.namelist()), 'v1 서명 없음'
        separate = {name.split('/', 1)[1] for name in package.namelist() if name.startswith('wallpapers/')}
        assert not separate & built_in and separate | built_in == catalog_images(), sorted((separate | built_in) ^ catalog_images())[:5]
        moving = {name for name in package.namelist() if name.startswith(('scenes/', 'cars/'))}
        assert moving == scene_images(), sorted(moving ^ scene_images())[:5]
        trims = [trim for line in package.read('vehicle-images.txt').decode().splitlines() for trim in line.split('|')[1].split()]
        assert len(trims) == len(set(trims)) and {f'cars/{trim}_{light}.webp' for trim in trims for light in 'abc'} == {name for name in moving if name.startswith('cars/')}
        assert package.getinfo('app/QuickHomeLauncher.apk').file_size < 6 * 1024 * 1024, '앱에 배경 이미지가 들어갔습니다'
    assert metadata_value(metadata, 'id') == PACKAGE_ID
    assert metadata_value(metadata, 'package') == APP_ID


def main():
    metadata = (ROOT / 'package/NEMESIS.data').read_text(encoding='utf-8')
    check_metadata(metadata)
    check_settings(metadata)
    version = metadata_value(metadata, 'package-version')
    package_entries = {'NEMESIS.data': metadata.encode(), 'app/QuickHomeLauncher.apk': APK_FILE.read_bytes()}
    for name in SCRIPT_NAMES + ('vehicle-map.txt', metadata_value(metadata, 'favicon')):
        package_entries[name] = (ROOT / 'package' / name).read_bytes()
    for image in sorted(IMAGE_DIR.glob(f'{IMAGE_PREFIX}*.webp')):
        name = image.name[len(IMAGE_PREFIX):]
        if name not in ('horizon.webp', 'horizon_thumb.webp'):          # 앱에 들어 있는 기본 배경
            package_entries[f'wallpapers/{name}'] = image.read_bytes()
    with zipfile.ZipFile(SCENE_IMAGES) as images:
        package_entries.update({name: images.read(name) for name in sorted(images.namelist())})
    package_entries['vehicle-images.txt'] = vehicle_images().encode()
    package_entries['PHOTO-CREDITS.md'] = PHOTO_CREDITS.read_bytes()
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

    DIST_DIR.mkdir(exist_ok=True)
    for zip_name, zip_data in ((f'{PACKAGE_ID}-{version}-nemesis.zip', package_data), (f'{PACKAGE_ID}-{version}-usb.zip', usb_data)):
        (DIST_DIR / zip_name).write_bytes(zip_data)
        print(f'dist/{zip_name}  sha256 {hashlib.sha256(zip_data).hexdigest()}')


if __name__ == '__main__':
    main()
