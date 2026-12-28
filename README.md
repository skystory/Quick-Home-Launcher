# Quick-Home-Launcher

Gen5W 헤드유닛(Android 4.4)용 가로 홈 런처입니다. **단풍(danpung)**과 **단풍전용와이파이드라이버(Danpung-Only-WiFidriver)**의 동글·핫스팟·Android Auto 연결 상태를 홈 화면에 표시합니다.

현재 버전: **1.1.1** (versionCode 111). DN8 하이브리드(DN823HEV) 실차에서 설치, 동글 인식, Android Auto 연결 표시, 로그 USB 저장을 확인했습니다. 시동을 껐다 켠 뒤의 동작은 확인 전입니다.

## 필요한 것

| 대상 | 구분 | 없을 때 |
| --- | --- | --- |
| NEMESIS 1.17.1 이상 | 필수(`depends`) | 설치 거부 |
| 단풍전용와이파이드라이버 | 선택 | 동글 상태가 회색 "설치되지 않았습니다" |
| 단풍 | 선택 | 핫스팟은 노랑 "단풍이 설치되지 않았습니다" |

단풍 자체는 NEMESIS 1.17.4 이상이 필요합니다. 핫스팟 상태는 드라이버가 5초마다 남기는 상태 기록이 있는 버전에서 읽습니다(2.9.4 소스로 확인).

## 설치

NEMESIS 패키지 ID는 `Quick-Home-Launcher`, Android 앱 ID는 `io.github.skystory.quickhomelauncher`입니다(Android 앱 ID에는 하이픈을 쓸 수 없음). 패키지 ID가 앱 ID와 같던 1.0.1 이하를 설치했다면 **새 버전을 설치하기 전에** NEMESIS에서 제거합니다.

1. `Quick-Home-Launcher-1.1.1-USB.zip`을 FAT32 USB 최상위에 풀고, 정차 상태에서 NEMESIS로 설치합니다.
2. 홈 버튼을 누르고 Quick-Home-Launcher를 고른 뒤 **항상**을 누릅니다.

## AP 아이콘

시계를 길게 눌러 **Wi-Fi 표시**에서 **단풍 동글**(기본) 또는 **차량 내장 Wi-Fi**를 고릅니다.

| 색 | 의미 |
| --- | --- |
| 초록 | Android Auto 또는 CarPlay 연결됨 |
| 노랑 | 핫스팟은 정상이고 휴대폰 미연결, 또는 동글을 다시 꽂아야 함 |
| 빨강 | 동글 없음, 드라이버 문제, 핫스팟 실패, 핫스팟 서비스 멈춤 |
| 회색 | 준비 중, 시동 꺼짐, 드라이버 미설치, 읽을 수 없음 |

아이콘을 누르면 이유와 할 일이 나오고, **드라이버 상태** 버튼으로 단풍전용와이파이드라이버의 상태 화면을 엽니다.

읽는 값과 판정은 [연동 기록](docs/DANPUNG-INTEGRATION.md)에 있습니다.

## 로그

시계를 길게 눌러 **로그 USB 저장**을 누르면 USB 메모리의 `Quick-Home-Launcher-logs/launcher-날짜-시각.log`에 저장합니다. 저장할 때마다 새 파일이 생깁니다.

- 적는 것: 앱 시작, 홈 화면 열림·닫힘, 동글·핫스팟 판정이 바뀐 순간과 그때의 값, 폰 연결 방식, 설정 변경, 안전 안내 결과, 오류
- 적지 않는 것: 휴대폰 이름, 프로필 이름, 곡 제목, 위치
- 앱 안에 최대 256KB만 남기고 오래된 것부터 버립니다.
- 동글 상태는 홈 화면이 보이는 동안만 읽으므로, 다른 앱을 보는 동안의 변화는 남지 않습니다.
- 앱을 제거하거나 **업데이트하면 로그가 지워집니다.** NEMESIS가 업데이트할 때 앱을 지우고 다시 설치하기 때문입니다. 필요하면 먼저 저장하세요. 이때 배경 선택은 유지되고 시계 형식·Wi-Fi 표시·시동 안전 안내·성능 표시 설정은 기본값으로 돌아갑니다.

동글이 USB 자리를 쓰고 있으면 동글을 빼고 USB 메모리를 꽂은 뒤 저장하면 됩니다. 앞서 적은 기록은 그대로 있습니다.

## 그 밖의 기능

- 시계(12·24시간제), 날씨, 현재 곡, 프로필 이름
- 배경: 차량별 435장(AI로 생성한 이미지라 세부는 실물과 다를 수 있음)과 기본 4장. 새로 설치하면 차종에 맞는 배경을 자동으로 고릅니다.
- 시동 안전 안내 자동으로 닫기(기본 꺼짐). 단풍의 **시동 안내 자동 확인**이 켜져 있으면 요청을 보내지 않습니다.
- 기본 홈 다시 선택, CPU·메모리 표시(프로필 이름 길게 누르기)

## 빌드

```sh
export PLATFORM_JAR=/path/to/android.jar      # API 19 이상
export D8_JAR=/path/to/build-tools/lib/d8.jar
bash android-launcher/build.sh
python3 tools/package_release.py              # releases/<버전>/ 에 NEMESIS·USB ZIP
```

서명 키는 `android-launcher/release.keystore`입니다. **git에 올라가지 않으니 따로 보관하세요.** 키를 잃으면 설치된 앱을 그대로 업데이트할 수 없습니다.

버전을 올릴 때는 `android-launcher/AndroidManifest.xml`과 `package/NEMESIS.data`를 함께 고칩니다.

## 제3자 라이선스

- 일부 코드: MIT — `android-launcher/assets/THIRD-PARTY-MIT.txt`
- Pretendard, Barlow 글꼴: OFL — `android-launcher/assets/*-OFL.txt`
- NEMESIS Manager 아이콘(웹 미리보기): AGPL-3.0 — `assets/NEMESIS-LICENSE.txt`
