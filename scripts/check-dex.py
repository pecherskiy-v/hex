#!/usr/bin/env python3
"""Lists the largest methods of an APK's own code (ly.anoma.hex) and fails when one is oversized.

D8 mixes up registers in enormous Compose methods: HexSettings at 30,902 code units and 346 registers had a null
composer at its end, and Settings crashed on the phone while every JVM test passed, for those never run the dex.

    scripts/check-dex.py APK [max code units, 10000 by default]
"""
import glob, os, re, subprocess, sys, tempfile, zipfile

apk, limit = sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 10000
sdk = os.environ.get("ANDROID_HOME") or os.path.expanduser("~/Library/Android/sdk")
tools = glob.glob(os.path.join(sdk, "build-tools", "*", "dexdump"))
if not tools:
    sys.exit("dexdump not found under %s/build-tools: set ANDROID_HOME" % sdk)
dexdump = max(tools, key=lambda p: [int(n) for n in re.findall(r"\d+", p.split(os.sep)[-2])])
found = []
with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as folder:
    for name in z.namelist():
        if not re.fullmatch(r"classes\d*\.dex", name) or b"Lly/anoma/hex/" not in z.read(name):
            continue
        text = subprocess.run([dexdump, z.extract(name, folder)], capture_output=True, text=True, errors="replace", check=True).stdout
        owner = method = registers = ""
        for line in text.splitlines():
            if m := re.match(r"\s*Class descriptor\s*: '(.*)'", line): owner = m[1]
            elif m := re.match(r"\s+name\s*: '(.*)'", line): method = m[1]
            elif m := re.match(r"\s+registers\s*: (\d+)", line): registers = m[1]
            elif (m := re.match(r"\s+insns size\s*: (\d+)", line)) and owner.startswith("Lly/anoma/hex/"):
                found.append((int(m[1]), int(registers), owner[1:-1].replace("/", ".") + "." + method))
if not found:
    sys.exit("no ly.anoma.hex code in %s" % apk)
found.sort(reverse=True)
for units, registers, name in found[:8]:
    print("%6d units %4d registers  %s%s" % (units, registers, name, "  TOO LARGE" if units > limit else ""))
sys.exit(1 if found[0][0] > limit else 0)
