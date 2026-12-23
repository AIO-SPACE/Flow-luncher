#!/usr/bin/env bash
# Requires Bash, Linux x86-64, JDK 17+, Android platform/build tools 35, NDK r27c, Rust.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the NDK folder}"
BT=${BUILD_TOOLS:-"${ANDROID_HOME}/build-tools/35.0.0"}
JAR=${ANDROID_JAR:-"${ANDROID_HOME}/platforms/android-35/android.jar"}
NDK="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/aarch64-linux-android26-clang"
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$NDK/x86_64-linux-android26-clang"
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
mkdir -p build
rm -rf build/{lib,dex,classes,gen}
mkdir -p build/{lib/arm64-v8a,lib/x86_64,dex,classes,gen}
for TARGET in aarch64-linux-android x86_64-linux-android; do
  cargo build --release --locked --target "$TARGET"
  ABI=arm64-v8a
  if [[ "$TARGET" == x86_64* ]];then ABI=x86_64;fi
  cp target/"$TARGET"/release/libflowrust.so build/lib/"$ABI"/
done
if [[ "${1:-}" == native ]]; then exit 0;fi
"$BT/aapt2" compile --dir android/res -o build/res.zip
"$BT/aapt2" link -o build/base.apk --custom-package dev.flowrust --manifest android/AndroidManifest.xml -I "$JAR" --java build/gen build/res.zip
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 -classpath "$JAR" -d build/classes $(find android/java build/gen -name '*.java')
(cd build/classes && zip -q -r -FS ../classes.jar .)
"$BT/d8" --lib "$JAR" --min-api 26 --release --output build/dex build/classes.jar
(cd build && zip -q -0 -r base.apk lib && cd dex && zip -q ../base.apk classes*.dex)
"$BT/zipalign" -P 16 -f 4 build/base.apk build/aligned.apk
KS="${FLOW_KEYSTORE:-$PWD/build/debug.jks}"
export FLOW_PASSWORD="${FLOW_PASSWORD:-android}"
if [[ ! -e "$KS" ]];then
  keytool -genkeypair -keystore "$KS" -storepass:env FLOW_PASSWORD -keypass:env FLOW_PASSWORD -alias flowrust -dname "CN=Flow Rust Development" -keyalg RSA -keysize 3072 -validity 10000
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass env:FLOW_PASSWORD --out build/FlowRust.apk build/aligned.apk
"$BT/apksigner" verify --verbose build/FlowRust.apk
"$BT/zipalign" -c -P 16 4 build/FlowRust.apk
cp build/FlowRust.apk build/FlowRust-0.7.apk
