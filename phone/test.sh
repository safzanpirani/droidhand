#!/bin/sh
# Listing and input safety tests. Needs a JDK only.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src="$here/src/dev/droidhand"
javac -d "$out" "$src/Node.java" "$src/Outline.java" "$src/Beside.java" "$src/Rows.java" "$src/Kept.java" "$src/Guard.java" "$src/Discreet.java" "$src/Words.java" "$src/Refusal.java" "$src/AppNames.java" "$here/test/dev/droidhand/OutlineTest.java"
java -cp "$out" dev.droidhand.OutlineTest
