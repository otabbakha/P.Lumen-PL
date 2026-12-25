export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -2
ls $ANDROID_AVD_HOME; ls -l /dev/kvm; df -h / | tail -1; emulator -list-avds
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot > emu.log 2>&1 &
timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { cat emu.log | tail -40; exit 1; }
adb root; sleep 4; adb wait-for-device; adb logcat -G 8M
adb shell svc wifi disable; adb shell svc data disable; sleep 2
run(){ adb shell am start -W -n app.plumen/.MainActivity | tail -3; for i in $(seq 30); do adb logcat -d -s SELFTEST | grep -q "DONE $1" && break; sleep 2; done; }
echo "== FIRST: old build"; adb install -g old.apk; run 0.3.9-beta.1; sleep 3; adb shell am force-stop app.plumen
for l in en de fr; do
adb shell cmd locale set-app-locales app.plumen --locales $l; adb shell am force-stop app.plumen; adb shell am start -W -n app.plumen/.MainActivity | tail -1; sleep 6
python3 smoke.py stats $l
adb exec-out screencap -p > $l.png; python3 -c "
import subprocess,sys
subprocess.run(['pip','install','-q','pillow'])
from PIL import Image
i=Image.open('$l.png').convert('RGB').crop((0,0,1080,1500)); i.save('$l.jpg',quality=85)"
echo "IMG $l"; base64 -w 3000 $l.jpg | sed "s/^/B64$l /"
done; adb logcat -d | grep -c 'FATAL EXCEPTION'
