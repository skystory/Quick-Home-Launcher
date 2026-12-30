#!/system/bin/sh
# NEMESIS Manager 의 "천천히 시작할 앱 고르기" 단추. 런처를 열어 앱 목록을 보인다.
am start -n io.github.skystory.quickhomelauncher/.QuickHomeLauncher --ez slow_apps true > /dev/null 2>&1 < /dev/null || { echo '런처를 열지 못했습니다'; exit 1; }
echo '런처에서 목록을 열었습니다'
