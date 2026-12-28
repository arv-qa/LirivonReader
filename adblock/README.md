# :adblock

The filter engine for Clean Web: Brave's [adblock-rust](https://github.com/brave/adblock-rust) (MPL-2.0), pinned to 0.13.7, called through JNI.

- `rust/` is the JNI crate. `cargo test` in that folder runs its tests on the host.
- `FilterEngine` is the interface the app uses; `AdblockRustEngine` implements it.
- The build downloads EasyList and EasyPrivacy into the APK's assets (`filterlists/`). The app compiles them on first start and after each update, and keeps the compiled engine on disk.

## Building

Gradle builds the native library with cargo-ndk for arm64-v8a only, so the app needs a 64-bit ARM phone and does not run on x86_64 emulators. You need:

- Rust (rustup), with `rustup target add aarch64-linux-android`
- `cargo install cargo-ndk --version 4.1.2 --locked`
- An Android NDK, found through `ANDROID_NDK_HOME` or the SDK's `ndk/` folder
