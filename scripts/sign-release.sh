#!/bin/bash
# Builds the optimised app and signs it with your own key.
#   scripts/sign-release.sh [-Pbench.emulator]
# The first run makes the key in ~/.bench-signing. Android only accepts an update that is signed with the same key,
# so BACK UP THAT FOLDER. It is outside the project on purpose: never commit it.
set -euo pipefail
cd "$(dirname "$0")/.."
K=${BENCH_KEY_DIR:-$HOME/.bench-signing}; SDK=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties 2>/dev/null || true)}
[ -d "$SDK/build-tools" ] || { echo "Set ANDROID_HOME to your Android SDK folder"; exit 1; }
T=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
if [ ! -f "$K/bench.jks" ]; then
  mkdir -p "$K"; chmod 700 "$K"; (umask 077; head -c 24 /dev/urandom | base64 | tr -d '/+=\n' > "$K/password.txt")
  keytool -genkeypair -keystore "$K/bench.jks" -alias bench -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=BENCH" -storepass:file "$K/password.txt" 2>/dev/null
  chmod 600 "$K/bench.jks"; echo "Made a new signing key in $K. Back it up now."
fi
[ native/out/arm64/lib/libngspice.so -nt native/build-ngspice.sh ] || { echo "The engine for the tablet is missing or older than its recipe. Run: native/build-ngspice.sh arm64"; exit 1; }
./gradlew :app:assembleRelease "$@" -q
mkdir -p build; OUT=build/bench.apk
"$T/apksigner" sign --ks "$K/bench.jks" --ks-pass "file:$K/password.txt" --out "$OUT" app/build/outputs/apk/release/app-release-unsigned.apk
rm -f "$OUT.idsig"; "$T/apksigner" verify "$OUT"; python3 scripts/check-apk.py "$OUT"; ls -lh "$OUT"
