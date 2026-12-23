#!/bin/sh
# Times droidhand on the example app, as its answers report it. Needs jq.
set -eu
hand=${DROIDHAND:-droidhand}
"$hand" call --op '{"method":"launch","path":"Packing list"}' >/dev/null
time_it() {
  name=$1 op=$2 all=
  for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    ms=$("$hand" call --op "$op" | jq -e 'if .ok then .elapsed_ms else error(.error.message) end')
    all="$all $ms"
  done
  echo "$name: median $(printf '%s\n' $all | sort -n | sed -n 11p) ms on the phone"
}
time_it 'read the screen' '{"method":"observe"}'
time_it 'press a box' '{"method":"act","target":{"by":"locator","name":"Headlamp"},"kind":{"action":"invoke"}}'
time_it 'press a box and read' '{"method":"batch","observe":true,"steps":[{"step":"act","target":{"by":"locator","name":"Headlamp"},"kind":{"action":"invoke"}}]}'
time_it 'take a picture' '{"method":"capture"}'
