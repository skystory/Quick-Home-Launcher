# 단풍 연동 기록

## 기준 버전

| 구성 | 기준 |
| --- | --- |
| 드라이버 | skystory/Danpung-Only-WiFidriver v2.9.4 `0f60c8a` |
| 단풍 | WSLE816/Danpung release 1.0.4-r6 `98ee57e` |

## 읽는 값

`package/bin/danpung-status.sh`를 NEMESIS root 채널로(`sh /data/nemesis/apps/Quick-Home-Launcher/bin/danpung-status.sh`) 실행합니다(홈 화면이 보일 때만. 실행하는 때는 아래 "root 로 확인하는 때"). 홈 화면이 닫혀 있을 때는 USB 장치를 꽂거나 뺀 때와 Android Auto 연결이 1분 넘게 늦어진 때에 한 번씩만 실행합니다. mksh 내장 명령과 `getprop`만 쓰고, 드라이버·단풍의 스크립트를 실행하거나 파일을 쓰지 않습니다.

| 값 | 출처 |
| --- | --- |
| 드라이버·단풍 설치 | `/data/nemesis/apps/Danpung-Only-WiFidriver`, `/data/nemesis/apps/danpung` |
| 서비스·데몬 실행 | `/data/local/tmp/Danpung-Only-WiFidriver/{service,apd}.pid`(이번 부팅 것만). 데몬 번호(`daemon_pid`)는 앱이 `/proc`에서 지켜봄 |
| 핫스팟·시동·Android Auto | `/dev/.danpungwifi-apd.status`(15초 안의 것만) |
| 단풍의 핫스팟 판정 | 속성 `sys.danpung.wlan`(12초 안의 것만) |
| 동글 | `wlan0`. 없으면 드라이버 `wifi.sh`의 `ids_*` 목록을 글자로 읽어 USB와 대조 |
| 동글 재장착 필요 | `wlan0` 동글의 `/dev/bus/usb` 장치 노드가 보임(드라이버의 `dongle_guard=exposed`와 같은 판정) |
| 무선 CarPlay | TCP 7000 연결 |

드라이버에서 위 경로나 키(`ap_state` `ap_mode` `acc_off` `aa_link` `aa_wake`)를 바꾸면 이 앱도 함께 고쳐야 합니다.

## root 로 확인하는 때

root 명령은 부를 때마다 새 프로세스가 생기므로, 5초마다 앱 권한으로 단서(`DongleHint.java`)만 보고 필요할 때 root 로 확인합니다(`ProbeSchedule.java`).

| 때 | 간격 |
| --- | --- |
| 홈 화면을 열었을 때, Wi-Fi 표시 설정을 바꿨을 때 | 바로 한 번 |
| "준비 중"일 때, 부팅 뒤 150초까지 | 5초마다 |
| 단서나 판정이 바뀌었을 때 | 바로, 5초 뒤 한 번 더 |
| 바뀐 것이 없을 때 | 15초, 30초, 그 뒤로 55초마다 |
| root 로 읽지 못했을 때, 데몬이나 드라이버의 기록이 멈췄을 때 | 5초 뒤 한 번 더, 그 뒤로 15초마다 |
| 단서를 읽을 수 없거나 root 로 읽은 값과 두 번 이어서 다를 때 | 5초마다, 같은 상태가 1분 이어지면 15초마다 |

단서: `/sys/class/net/wlan0`, `/sys/bus/usb/devices`, 데몬의 `/proc/<번호>/cmdline`, `sys.danpung.wlan`의 모드, 핫스팟 켜짐, 폰 연결 방식. 단서는 판정에 쓰지 않습니다.

## 준비 중과 실패의 구분

동글·데몬·핫스팟이 준비되지 않은 상태는 먼저 "준비 중"(회색)으로 표시합니다. 부팅 뒤 150초가 지났고 같은 단계가 60초 넘게 이어지면 실패로 바꿉니다. 재시동 뒤 핫스팟이 늦게 켜지는 동안 빨간색이 뜨지 않게 하기 위한 것입니다.

## 자동 검사

- `tests/java/ApStatusCheck.java`: 상태 판정과 안내 문구
- `tests/java/`의 `AutoSceneCheck`, `WallpaperCheck`: 계절·시간대 구분, 무작위 풍경 고르기, 이미지 이름
- `tests/danpung_probe_test.py`: 상태 읽기 스크립트를 가짜 환경에서 실행. `DRIVER_WIFI_SH`에 드라이버의 `wifi.sh`를 주면 실제 목록으로 확인
- `tests/safety_sender_test.py`: 안전 안내 요청과 단풍 위임
- `tests/java/ConnectionCheck.java`: 폰 연결 시간, 늦은 연결 판단, 부팅별 비교, USB 메모리 찾기
- `tests/java/EventLogCheck.java`, `tests/save_log_test.py`: 로그 크기 제한, root 명령 길이, USB 저장
- `tests/vehicle_install_test.py`: 차종 식별·배경 보존·다른 차종 이미지 지우기 설치 훅

## 실차에서 확인할 것

1. 설치·재부팅 뒤 홈 선택과 배경(쏘나타 DN8 하이브리드 자동 풍경) 지정, 시간대가 바뀔 때 풍경 교체, 메뉴에 다른 차종이 없는지
2. 부팅 직후 회색 → 노랑 → Android Auto 연결 시 초록
3. 동글을 뺐을 때 빨강, 다시 꽂았을 때 복구
4. 시동을 끄고 헤드유닛이 켜져 있을 때 회색 "시동이 꺼져 있어…"
5. AP 아이콘 → 드라이버 상태 화면 열기
6. 런처 메뉴 → 로그 USB 저장 뒤 USB의 `Quick-Home-Launcher-logs` 확인
