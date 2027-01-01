#!/usr/bin/env bash
set -euo pipefail
# Sourced by device.sh so the parent can diagnose a premature exit.
export ANDROID_USER_HOME="$RUNNER_TEMP/android-user"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
free -h
# The stock Pixel profile asks for 6 GiB of userdata, which can exceed
# the free space on a hosted runner once Gradle and the SDK are installed.
python3 - "$ANDROID_AVD_HOME/JournalPhone.avd/config.ini" <<'PYTHON'
from pathlib import Path
import sys
path = Path(sys.argv[1])
config = {
    "hw.lcd.width": "720", "hw.lcd.height": "1560", "hw.lcd.density": "294",
    "disk.dataPartition.size": "2G", "hw.sdCard": "no", "hw.ramSize": "2048", "hw.keyboard": "yes"
}
lines = [line for line in path.read_text().splitlines() if line.partition("=")[0].strip() not in config]
lines.extend(f"{key}={value}" for key, value in config.items())
path.write_text("\n".join(lines) + "\n")
PYTHON
export PATH="$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_SERIAL=emulator-5554
adb start-server
if adb devices | grep -q "^$ANDROID_SERIAL[[:space:]]"; then
  echo "Disposable emulator slot already occupied" >&2
  exit 1
fi
# Emulator 37.3.10 exited with SIGSEGV during the first Compose suite.
# Keep the API 35 AVD and KVM, but use the archived API 35-era engine and
# its indirect SwiftShader renderer. Never replace the runner's shared SDK.
# https://developer.android.com/studio/emulator_archive (35.6.11 Stable, Linux)
engine=$(mktemp -d "$RUNNER_TEMP/journal-emulator.XXXXXX")
curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
  --retry 2 --max-time 180 -o "$engine/emulator.zip" \
  https://dl.google.com/android/repository/emulator-linux_x64-13610412.zip
echo "2fe2b56fe93ce75e1d478a40162131381d911c355efeaedb54dd1e0d0897a5cf  $engine/emulator.zip" | sha256sum --check
unzip -q "$engine/emulator.zip" -d "$engine"
emulator="$engine/emulator/emulator"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
"$emulator" -no-window -version
grep '^Pkg.Revision=' "$ANDROID_HOME/system-images/android-35/default/x86_64/source.properties"
"$emulator" -list-avds
"$emulator" -accel-check
df -h "$HOME"
log="$RUNNER_TEMP/emulator.log"
nohup "$emulator" -avd JournalPhone -port 5554 -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader_indirect -feature -Vulkan -camera-back none -camera-front none -cores 2 -memory 2048 -partition-size 2048 \
  >"$log" 2>&1 </dev/null &
pid=$!
echo "$pid" > "$RUNNER_TEMP/emulator.pid"
for i in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then break; fi
  if timeout 5 adb get-state 2>/dev/null | grep -qx device; then
    if ! kill -0 "$pid" 2>/dev/null; then break; fi
    grep -E 'gpu mode |Graphics Adapter Android Emulator|Setting display:' "$log" || true
    adb devices
    return 0
  fi
  sleep 2
done
tail -90 "$log"
exit 1
