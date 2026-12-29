"""차종표, 설치 식별자, 메뉴 및 실제 WebP 리소스의 관계를 검사한다."""
import json
import zipfile
from pathlib import Path
from struct import unpack_from

ROOT = Path(__file__).resolve().parents[1]
CATALOG_DIR = ROOT / 'docs'


# 승용 배경을 만들지 않은 상용차. 설치 때 차종 배경을 지정하지 않는다
COMMERCIAL_PRODUCTS = {
    'DEEVPBV', 'DEPBV_E_22', 'EU_22', 'GZ', 'GZ22', 'GZNT', 'GZNT22', 'HR24', 'HR26', 'HREV22', 'HREV24', 'HREV26',
    'HR_E_22', 'HR_E_24', 'PU24', 'PU26', 'PUEV22', 'PUEV24', 'PUEV26', 'PU_E_22', 'PU_E_24',
}


def dimensions(data):
    """WebP 파일 내용에서 가로·세로를 읽는다."""
    data = data[:32]
    if data[:4] != b'RIFF' or data[8:12] != b'WEBP':
        raise ValueError('WebP 가 아닙니다')
    if data[12:16] == b'VP8 ' and data[23:26] == b'\x9d\x01\x2a':
        return unpack_from('<HH', data, 26)
    if data[12:16] == b'VP8X':
        return tuple(int.from_bytes(data[i:i + 3], 'little') + 1 for i in (24, 27))
    if data[12:16] == b'VP8L' and data[20] == 47:
        size, = unpack_from('<I', data, 21)
        return (size & 16383) + 1, ((size >> 14) & 16383) + 1
    raise ValueError('WebP 크기를 읽을 수 없습니다')


def check():
    def load(path):
        return json.loads(path.read_text(encoding='utf-8'))

    catalog = load(ROOT / 'app/assets/wallpapers.json')
    scenes = load(ROOT / 'app/assets/scenes.json')
    folder = ROOT / 'app/res/drawable-nodpi'
    images = zipfile.ZipFile(ROOT / 'app/scene-images.zip')
    models = {}
    owners = {}
    ids = set()

    def add(node):
        key = node['id']
        if key in ids:
            raise ValueError('중복 메뉴 ID ' + key)
        ids.add(key)

    for brand in catalog['brands']:
        add(brand)
        assert dimensions((folder / ('wallpaper_' + brand['image'] + '_thumb.webp')).read_bytes()) == (240, 86)
        titles = [m['title'].casefold() for m in brand['children']]
        assert titles == sorted(titles), brand['id']
        for model in brand['children']:
            add(model)
            key = model['id']
            models[key] = brand['id']
            for trim in model['children']:
                add(trim)
                car = trim['car']
                assert trim['id'] == car + '-auto' and trim['image'] == car, trim
                owners[car] = key
                assert dimensions(images.read(f'wallpapers/{car}_thumb.webp')) == (360, 129), car
                for light in 'abc':
                    left, top, brightest = scenes['cars'][f'{car}_{light}']
                    width, height = dimensions(images.read(f'cars/{car}_{light}.webp'))
                    assert left >= 0 and top >= 0 and left + width <= 1920 and top + height <= 720 and 0 < brightest <= 1, (car, light)
            assert owners.get(model['image']) == key, key
    assert {name for name in scenes['cars']} == {f'{car}_{light}' for car in owners for light in 'abc'}
    moments = {}
    for scene in scenes['scenes']:
        assert dimensions(images.read(f"scenes/{scene['id']}.webp")) == (1920, 720) and scene['light'] in 'abc', scene
        moments.setdefault((scene['season'], scene['time']), []).append(scene['id'])
    assert set(moments) == {(season, time) for season in range(4) for time in range(4)} and min(map(len, moments.values())) >= 2
    expected = ({f'cars/{name}.webp' for name in scenes['cars']} | {f"scenes/{scene['id']}.webp" for scene in scenes['scenes']}
                | {f'wallpapers/{car}_thumb.webp' for car in owners})
    assert set(images.namelist()) == expected, sorted(set(images.namelist()) ^ expected)[:5]
    fixed = {'wallpaper_' + p['image'].replace('-', '_') + suffix + '.webp'
             for p in catalog['defaults']['children'] if 'car' not in p for suffix in ('', '_thumb')}
    fixed.add('wallpaper_auto_thumb.webp')
    fixed.update('wallpaper_' + brand['image'] + '_thumb.webp' for brand in catalog['brands'])
    actual = {p.name for p in folder.glob('wallpaper_*.webp')}
    assert actual == fixed, sorted(actual ^ fixed)
    mapped = {}
    for line in (ROOT / 'package/vehicle-map.txt').read_text().splitlines():
        code, model, background = line.split('|')
        assert code not in mapped and background.endswith('-auto') and owners[background[:-len('-auto')]] == model, line
        mapped[code] = model
    rows = load(CATALOG_DIR / 'official-kr-gen5w.json')
    assert not COMMERCIAL_PRODUCTS.intersection(mapped), '상용 모델이 설치 매핑에 남아 있습니다'
    rows = [row for row in rows if row['software'].split('.')[0] not in COMMERCIAL_PRODUCTS]
    missing = []
    for row in rows:
        code = row['software'].split('.')[0]
        if code not in mapped:
            missing.append(code)
        else:
            assert models[mapped[code]] == row['brand'], row
    print(f"차종 {len(models)}개, 트림 {len(owners)}개, 풍경 {len(scenes['scenes'])}장, 공식 펌웨어 행 {len(rows)-len(missing)}/{len(rows)} 연결")
    return sorted(set(missing))


if __name__ == '__main__':
    missing = check()
    if missing:
        raise SystemExit('외관 제작 또는 연결 대기: ' + ', '.join(missing))
