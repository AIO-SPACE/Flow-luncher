#!/usr/bin/env bash
# Build only for a disposable emulator, using the same signing key as the test target.
set -euo pipefail
cd "$(dirname "$0")/.."
TARGET=${1:-dev.flowrust.home}
DIR=build/touch-${TARGET##*.}
mkdir -p "$DIR"/{classes,dex}
BT=${BUILD_TOOLS:-"${ANDROID_HOME}/build-tools/35.0.0"}
JAR=${ANDROID_JAR:-"${ANDROID_HOME}/platforms/android-35/android.jar"}
cat >"$DIR/AndroidManifest.xml" <<MANIFEST
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="${TARGET}.qa">
 <uses-sdk android:minSdkVersion="26" android:targetSdkVersion="35" />
 <application android:label="Flow QA" android:allowBackup="false"/>
 <instrumentation android:name="dev.flowrust.InteractionProbe" android:targetPackage="$TARGET"/>
</manifest>
MANIFEST
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -classpath "$JAR:build/classes" -d "$DIR/classes" qa/InteractionProbe.java
"$BT/aapt2" link -o "$DIR/base.apk" --manifest "$DIR/AndroidManifest.xml" -I "$JAR"
(cd "$DIR/classes" && zip -q -r -FS ../classes.jar .)
"$BT/d8" --lib "$JAR" --min-api 26 --release --output "$DIR/dex" "$DIR/classes.jar"
(cd "$DIR/dex" && zip -q ../base.apk classes*.dex)
"$BT/zipalign" -f 4 "$DIR/base.apk" "$DIR/aligned.apk"
export FLOW_PASSWORD=${FLOW_PASSWORD:-android}
"$BT/apksigner" sign --ks "${FLOW_KEYSTORE:-$PWD/build/debug.jks}" --ks-pass env:FLOW_PASSWORD --out "$DIR/probe.apk" "$DIR/aligned.apk"
echo "adb install -r $DIR/probe.apk"
echo "adb shell am instrument -w $TARGET.qa/dev.flowrust.InteractionProbe"
