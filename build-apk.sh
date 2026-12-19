#!/bin/bash
# Local command-line build without Gradle or network. Requires JDK 17+ and Android SDK 35.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:?Set ANDROID_HOME first}"
bt="$sdk/build-tools/35.0.0"
boot="$sdk/platforms/android-35/android.jar"
src=app/src/main
out=build/local
lib=app/libs/core-3.5.3.jar
mkdir -p "$out"; rm -rf "$out"/{gen,classes,dex}; mkdir -p "$out"/{gen,classes,dex}
sed 's|<manifest |<manifest package="app.luma.qr" |' "$src/AndroidManifest.xml" > "$out/AndroidManifest.xml"
"$bt/aapt2" compile --dir "$src/res" -o "$out/resources.zip"
"$bt/aapt2" link -I "$boot" -o "$out/unsigned.apk" --manifest "$out/AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 1 --version-name 1.0 --java "$out/gen" -A "$src/assets" "$out/resources.zip"
find "$src/java" "$out/gen" -name '*.java' > "$out/files"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -encoding UTF-8 -bootclasspath "$boot:$bt/core-lambda-stubs.jar" -cp "$lib" -d "$out/classes" @"$out/files"
(cd "$out/classes" && zip -q -r -FS ../code.jar .)
"$bt/d8" --min-api 26 --release --lib "$boot" --output "$out/dex" "$out/code.jar" "$lib"
(cd "$out/dex" && zip -q -0 ../unsigned.apk classes*.dex)
"$bt/zipalign" -f -p 4 "$out/unsigned.apk" "$out/aligned.apk"
ks="${LUMA_KEYSTORE:-$out/luma-test.jks}"
export LUMA_PASSWORD="${LUMA_PASSWORD:-android}"
if [ ! -f "$ks" ]; then
    keytool -genkeypair -alias luma -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Luma QR" -keystore "$ks" -storepass:env LUMA_PASSWORD -keypass:env LUMA_PASSWORD
fi
"$bt/apksigner" sign --ks "$ks" --ks-pass env:LUMA_PASSWORD --key-pass env:LUMA_PASSWORD --v4-signing-enabled false --out "$out/LumaQR.apk" "$out/aligned.apk"
"$bt/apksigner" verify --verbose "$out/LumaQR.apk"
"$bt/zipalign" -c 4 "$out/LumaQR.apk"
