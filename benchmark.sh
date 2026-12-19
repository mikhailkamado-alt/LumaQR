#!/usr/bin/env bash
# Argument: path to the ORIGINAL LumaQR project directory.
set -euo pipefail
base="$(cd "${1:?Pass original LumaQR directory}" && pwd)"
cd "$(dirname "$0")"
j=app/src/main/java/app/luma/qr
lib=app/libs/core-3.5.3.jar
python3 restore-zxing.py
dest=build/bench
mkdir -p "$dest"/{before,after}
javac -encoding UTF-8 -cp "$lib" -d "$dest/before" "$base/$j/Codes.java" tests/bench/{Original,FrameBenchmark}.java
javac -encoding UTF-8 -cp "$lib" -d "$dest/after" "$j"/{Codes,FrameDecoder}.java tests/bench/{Current,FrameBenchmark}.java
out="$dest/results.csv"
echo 'run,version,case,correct,samples,wall_us,cpu_us,allocated_B' > "$out"
for r in 1 2 3 4 5; do
    if ((r%2)); then order="before after"; else order="after before"; fi
    for v in $order; do
        java -Xms128m -Xmx128m -cp "$dest/$v:$lib" app.luma.qr.FrameBenchmark | sed "s/^/$r,$v,/" | tee -a "$out"
    done
done
