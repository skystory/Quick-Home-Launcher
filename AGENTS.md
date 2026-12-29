# Quick-Home-Launcher — 작업 안내

- 응답·문서·주석은 한국어로 씁니다. 변수명은 담긴 데이터를 알 수 있게 짓습니다.
- 단풍·드라이버 패키지의 파일을 바꾸지 않습니다(읽기 전용).
- 차량 셸 스크립트는 mksh 내장 명령과 Android 4.4 toolbox 명령만 씁니다(`printf`·`grep`·`sed` 없음).
- NEMESIS root 명령은 1023바이트에서 잘립니다. 긴 스크립트는 `package/bin/`에 파일로 두고 경로로 실행합니다.
- 로그에 휴대폰 이름·프로필 이름·곡 제목·위치를 적지 않습니다.
- 서명 키(`*.keystore`)를 커밋하지 않습니다. NEMESIS 패키지 ID `Quick-Home-Launcher`는 `NEMESIS.data`·설치 훅·`Wallpaper.java`에, Android 앱 ID `io.github.skystory.quickhomelauncher`는 매니페스트·설치 훅·`NEMESIS.data`에 쓰입니다.

Java 소스는 `app/src/`, 검사는 `tests/`(앱 판정은 `tests/java/`), 빌드·점검 도구는 `tools/`에 있습니다.

| 작업 | 소스 |
| --- | --- |
| Wi-Fi 상태 판정·문구 | `ApStatus.java`, `package/bin/danpung-status.sh` |
| 로그 기록·USB 저장 | `EventLog.java`, `LogExport.java`, `package/bin/save-log.sh` |
| 시스템 정보 조사(USB) | `SystemSurvey.java`, `package/bin/system-survey.sh` |
| 시스템 정보·부팅 기록 | `SystemMonitor.java`, `ProcessUsage.java`, `DeviceStats.java`, `BootReport.java` |
| 폰 프로젝션·앱 실행 | `CarServices.java`, `PhoneLink.java`, `PhoneState.java` |
| 메뉴·배경 | `WallpaperMenu.java`, `Wallpaper.java`, `app/assets/wallpapers.json` |
| 자동 배경(계절·시간대) | `AutoScene.java`, `app/assets/scenes.json`, `app/scene-images.zip`(풍경·투명 차 이미지), `docs/PHOTO-CREDITS.md` |
| 차종 확인·다른 차종 이미지 지우기 | `package/scripts/identify-vehicle.sh` |
| 시동 안전 안내 | `StartupNotice.java` |
| 부팅 빠르게(실험) | `BootBoost.java`(설정), `BootApps.java`(앱 찾기·보호 목록), `BootBoostRoot.java`(root 로 도는 부분), `package/bin/boot-service.sh`, `package/bin/boot-boost.sh` |
| 화면 배치 | `design/index.html` → `tools/render_chrome.py` → `app/res/raw/face_layout.json` |

빌드는 [README](README.md), 상태 값은 [연동 기록](docs/DANPUNG-INTEGRATION.md)을 봅니다.
