## What a build needs

- The Android SDK and JDK 17
- Rust, with `rustup target add aarch64-linux-android`
- `cargo install cargo-ndk --version 4.1.2 --locked`
- An Android NDK, found through `ANDROID_NDK_HOME` or the SDK's `ndk/` folder

The app runs on 64-bit ARM only, so it doesn't start on x86_64 emulators.

## Build and check

```
./gradlew assembleRelease lint testDebugUnitTest
```

This builds the APK, signed with the debug key, and runs the checks. The build downloads EasyList and EasyPrivacy into the APK. The **Build** workflow on GitHub does the same when run by hand. `cargo test` in `adblock/rust` runs the filter library's own tests.

## Release a version

1. Change `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add the notes as `docs/releases/v<versionName>.md`. The app shows them to readers after they update.
3. Add the version to the history in `readme.html`, and explain it in simple words in `docs/wiki/Updates.md`, and make it the latest version there and in `docs/wiki/Home.md`.
4. Merge it to `main` through a pull request.

The **Release** workflow then tags the version, and the tag's build publishes the signed APK as a GitHub release. The app finds it there on its next daily check.

## Change this wiki

The pages are in the repository's `docs/wiki` folder. Change them there through a pull request. Once it is on `main`, the **Wiki** workflow publishes them, over any edit made on the wiki itself.

## Rules to keep

- Update [CLAUDE.md](https://github.com/arv-qa/LirivonReader/blob/main/CLAUDE.md)'s guidance when the project changes, and read it before writing code.
- Keep the package name and the signing key. Without them, an update can't install over the app.
- Keep the exported Room schemas in `app/schemas`. The app moves older databases forward from them.
- Never create another repository under the project's old name, Novel-Reader. Versions up to 8.2.0 find updates through GitHub's redirect from it.

## Licence

Lirivon is under the [Apache 2.0 licence](https://github.com/arv-qa/LirivonReader/blob/main/LICENSE). Readium is under BSD 3-Clause, foliate-js and ebook-rs under MIT, and adblock-rust under MPL 2.0.
