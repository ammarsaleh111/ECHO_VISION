#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
case "${1:-build}" in
    build) exec ./gradlew :app:assembleDebug ;;
    check) exec ./gradlew :app:testDebugUnitTest :app:lintDebug ;;
    install)
        ./gradlew :app:installDebug
        adb shell am start -n org.echovision.capture/.CaptureActivity
        ;;
    *) printf '%s\n' 'Usage: ./run.sh [build|check|install]' >&2; exit 2 ;;
esac
