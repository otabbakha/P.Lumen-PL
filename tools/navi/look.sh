#!/bin/bash
# Plays drives in the emulator and takes pictures of the map the way the car gets it. The places are public ones in Munich.
export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME
mkdir -p "$ANDROID_AVD_HOME" look
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -1
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swangle_indirect -no-snapshot > look/emulator.log 2>&1 &
timeout 240 adb wait-for-device
for _ in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
A=app.plumen.navi
adb install -g app/build/outputs/apk/navi/*.apk
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global policy_control "immersive.full=*"
# The sample car, for level and range.
adb shell am start -W -n $A/app.plumen.MainActivity | tail -1; sleep 8
python3 - <<'P'
import re, subprocess
subprocess.run(['adb','shell','uiautomator','dump','/sdcard/u.xml'])
t = subprocess.run(['adb','shell','cat','/sdcard/u.xml'], capture_output=True, text=True).stdout
m = re.search(r'text="Just look around[^"]*"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', t)
if m:
    a, b, c, d = map(int, m.groups()); subprocess.run(['adb','shell','input','tap',str((a+c)//2),str((b+d)//2)])
else: print('no demo')
P
sleep 6; shot sample
# Like a display in a car.
adb shell settings put system accelerometer_rotation 0
adb shell wm size 1280x720; adb shell wm density 160; sleep 3
shot() { adb exec-out screencap -p > "look/$1.png"; }
drive() { # name, way, dark, seconds ...
  adb shell am force-stop $A; adb logcat -c
  adb shell am start -W -n $A/app.plumen.navi.TryActivity --ez car true --ez dark "$3" --es way "'$2'" | grep -i "status\|error"
  local n=$1; shift 3; local t=0
  for s in "$@"; do sleep $((s - t)); t=$s; shot "${n}_$s"; done
  adb logcat -d -s navi | tail -5
  adb shell dumpsys meminfo $A | grep -E "TOTAL PSS|Graphics:" | head -2
}
# Do the map services answer this machine? They turn some away.
CITY="48.1390,11.5660;48.1500,11.5810"
FAST="48.2100,11.6193;48.2560,11.6480"
python3 tools/navi/limits.py "$CITY"; python3 tools/navi/limits.py "$FAST"
drive city_dark "$CITY" true 15 30 60 90
drive city_light "$CITY" false 15 45
drive fast_dark "$FAST" true 30 105 140
drive fast_light "$FAST" false 30 110
# The same on the phone, with its texts.
adb shell wm size reset; adb shell wm density reset; adb shell am force-stop $A
adb shell am start -W -n $A/app.plumen.navi.TryActivity --ez dark true --es way "'$CITY'" | grep -i status; sleep 25; shot phone_dark
# A drive by the GPS of the emulator: a charging stop, a wrong turn and a tunnel.
python3 tools/navi/drive.py
adb logcat -d -s navi | tail -20
adb logcat -d -b crash > look/crash.txt; cat look/crash.txt | head -40
adb logcat -d | grep -iE "maplibre|mbgl|AndroidRuntime" | tail -30 > look/log.txt
echo "crashes: $(grep -c 'FATAL EXCEPTION' look/crash.txt)"
# The pictures once more in the log, for those who cannot load the file above.
pip install -q pillow 2>&1 | tail -1
python3 - <<'P'
import base64, glob, io, os
from PIL import Image
for f in sorted(glob.glob('look/*.png')):
    o = io.BytesIO(); Image.open(f).convert('RGB').save(o, 'JPEG', quality=88); s = base64.b64encode(o.getvalue()).decode()
    for i in range(0, len(s), 4000): print(f'SHOT|{os.path.basename(f)[:-4]}|{i // 4000}|{s[i:i + 4000]}')
P
[ "$(grep -c 'FATAL EXCEPTION' look/crash.txt)" = 0 ]
