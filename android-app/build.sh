#!/usr/bin/env bash
# Builds NT Tweaks without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Needs: JDK 11+, Android SDK (platform android-35, build-tools), and the four
# Shizuku 13.1.5 AARs (api, provider, aidl, shared) from Maven Central (dev.rikka.shizuku).
#
#   SDK=/path/to/Android/Sdk SHIZUKU_LIBS=/dir/with/aars KEYSTORE=release.jks KS_PASS=... ./build.sh
set -euo pipefail
cd "$(dirname "$0")"

SDK=${SDK:-/d/Android}
BT=${BT:-$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)}
ANDROID_JAR=${ANDROID_JAR:-$SDK/platforms/android-35/android.jar}
SHIZUKU_LIBS=${SHIZUKU_LIBS:-../../work/shizuku-libs}
KEYSTORE=${KEYSTORE:-../../work/keys/nttweaks.jks}
VERSION_CODE=${VERSION_CODE:-1}
VERSION_NAME=${VERSION_NAME:-1.0}
EXE=; [[ -f "$BT/aapt2.exe" ]] && EXE=.exe
SEP=:; [[ -n "$EXE" ]] && SEP=';'

OUT=build
rm -rf "$OUT" && mkdir -p "$OUT"/{gen,classes,dex,libs}

for a in api provider aidl shared; do
  unzip -q -o -p "$SHIZUKU_LIBS/$a-13.1.5.aar" classes.jar > "$OUT/libs/$a.jar"
done
W() { if command -v cygpath >/dev/null; then cygpath -w "$1"; else echo "$1"; fi; }
LIBS=$(for j in "$OUT"/libs/*.jar; do W "$j"; done | paste -sd"$SEP")

"$BT/aapt2$EXE" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2$EXE" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -R "$OUT/res.zip" \
  --java "$OUT/gen" --min-sdk-version 30 --target-sdk-version 35 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" -o "$OUT/unsigned.apk"

javac -nowarn --release 11 -cp "$(W "$ANDROID_JAR")$SEP$LIBS" -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')

"$BT/d8${EXE:+.bat}" --release --min-api 30 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$OUT"/libs/*.jar 2>&1 | grep -v -i "androidx.annotation" || true

(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign$EXE" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [[ ! -f "$KEYSTORE" ]]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  : "${KS_PASS:?set KS_PASS to create a new keystore}"
  keytool -genkeypair -keystore "$KEYSTORE" -alias nttweaks -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -dname "CN=NT Tweaks"
fi
"$BT/apksigner${EXE:+.bat}" sign --ks "$KEYSTORE" --ks-pass "env:KS_PASS" --out "$OUT/NT-Tweaks.apk" "$OUT/aligned.apk"
"$BT/apksigner${EXE:+.bat}" verify "$OUT/NT-Tweaks.apk"
echo "Built $OUT/NT-Tweaks.apk"
