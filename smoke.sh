python3 - "$1" <<X
import sys; s=open("smokepk14.py").read(); open("smokepk14.py","w").write(s.replace("PART",{"dd":"[(de,True,1.0)]","dh":"[(de,False,1.0)]","eh":"[(en,False,1.0),(de,True,1.5)]"}[sys.argv[1]]))
X
export PATH=$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd ANDROID_SDK_ROOT=$ANDROID_HOME; mkdir -p $ANDROID_AVD_HOME
echo no | $ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd --force -n t -k "system-images;android-34;google_apis;x86_64" -d pixel_6 | tail -2
emulator -avd t -no-window -no-audio -no-boot-anim -gpu swangle_indirect -no-snapshot > emu.log 2>&1 &
up(){ timeout 240 adb wait-for-device; for i in $(seq 90); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done; }
up; adb root; sleep 4; adb wait-for-device; adb install -g $(ls app/build/outputs/apk/release/*.apk)
pip install -q pillow 2>&1 | tail -1
adb shell am start -W -n app.plumen/.MainActivity | tail -2; sleep 10; adb logcat -c
timeout 900 python3 smokepk14.py
adb logcat -d | grep -iE "mbgl|maplibre|GLES|emulglGLES" | sort | uniq -c | sort -nr | cut -c1-250 | head -30
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION') anr: $(adb logcat -d | grep -c 'ANR in app.plumen')"; adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
