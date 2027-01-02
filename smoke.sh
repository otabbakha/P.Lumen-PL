export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
IMG="system-images;android-34;google_apis;x86_64"
if [ $1 = new ]; then S=$ANDROID_HOME/cmdline-tools/latest/bin; $S/sdkmanager --list 2>/dev/null | grep -oE "system-images;android-[0-9.]+;google_apis(_ps16k)?;x86_64" | sort -uV | tail -5; IMG=$($S/sdkmanager --list 2>/dev/null | grep -oE "system-images;android-[0-9.]+;google_apis(_ps16k)?;x86_64" | sort -uV | tail -1); echo "RES image $IMG"; yes | $S/sdkmanager "$IMG" | tail -1; fi
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "$IMG" -d pixel_6 | tail -2
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swangle_indirect -no-snapshot > emu.log 2>&1 &
timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
adb root; sleep 4; adb wait-for-device; adb shell settings put secure immersive_mode_confirmations confirmed
pip install -q pillow 2>&1 | tail -1
if [ $1 = probe ]; then adb install -g old.apk; timeout 1500 python3 -u probe.py; else adb install -g new.apk; adb shell am start -W -n app.plumen/.MainActivity | tail -1; sleep 10; timeout 4800 python3 -u bilder.py; fi
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
