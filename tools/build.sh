#!/usr/bin/env bash
# Linux·GitHub Actions 용 빌드 입구. 실제 빌드는 tools/build_app.py 가 한다 (Windows 는 build.bat)
#   BUILD_UNSIGNED=1  서명 없이 컴파일만 확인
set -eu
cd "$(dirname "$0")/.."
build_options=()
[ "${BUILD_UNSIGNED:-0}" != 1 ] || build_options=(--skip-tests --unsigned)
exec python3 tools/build_app.py "${build_options[@]}"
