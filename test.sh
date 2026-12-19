#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p build/tests
lib=app/libs/core-3.5.3.jar
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -cp "$lib" -d build/tests app/src/main/java/app/luma/qr/Codes.java tests/CodesTest.java
java -cp "build/tests:$lib" app.luma.qr.CodesTest
