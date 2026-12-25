export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -2
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot > emu.log 2>&1 &
up(){ timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done; }
up; adb root; sleep 4; adb wait-for-device; adb install -g app/build/outputs/apk/release/app-release.apk
adb shell setprop persist.sys.locale de-DE; adb shell stop; sleep 3; adb shell setprop sys.boot_completed 0; adb shell start; up; sleep 15
echo "phone: $(adb shell getprop persist.sys.locale)"; adb shell svc wifi disable; adb shell svc data disable
for l in "" pt-PT fr-FR; do
 adb shell am force-stop app.plumen; adb shell cmd locale set-app-locales app.plumen --user current --locales "$l"; adb shell cmd locale get-app-locales app.plumen --user current
 adb shell input keyevent 82; adb shell am start -W -n app.plumen/.MainActivity | tail -2; sleep 8; adb logcat -d -s LANGTEST | tail -1
 adb exec-out screencap -p > s.png; python3 -c "
from PIL import Image; Image.open('s.png').convert('RGB').resize((540,1200)).save('t.png')" 2>/dev/null || cp s.png t.png
 base64 -w 4000 t.png | awk -v n="emu_${l%%-*}" '{print "SHOT|" n "|" NR-1 "|" $0}'
done
adb logcat -d | grep -A15 "FATAL EXCEPTION" | head -40
