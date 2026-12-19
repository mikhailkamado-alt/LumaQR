#!/usr/bin/env bash
# Run the pure-Java regression suite after using the SDK's R8 classfile backend.
set -euo pipefail
cd "$(dirname "$0")/.."
./test.sh
sdk="${ANDROID_HOME:?Set ANDROID_HOME first}"
mkdir -p build/test-r8
jar --create --no-manifest --file build/test-r8/input.jar -C build/tests .
echo '-keep class app.luma.qr.CodesTest { public static void main(java.lang.String[]); }' > build/test-r8/tests.pro
java -Xmx1024m -cp "$sdk/build-tools/35.0.0/lib/d8.jar" com.android.tools.r8.R8 \
    --classfile --release --lib "$sdk/build-tools/35.0.0/core-lambda-stubs.jar" --lib "$sdk/platforms/android-35/android.jar" \
    --pg-conf app/proguard-rules.pro --pg-conf build/test-r8/tests.pro --output build/test-r8/output.jar \
    build/test-r8/input.jar app/libs/core-3.5.3.jar
java -cp build/test-r8/output.jar app.luma.qr.CodesTest
