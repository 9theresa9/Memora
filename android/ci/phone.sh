#!/usr/bin/env bash
set -euo pipefail
export ANDROID_USER_HOME="$RUNNER_TEMP/android-user"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
free -h
sed -i -e 's/^hw.lcd.width *=.*/hw.lcd.width=720/' -e 's/^hw.lcd.height *=.*/hw.lcd.height=1560/' \
    -e 's/^hw.lcd.density *=.*/hw.lcd.density=294/' "$ANDROID_AVD_HOME/JournalPhone.avd/config.ini"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
adb start-server
emulator="$ANDROID_HOME/emulator/emulator"
"$emulator" -list-avds
"$emulator" -accel-check
df -h "$HOME"
log="$RUNNER_TEMP/emulator.log"
nohup "$emulator" -avd JournalPhone -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader -camera-back none -camera-front none -cores 2 -memory 2048 -partition-size 2048 \
  >"$log" 2>&1 </dev/null &
pid=$!
echo "$pid" > "$RUNNER_TEMP/emulator.pid"
for i in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then break; fi
  if adb get-state 2>/dev/null | grep -qx device; then adb devices; exit 0; fi
  sleep 2
done
tail -90 "$log"
exit 1
