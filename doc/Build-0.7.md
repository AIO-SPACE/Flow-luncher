# Building Flow Rust 0.7

The project uses the included Linux x86-64 build script; it is not a Gradle project. Required build environment: Rust 1.89.0 with `aarch64-linux-android` and `x86_64-linux-android` targets, OpenJDK 17 or newer, Android SDK platform 35, Android Build Tools 35.0.0, Android NDK r27c (27.2.12479018), Bash and the `zip` utility.

```bash
rustup toolchain install 1.89.0 --profile minimal
rustup override set 1.89.0
rustup target add aarch64-linux-android x86_64-linux-android
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
cargo test --locked
bash build.sh
```

The script compiles both native ABIs, packages Android resources and Java classes, aligns the APK for 16 KiB page compatibility, signs it with a local development keystore, verifies the signature/alignment, and writes `build/FlowRust.apk` plus `build/FlowRust-0.7.apk`.

Set `FLOW_KEYSTORE` and `FLOW_PASSWORD` to use a persistent signing identity. A build signed with a new local key cannot update an APK signed by a different key. Export your launcher backup before changing signing identities.

This session did not contain the required Rust/Android toolchains, so the instructions have not been executed here. See `Verification-0.7.md` for exact checks that remain outstanding.
