# Quick-Home-Launcher

Gen5W 헤드유닛(Android 4.4)용 **가로 홈 런처**입니다. [단풍전용와이파이드라이버](https://github.com/skystory/Danpung-Only-WiFidriver)와 단풍(danpung)의 동글·핫스팟·Android Auto 연결 상태를 홈 화면에서 바로 볼 수 있습니다.

DN8 하이브리드(DN823HEV)에 1.9.0을 설치해 동글 인식, Android Auto 연결 표시, 자동 배경, 기본 홈 지정, 안전 안내 닫기, 로그 USB 저장을 확인했습니다. 1.9.1부터 바뀐 부분은 실차 확인 전입니다. 설치 파일은 [릴리스](https://github.com/skystory/Quick-Home-Launcher/releases)에 있습니다.

## 주요 기능

- **AP 아이콘:** 동글·핫스팟·휴대폰 연결 상태를 색으로 표시하고, 누르면 이유와 할 일을 알려 줍니다.
- **자동 배경:** 내 차와 계절·시간대에 맞는 풍경 64장 가운데 하나를 고릅니다. 차량 이미지를 빼면 그 자리에 날씨가 크게 나옵니다.
- **인사말:** 시간대·날씨·계절·요일에 맞춰 바뀌고, 비·눈·안개일 때는 안전 운전 문구가 먼저 나옵니다.
- 시계, 날씨, 현재 곡, 프로필 이름, 폰 프로젝션 바로 열기
- **연결 지연 알림:** 블루투스가 연결된 뒤 1분이 지나도 Android Auto가 붙지 않으면 홈 화면에 알려 줍니다.
- 시스템 정보(CPU·메모리·프로세스), 부팅 기록과 부팅별 폰 연결 시간, 로그 USB 저장(전에 저장한 USB는 꽂으면 자동)
- **NEMESIS Manager 설정(1.18 이상):** 기본 홈으로 사용, 시스템 정보 표시, 연결 지연 알림, USB 자동 로그 저장, 부팅 빠르게(실험)
- 시동 안전 안내 자동으로 닫기(기본 꺼짐)

## 필요한 것

| 대상 | 구분 | 없을 때 |
| --- | --- | --- |
| NEMESIS 1.17.1 이상 | 필수 | 설치 거부 (설정 화면은 1.18 이상) |
| 단풍전용와이파이드라이버 | 선택 | 동글 상태가 회색 "설치되지 않았습니다" |
| 단풍 (NEMESIS 1.17.4 이상 필요) | 선택 | 핫스팟은 노랑 "단풍이 설치되지 않았습니다" |

## 설치

1.0.1 이하를 설치했다면 먼저 NEMESIS에서 제거합니다(패키지 ID가 바뀌었습니다).

1. `Quick-Home-Launcher-<버전>-usb.zip`을 FAT32 USB 최상위에 풀고, 차를 세운 상태에서 NEMESIS로 설치합니다. NEMESIS Manager로 설치할 때는 `-nemesis.zip`을 씁니다.
2. 홈 버튼을 누릅니다. 설치하면서 기본 홈으로 정하므로 따로 고르지 않아도 됩니다. 선택 창이 나오면 Quick-Home-Launcher를 고르고 **항상**을 누릅니다.

다른 홈을 쓰려면 NEMESIS Manager의 Quick-Home-Launcher 설정에서 **기본 홈으로 사용**을 끕니다. 켜 두면 설치하거나 업데이트할 때마다 이 런처를 기본 홈으로 정합니다.

설치할 때 차종을 확인해 같은 모델의 차 이미지만 남깁니다. 업데이트해도 배경과 메뉴 설정, NEMESIS Manager에서 고른 설정, 로그가 남습니다.

## 사용 방법

- **시계를 길게 누르기:** 배경화면 변경, Wi-Fi 표시, 로그 USB 저장 등 런처 메뉴
- **AP 아이콘 누르기:** 연결이 안 되는 이유와 드라이버 상태 화면
- **오른쪽 아래 시스템 정보 누르기:** 프로세스 목록
- **NEMESIS Manager → Quick-Home-Launcher 설정:** 기본 홈, 시스템 정보 표시, 부팅 빠르게

| AP 아이콘 | 의미 |
| --- | --- |
| 초록 | Android Auto 또는 CarPlay 연결됨 |
| 노랑 | 핫스팟은 정상이고 휴대폰 미연결, 또는 동글을 다시 꽂아야 함 |
| 빨강 | 동글 없음, 드라이버 문제, 핫스팟 실패 |
| 회색 | 준비 중, 시동 꺼짐, 드라이버 미설치, 읽을 수 없음 |

자세한 사용법은 [사용 안내](docs/GUIDE.md), 상태를 읽는 방법은 [연동 기록](docs/DANPUNG-INTEGRATION.md)에 있습니다.

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `package/` | NEMESIS 패키지: 정보, 설치 훅(`scripts/`), 차에서 실행하는 스크립트(`bin/`) |
| `app/` | 홈 런처 앱: 소스, 그림, 목록·글꼴, 풍경·차 이미지 묶음(`scene-images.zip`) |
| `design/` | 홈 화면 설계용 웹 페이지. `tools/render_chrome.py`가 앱의 배치 파일로 바꿈 |
| `tests/` | 자동 시험 |
| `tools/` | 빌드·배포·차종 목록 점검 스크립트 |
| `docs/` | 사용 안내, 연동 기록, 사진 출처, 공식 차종 목록 |
| `dist/` | 만들어진 설치 파일(저장소에 없음) |

## 빌드와 배포

Windows에서 Android Studio(JDK 17 이상, Android SDK)와 Python 3이 필요합니다.

| 명령 | 하는 일 |
| --- | --- |
| `build.bat` | 시험하고 빌드해 `dist/`에 `Quick-Home-Launcher-<버전>-usb.zip`, `Quick-Home-Launcher-<버전>-nemesis.zip` 만들기 |
| `build.bat -Version 1.2.3` | 버전을 올리고 빌드 |
| `release.bat` | 작업 메모의 새 작업을 읽어 커밋·푸시하고, 새 버전이면 GitHub 릴리스까지 만들기 (관리자용) |
| `release.bat -DryRun` | 무엇을 올릴지 미리보기 |

Linux에서는 `PLATFORM_JAR`와 `D8_JAR`(또는 `BUILD_TOOLS`)를 지정하고 `python3 tools/build_app.py`를 실행합니다. 차량 셸(mksh)이 필요한 시험은 Linux에서만 합니다.

서명 키 `app/release.keystore`는 저장소에 없습니다. 다른 키로 서명한 앱은 이미 설치한 앱을 업데이트할 수 없습니다.

## 저장소에 올리지 않는 것

서명 키, 작업 메모(`WORKLOG.md`), 빌드 결과(`dist/`, `build/`, `out/`), PC 설정, 로그는 올리지 않습니다. 규칙은 [`.gitignore`](.gitignore)에 있습니다. 설치 파일은 릴리스에서 받을 수 있습니다.

## 라이선스

- 일부 코드: MIT — [`app/assets/THIRD-PARTY-MIT.txt`](app/assets/THIRD-PARTY-MIT.txt)
- Pretendard, Barlow 글꼴: OFL — `app/assets/*-OFL.txt`
- NEMESIS Manager 아이콘(웹 미리보기): AGPL-3.0 — [`design/NEMESIS-LICENSE.txt`](design/NEMESIS-LICENSE.txt)
- 풍경 사진: [출처와 라이선스](docs/PHOTO-CREDITS.md). 차 이미지는 AI로 생성했습니다.
