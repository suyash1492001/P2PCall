#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
apk=android/app/build/outputs/apk/release/app-release.apk
[[ -s "$apk" ]] || { echo "Build first with npm run build:apk"; exit 1; }
command -v adb >/dev/null || { echo "Add Android platform-tools to PATH"; exit 1; }
devices=()
while read -r id state rest; do
  if [[ "$state" == device && "$id" != emulator-* && "$id" != *:* ]]; then
    devices+=("$id")
  fi
done < <(adb devices)
if [[ ${#devices[@]} != 2 ]]; then
  echo "Connect exactly two USB phones and authorize debugging on both."
  adb devices
  exit 1
fi
for id in "${devices[@]}"; do
  echo "Installing on $id"
  adb -s "$id" install -r "$apk"
done
echo "Open P2PCall on both phones. Choose Host a room on one and Join a room on the other."
