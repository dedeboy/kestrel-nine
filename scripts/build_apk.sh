#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../android"
if [ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ] && [ ! -f local.properties ]; then
  echo "Set ANDROID_HOME/ANDROID_SDK_ROOT to an Android SDK with platform 35 and build-tools 35.0.0." >&2
  exit 1
fi
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain "$@"
mkdir -p ../dist
cp app/build/outputs/apk/debug/app-debug.apk ../dist/kestrel-nine-debug.apk
(cd ../dist && sha256sum kestrel-nine-debug.apk > kestrel-nine-debug.apk.sha256)
echo "Built dist/kestrel-nine-debug.apk"
cat ../dist/kestrel-nine-debug.apk.sha256
