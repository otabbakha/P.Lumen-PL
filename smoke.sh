export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -2
ls $ANDROID_AVD_HOME; ls -l /dev/kvm; df -h / | tail -1; emulator -list-avds
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot > emu.log 2>&1 &
timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { cat emu.log | tail -40; exit 1; }
adb root; sleep 4; adb wait-for-device; adb logcat -G 8M
adb shell svc wifi disable; adb shell svc data disable; sleep 2
adb shell cmd uimode night yes; adb install -g old.apk; adb shell cmd locale set-app-locales app.plumen --locales en
adb shell settings put global sysui_demo_allowed 1
D="adb shell am broadcast -a com.android.systemui.demo -e command"
$D enter; $D clock -e hhmm 1000; $D battery -e level 100 -e plugged false; $D network -e wifi show -e level 4 -e fully true; $D network -e mobile show -e level 4 -e datatype none; $D notifications -e visible false
adb shell am start -W -n app.plumen/.MainActivity | tail -1; sleep 9
python3 smoke.py open hello; adb exec-out screencap -p > hello.png; base64 -w 3000 hello.png | sed "s/^/B64hello /"
adb logcat -d | grep -c 'FATAL EXCEPTION'
