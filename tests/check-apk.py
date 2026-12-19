#!/usr/bin/env python3
"""Check the signed APK produced by build-apk.sh. Does not install or launch it."""
import argparse
import hashlib
import os
import pathlib
import re
import subprocess
import zipfile

root = pathlib.Path(__file__).resolve().parents[1]
bt = pathlib.Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
parser = argparse.ArgumentParser()
parser.add_argument("--alongside", action="store_true")
args = parser.parse_args()
variant = "alongside" if args.alongside else "local"
package = "app.luma.qr.glass" if args.alongside else "app.luma.qr"
apk = root / "build" / variant / "LumaQR.apk"


def execute(tool, *params):
    return subprocess.check_output([bt / tool, *params], text=True)


def check(ok, description):
    if not ok:
        raise SystemExit("Failed: " + description)
    print("OK", description)


print(package, apk.stat().st_size, hashlib.sha256(apk.read_bytes()).hexdigest())
sig = execute("apksigner", "verify", "--verbose", "--print-certs", apk)
check(all("Verified using " + v + " scheme (APK Signature Scheme " + v + "): true" in sig
          for v in ["v2", "v3"]), "signature v2/v3")
print(next(line for line in sig.splitlines() if "certificate SHA-256 digest" in line))
execute("zipalign", "-c", "4", apk)
badge = execute("aapt2", "dump", "badging", apk)
xml = execute("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
check("name='" + package + "' versionCode='4' versionName='1.2.1'" in badge, "package, version")
check("application-label:'" + ("LumaQR Black" if args.alongside else "LumaQR") + "'" in badge, "app label")
check("minSdkVersion:'26'" in badge and "targetSdkVersion:'35'" in badge, "SDK 26–35")
check(re.findall(r"^uses-permission: name='([^']+)'", badge, re.M)
      == ["android.permission.CAMERA"], "CAMERA only")
check("app.luma.qr.MainActivity" in badge and "app.luma.qr.PngProvider" in xml
      and '"' + package + '.images"' in xml, "launcher and provider authority")
check("E: service" not in xml and "E: receiver" not in xml and "application-debuggable" not in badge
      and re.search(r':exported\([^)]+\)=false', xml.split("E: provider")[-1]),
      "no declared services, receivers or debuggable flag, private provider")
with zipfile.ZipFile(apk) as archive:
    check(archive.testzip() is None, "archive CRC")
    check(archive.getinfo("classes.dex").compress_type == zipfile.ZIP_STORED
          and archive.getinfo("resources.arsc").compress_type == zipfile.ZIP_STORED,
          "uncompressed DEX and resources.arsc")
    for doc in ["Apache-2.0.txt", "NOTICE.txt"]:
        check(archive.read("assets/" + doc) == (root / "app/src/main/assets" / doc).read_bytes(), doc)
    check(archive.read("classes.dex") == (root / "build" / variant / "dex/classes.dex").read_bytes(),
          "packaged DEX matches the R8 output")
dex = execute("dexdump", "-h", root / "build" / variant / "dex/classes.dex")
for name in ["MainActivity", "PngProvider"]:
    check("Class descriptor  : 'Lapp/luma/qr/" + name + ";'" in dex, name + " entry point")
for method in ["onCreate", "onResume", "onPause", "onDestroy", "onActivityResult",
               "onRequestPermissionsResult", "onImageAvailable", "openFile", "onSurfaceTextureUpdated"]:
    check(re.search(r"name\s+: '" + method + "'", dex), method)
src = root / "app/src/main"
files = [*src.rglob("*.java"), *src.rglob("*.xml")]
source = "\n".join(f.read_text() for f in files)
rgb = re.findall(r"(?:#|0x)([0-9a-fA-F]{8}|[0-9a-fA-F]{6})\b", source)
status_colors = {"92d3a7", "d69b9b", "201919", "171212", "100d0d", "151010"}
check(all(code[-6:-4] == code[-4:-2] == code[-2:] or code[-6:].lower() in status_colors
          for code in rgb), "monochrome UI with explicitly allowed status colors")
check("setBackgroundBlurRadius" not in source, "no cross-window blur")
check("Backdrop" not in source and "postInvalidateDelayed" not in source, "no wallpaper or frame timer")
drawables = {f.stem for f in (src / "res/drawable").glob("*.xml")}
refs = set(re.findall(r"(?:R\.drawable\.|@drawable/)([a-z0-9_]+)", source))
check(drawables == refs, "no unused or missing drawable resources")
