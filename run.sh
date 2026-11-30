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
    server) exec python3 -m server.echo_server ;;
    ios)
        xcodegen generate --spec ios/project.yml
        exec xcodebuild -project ios/EchoVision.xcodeproj -scheme EchoVision \
            -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
        ;;
    *) printf '%s\n' 'Usage: ./run.sh [build|check|install|server|ios]' >&2; exit 2 ;;
esac
