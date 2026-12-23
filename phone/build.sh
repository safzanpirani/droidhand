#!/bin/sh
# Builds droidhand.jar, the part that runs on the phone. Needs a JDK (17 or later) and the
# Android SDK in $ANDROID_HOME with a platform (36 or later) and build-tools.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
platform=$(ls -d "$sdk"/platforms/android-* | sort -V | tail -1)
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir "$out/classes"
javac -Xlint:-options --release 11 -classpath "$platform/android.jar" -d "$out/classes" $(find "$here/src" -name '*.java')
"$tools/d8" --release --min-api 33 --lib "$platform/android.jar" --output "$out/droidhand.jar" $(find "$out/classes" -name '*.class')
mkdir -p "$here/../dist"
cp "$out/droidhand.jar" "$here/../dist/droidhand.jar"
ls -l "$here/../dist/droidhand.jar"
