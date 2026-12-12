#!/usr/bin/env bash
# Smoke test: install, open, grant permissions, visit each screen, save screenshots + crash log.
set -u
PKG=com.roaringnoodle.radar
APK=app/build/outputs/apk/release/app-release.apk
mkdir -p shots

shot() { adb exec-out screencap -p > "shots/$1.png"; }

# Tap the centre of the first on-screen element whose text contains $1.
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml shots/ui.xml > /dev/null 2>&1
  python3 - "$1" <<'PY'
import re, sys, subprocess
needle = sys.argv[1]
xml = open("shots/ui.xml", encoding="utf-8").read()
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if needle in m.group(1):
        x1, y1, x2, y2 = map(int, m.group(2, 3, 4, 5))
        subprocess.run(["adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)])
        print(f"tapped '{m.group(1)}'")
        break
else:
    print(f"text '{needle}' not found")
PY
}

adb logcat -c
adb install -r "$APK"

adb shell am start -n $PKG/.MainActivity
sleep 8
shot 01-permission-screen

for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION BLUETOOTH_SCAN BLUETOOTH_CONNECT; do
  adb shell pm grant $PKG android.permission.$p || true
done
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity
sleep 30
shot 02-radar

# Open the first device in the list (Wi-Fi or a mast on the emulator)
tap_text "dBm"
sleep 3
shot 03-detail-sheet

tap_text "HUNT"
sleep 4
shot 04-hunt-mode
adb shell input keyevent KEYCODE_BACK
sleep 2

tap_text "SKY"
sleep 6
shot 05-sky

tap_text "NEARBY"
sleep 2
tap_text "BLUETOOTH"
sleep 2
shot 06-filter-toggled

adb logcat -d -v brief > shots/logcat.txt
grep -nE "FATAL EXCEPTION|AndroidRuntime|$PKG" shots/logcat.txt | head -80 > shots/app-log.txt || true
echo "---- app log ----"
cat shots/app-log.txt
adb shell pidof $PKG && echo "APP STILL RUNNING" || echo "APP NOT RUNNING"

if [ "${DUMP_SCREENS:-false}" = "true" ]; then
  pip install --quiet pillow > /dev/null 2>&1 || true
  for f in shots/*.png; do
    python3 - "$f" <<'PY'
import base64, io, sys
from PIL import Image
path = sys.argv[1]
img = Image.open(path).convert("RGB")
img.thumbnail((540, 1200))
buf = io.BytesIO()
img.save(buf, "JPEG", quality=72)
data = base64.b64encode(buf.getvalue()).decode()
print(f"SCREEN-BEGIN {path}")
for i in range(0, len(data), 100):
    print(data[i:i + 100])
print(f"SCREEN-END {path}")
PY
  done
fi
