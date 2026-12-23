#!/bin/sh
# Builds packing-list.apk, a small app to try droidhand on. Needs a JDK and the Android SDK.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
platform=$(ls -d "$sdk"/platforms/android-* | sort -V | tail -1)
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir "$out/classes"
javac -Xlint:-options --release 11 -classpath "$platform/android.jar" -d "$out/classes" "$here"/src/*.java
"$tools/d8" --release --min-api 33 --lib "$platform/android.jar" --output "$out" $(find "$out/classes" -name '*.class')
"$tools/aapt2" link -I "$platform/android.jar" --manifest "$here/AndroidManifest.xml" -o "$out/app.apk"
(cd "$out" && jar uf0 app.apk classes.dex)
"$tools/zipalign" 4 "$out/app.apk" "$out/aligned.apk"
keytool -genkeypair -keystore "$out/key" -storepass packing -alias key -keyalg RSA -dname CN=example 2>/dev/null
"$tools/apksigner" sign --v4-signing-enabled false --ks "$out/key" --ks-pass pass:packing --out "$here/packing-list.apk" "$out/aligned.apk"
ls -l "$here/packing-list.apk"
