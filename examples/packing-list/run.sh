#!/bin/sh
# Installs the example app on the connected phone or emulator, runs steps.json and checks the end.
set -eu
cd "$(dirname "$0")/../.."
hand=${DROIDHAND:-target/release/droidhand}
chmod +x "$hand"
mkdir -p out
trap 'adb logcat -d -b crash,main,system >out/logcat.txt' EXIT
# Every build of the example has a signature of its own.
adb uninstall example.packinglist >/dev/null 2>&1 || true
adb install examples/packing-list/packing-list.apk
"$hand" status
"$hand" call --op '{"method":"launch","path":"Packing list"}'
"$hand" call --op '{"method":"observe"}' | tee out/observe.json
"$hand" call --text --op - < examples/packing-list/steps.json | tee out/batch.txt
"$hand" call --op '{"method":"capture"}' --out-body out/capture.jpg | tee out/capture.json
grep -q '2 of 4 packed' out/batch.txt
# The commands of the README, then the one of the skill, for which Settings has to scroll.
"$hand" call --op '{"method":"launch","path":"Settings"}'
"$hand" call --text --op '{"method":"batch","observe":true,"steps":[
  {"step":"launch","path":"Settings"},
  {"step":"act","target":{"by":"locator","name":"Display"},"kind":{"action":"invoke"}},
  {"step":"read","text":"dark"}]}'
"$hand" call --text --op '{"method":"batch","observe":true,"steps":[
  {"step":"launch","path":"Settings"},
  {"step":"act","target":{"by":"locator","name":"Battery"},"kind":{"action":"invoke"}},
  {"step":"read","text":"%"}]}'
DROIDHAND=$hand sh examples/packing-list/measure.sh | tee out/numbers.txt
"$hand" remove
