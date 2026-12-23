#!/bin/sh
# Runs the cases in smoke.txt on the connected phone. A case is a pattern the reply has to contain,
# a tab, and a list of steps. Needs `droidhand` on the PATH and an unlocked phone.
cd "$(dirname "$0")" || exit 1
failed=0 total=0
tab=$(printf '\t')
while IFS="$tab" read -r want steps; do
  case $want in ''|'#'*) echo "$want"; continue ;; esac
  total=$((total + 1))
  reply=$(droidhand call --op "{\"method\":\"batch\",\"observe\":true,\"steps\":$steps}" </dev/null)
  ms=$(printf %s "$reply" | sed 's/.*"elapsed_ms"://; s/}.*//')
  if printf %s "$reply" | grep -qE -- "$want"; then echo "  ok     $ms ms  $want"
  else failed=$((failed + 1)); echo "  FAILED $ms ms  $want"; printf %s "$reply" | cut -c1-1500; echo; fi
done < smoke.txt
echo "$((total - failed)) of $total passed"
[ "$failed" = 0 ]
