#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ENV_FILE="$HOME/.sara_env"
if [ -f "$ENV_FILE" ]; then
  # shellcheck disable=SC1090
  . "$ENV_FILE"
else
  echo "SARA environment missing. Run bash setup.sh once on this Termux install."
  exit 1
fi

cd "$(dirname "$0")"

if [ -x "$HOME/gradle-8.9/bin/gradle" ]; then
  GRADLE="$HOME/gradle-8.9/bin/gradle"
else
  GRADLE="$(command -v gradle || true)"
fi
if [ -z "$GRADLE" ] || [ ! -x "$GRADLE" ]; then
  echo "Gradle not found. Run bash setup.sh once."
  exit 1
fi

GRADLE_VERSION=$("$GRADLE" --version | sed -n 's/^Gradle \([0-9][0-9.]*\)$/\1/p' | head -n 1)
if [ "$GRADLE_VERSION" != "8.9" ]; then
  echo "Gradle 8.9 required; found ${GRADLE_VERSION:-unknown}. Run bash setup.sh to install the supported version."
  exit 1
fi

if [ -z "${ANDROID_HOME:-}" ] || [ ! -d "$ANDROID_HOME" ]; then
  echo "Android SDK not found. Run bash setup.sh once."
  exit 1
fi

echo "sdk.dir=$ANDROID_HOME" > local.properties
if ! grep -q 'android.aapt2FromMavenOverride' gradle.properties; then
  echo "android.aapt2FromMavenOverride=$PREFIX/bin/aapt2" >> gradle.properties
fi

LOG="$HOME/sara_build.log"
OUT0="$HOME/storage/downloads"; [ -d "$OUT0" ] || OUT0="$HOME"
if ! "$GRADLE" clean assembleDebug --no-daemon > "$LOG" 2>&1; then
  echo "===== BUILD FAIL: sirf ye lines mujhe bhejo ====="
  { grep -E "^e: |error:|What went wrong" -A3 "$LOG" || tail -40 "$LOG"; } | head -70 | tee "$OUT0/build_errors.txt"
  echo "===== (ye lines file mein bhi hain: $OUT0/build_errors.txt) ====="
  exit 1
fi
APK="app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$APK" ]; then
  echo "Build completed but APK was not found at $APK"
  exit 1
fi
OUT="$HOME/storage/downloads"
[ -d "$OUT" ] || OUT="$HOME"
cp "$APK" "$OUT/SaraAI.apk"
echo "APK ready: $OUT/SaraAI.apk"
