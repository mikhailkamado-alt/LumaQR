#!/usr/bin/env bash
# Offline release build. Requires JDK 17+ and Android SDK 35. No Gradle caches needed.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
bt="$sdk/build-tools/35.0.0"
boot="$sdk/platforms/android-35/android.jar"
src=app/src/main
case "${1:-}" in
    "") out=build/local; id=app.luma.qr; label="Luma QR" ;;
    --alongside) out=build/alongside; id=app.luma.qr.glass; label="Luma QR Black" ;;
    *) echo "Usage: ./build-apk.sh [--alongside]" >&2; exit 1 ;;
esac
lib=app/libs/core-3.5.3.jar
if [[ ! -f "$boot" || ! -x "$bt/aapt2" || ! -f "$bt/lib/d8.jar" ]]; then
    echo "Set ANDROID_HOME to SDK with platforms;android-35 and build-tools;35.0.0" >&2
    exit 1
fi
version=$(awk '/^ *versionName /{gsub(/"/,"",$2);print $2}' app/build.gradle)
code=$(awk '/^ *versionCode /{print $2}' app/build.gradle)
mkdir -p "$out"
rm -rf "$out"/{gen,classes,dex}
rm -f "$out"/{code.jar,resources.zip,unsigned.apk,aligned.apk,LumaQR.apk}
mkdir -p "$out"/{gen,classes,dex}
sed -e "s|<manifest |<manifest package=\"$id\" |" \
    -e 's|${applicationId}|'"$id"'|g' -e 's|${lumaLabel}|'"$label"'|g' \
    "$src/AndroidManifest.xml" > "$out/AndroidManifest.xml"
"$bt/aapt2" compile --dir "$src/res" -o "$out/resources.zip"
"$bt/aapt2" link -I "$boot" -o "$out/unsigned.apk" --manifest "$out/AndroidManifest.xml" \
    --min-sdk-version 26 --target-sdk-version 35 --version-code "$code" --version-name "$version" \
    --custom-package app.luma.qr --java "$out/gen" -A "$src/assets" "$out/resources.zip"
find "$src/java" "$out/gen" -name '*.java' > "$out/files"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$boot:$bt/core-lambda-stubs.jar" \
    -cp "$lib" -d "$out/classes" @"$out/files"
jar --create --no-manifest --file "$out/code.jar" -C "$out/classes" .
java -Xmx1536m -cp "$bt/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 26 \
    --lib "$boot" --pg-conf app/proguard-rules.pro --pg-map-output "$out/mapping.txt" \
    --output "$out/dex" "$out/code.jar" "$lib"
# Append without changing the existing Android resource entries.
python3 - "$out" <<'PY'
import sys, pathlib, zipfile
base = pathlib.Path(sys.argv[1])
with zipfile.ZipFile(base/'unsigned.apk', 'a', compression=zipfile.ZIP_STORED) as apk:
    for dex in sorted((base/'dex').glob('classes*.dex')):
        apk.write(dex, dex.name)
    assert 'classes.dex' in apk.namelist()
PY
"$bt/zipalign" -f 4 "$out/unsigned.apk" "$out/aligned.apk"
if [[ -z "${LUMA_KEYSTORE:-}" ]]; then
    umask 077
    dir="${XDG_DATA_HOME:-$HOME/.local/share}/luma-qr"
    mkdir -p "$dir"
    LUMA_KEYSTORE="$dir/test.p12"
    if [[ ! -e "$LUMA_KEYSTORE" ]]; then
        python3 -c 'import secrets; print(secrets.token_hex(24))' > "$dir/test.pass"
        export LUMA_PASSWORD="$(cat "$dir/test.pass")"
        keytool -genkeypair -alias luma -keyalg RSA -keysize 3072 -validity 10000 \
            -dname "CN=Luma QR Local Build" -keystore "$LUMA_KEYSTORE" \
            -storepass:env LUMA_PASSWORD -keypass:env LUMA_PASSWORD
    fi
    export LUMA_PASSWORD="$(cat "$dir/test.pass")"
    echo "Using a local test key in $dir. Back it up for future updates."
else
    : "${LUMA_PASSWORD:?Set LUMA_PASSWORD for the provided LUMA_KEYSTORE}"
fi
"$bt/apksigner" sign --ks "$LUMA_KEYSTORE" --ks-key-alias "${LUMA_ALIAS:-luma}" --ks-pass env:LUMA_PASSWORD \
    --key-pass env:LUMA_PASSWORD --v1-signing-enabled false --v4-signing-enabled false \
    --out "$out/LumaQR.apk" "$out/aligned.apk"
"$bt/apksigner" verify --verbose --print-certs "$out/LumaQR.apk"
"$bt/zipalign" -c 4 "$out/LumaQR.apk"
echo "Verified: $out/LumaQR.apk"
