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
echo "== UPDATE over it"; adb install -r new.apk; adb shell dumpsys package app.plumen | grep -E "versionName|versionCode"
run 0.3.9-beta.2; sleep 2
python3 smoke.py list home
python3 smoke.py tabs
echo "== second start"; adb shell am force-stop app.plumen; adb shell am start -W -n app.plumen/.MainActivity | tail -3; sleep 8; python3 smoke.py list again
echo "== SELFTEST"; adb logcat -d -s SELFTEST | cut -c30-
echo "== PROBLEMS"; O=$(adb shell stat -c %u /data/data/app.plumen | tr -d '\r'); adb logcat -d --uid=$O | grep -E "FATAL|E AndroidRuntime|ClassNotFound|NoSuchMethod|NoClassDef|NoSuchField|Could not (create|instantiate)|SerializationException|UnsatisfiedLink|NotFoundException|Worker result (FAIL|RETRY)" | head -40; echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"
