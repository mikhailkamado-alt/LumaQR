#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/tests
lib=app/libs/core-3.5.3.jar
python3 restore-zxing.py
j=app/src/main/java/app/luma/qr
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$lib" -d build/tests "$j"/{Codes,FrameDecoder,ScanGate,History}.java tests/CodesTest.java
java -cp "build/tests:$lib" app.luma.qr.CodesTest
