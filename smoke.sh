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

for t in ClimateTile ChargeTile; do adb shell cmd statusbar add-tile app.plumen/app.plumen.quick.$t; done; sleep 2
adb logcat -d -s SELFTEST | tail -8
adb shell cmd statusbar expand-settings; sleep 6; python3 smoke.py open tiles
for t in ClimateTile ChargeTile; do adb shell cmd statusbar expand-settings; sleep 3; adb shell cmd statusbar click-tile app.plumen/app.plumen.quick.$t; sleep 6; python3 smoke.py open $t; adb shell dumpsys activity services app.plumen | grep -i "ServiceRecord" ; done
echo "crashes:"; adb logcat -d | grep -c 'FATAL EXCEPTION'; adb logcat -d | grep -iE "app.plumen|plumen" | grep -E " [EF] |Exception|NoSuch|ClassNotFound" | tail -30
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
