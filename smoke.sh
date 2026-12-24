export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -2
ls $ANDROID_AVD_HOME; ls -l /dev/kvm; df -h / | tail -1; emulator -list-avds
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -no-snapshot > emu.log 2>&1 &
timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { cat emu.log | tail -40; exit 1; }
adb root; sleep 4; adb wait-for-device; adb logcat -G 8M
adb install -g app/build/outputs/apk/release/*.apk
adb shell appwidget grantbind --package app.plumen --user 0
echo "== FIRST START"; adb shell am start -W -n app.plumen/.MainActivity | tail -4; sleep 15
python3 smoke.py list first
adb shell am force-stop app.plumen
cat > settings.xml <<X
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map><boolean name="demo" value="true" /><boolean name="setup_done" value="true" /><boolean name="notes_asked" value="true" /><int name="terms_accepted" value="11" /></map>
X
O=$(adb shell stat -c %u /data/data/app.plumen | tr -d '\r')
adb push settings.xml /data/data/app.plumen/shared_prefs/settings.xml; adb shell chown $O:$O /data/data/app.plumen/shared_prefs/settings.xml; adb shell restorecon -R /data/data/app.plumen/shared_prefs
echo "== DEMO"; adb shell am start -W -n app.plumen/.MainActivity | tail -3; sleep 12
python3 smoke.py list home
python3 smoke.py tour
adb shell cmd jobscheduler run -f app.plumen 0; for i in $(adb shell dumpsys jobscheduler | grep -oE "JOB #u0a[0-9]+/[0-9]+.*app.plumen" | grep -oE "/[0-9]+" | tr -d / | sort -u); do adb shell cmd jobscheduler run -f app.plumen $i; done; sleep 8
echo "== WIDGETS"; adb shell dumpsys appwidget | grep -A12 "app.plumen" | grep -iE "views=|provider=|Error" | head
echo "== SELFTEST"; adb logcat -d -s SELFTEST | tail -14 | cut -c30-
echo "== PROBLEMS"; adb logcat -d --uid=$O | grep -E "FATAL|E AndroidRuntime|ClassNotFound|NoSuchMethod|NoClassDef|NoSuchField|Could not (create|instantiate)|SerializationException|UnsatisfiedLink|NotFoundException|Worker result (FAIL|RETRY)" | head -40; adb logcat -d | grep -c "FATAL EXCEPTION"; unzip -lv app/build/outputs/apk/release/*.apk | grep -E "dex|total|files"; ls -l app/build/outputs/apk/release/*.apk
adb shell pidof app.plumen
