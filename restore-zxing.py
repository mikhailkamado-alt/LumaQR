#!/usr/bin/env python3
"""Restore the original ZXing binary for a command-line build. No network use by the APK."""
from hashlib import sha256
from pathlib import Path
import argparse
import urllib.request
from zipfile import ZipFile

name = 'core-3.5.3.jar'
dest = Path(__file__).resolve().parent / 'app' / 'libs' / name
expected = '8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82'
url = 'https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.3/' + name
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('source', nargs='?', type=Path, help='Original LumaQR ZIP or ZXing 3.5.3 JAR')
args = parser.parse_args()
if dest.exists():
    data = dest.read_bytes()
elif args.source is not None:
    if args.source.suffix.lower() == '.zip':
        with ZipFile(args.source) as z:
            files = [f for f in z.infolist() if f.filename.endswith('app/libs/' + name)
                     and f.file_size == 607650]
            if len(files) != 1:
                raise SystemExit('Original app/libs/' + name + ' not found')
            data = z.read(files[0])
    else:
        data = args.source.read_bytes()
else:
    print('Fetching ZXing Core 3.5.3 from Maven Central for the local build...')
    try:
        with urllib.request.urlopen(url, timeout=40) as response:
            data = response.read(607651)
    except OSError as exc:
        raise SystemExit('Cannot retrieve ZXing. Run python3 restore-zxing.py /path/to/LumaQR-source.zip\n'
                         + str(exc))
if sha256(data).hexdigest() != expected:
    raise SystemExit('Wrong ZXing SHA-256. No files written.')
if not dest.exists():
    dest.parent.mkdir(parents=True, exist_ok=True)
    with dest.open('xb') as f:
        f.write(data)
print('ZXing 3.5.3 SHA-256 OK')
