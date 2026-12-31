## What a build needs

- The Android SDK and JDK 17
- Rust, with `rustup target add aarch64-linux-android`
- `cargo install cargo-ndk --version 4.1.2 --locked`
- An Android NDK, found through `ANDROID_NDK_HOME` or the SDK's `ndk/` folder

The app has code for 64-bit ARM only. Google's x86_64 emulator images of Android 11 and later, with Google APIs, translate it and can run the app.

## Build and check

```
./gradlew assembleRelease lint testDebugUnitTest
```

This builds the APK, signed with the debug key, and runs the checks. The build downloads EasyList and EasyPrivacy into the APK. The **Build** workflow on GitHub does the same when run by hand.

## The test on an emulator

After each build the **Build** workflow opens the APK on an emulator with Android 14. `.github/emulator/try_app.py` goes through the app by what is on the screen: the welcome screen, a web page with a word looked up, a page in Reader Mode, the bar at the top that goes and comes back, the Back, Forward and Refresh buttons, Settings from a chapter and from the shelf, a book, incognito mode, look up, read aloud and highlights. It also stops the page's process, to see that the app stays open, and pauses read aloud as a headset does. It fails when something isn't there or the app crashed, and keeps pictures and the log as **screens** on the run's page. A release is published only when it passes.

To try a published version without building, run the workflow by hand with its version, such as `v9.5.0`, or with the number of the run that built an APK. With a phone or an emulator connected, `python3 .github/emulator/try_app.py <apk>` does the same on your computer. It installs the app there, so don't use a phone whose library you want to keep.

`cargo test` in `adblock/rust` runs the filter library's own tests.

## Release a version

1. Change `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add the notes as `docs/releases/v<versionName>.md`. The app shows them to readers after they update.
3. Add the version to the history in `readme.html`, and explain it in simple words in `docs/wiki/Updates.md`, and make it the latest version there and in `docs/wiki/Home.md`.
4. Merge it to `main` through a pull request.

The **Release** workflow then tags the version, and the tag's build tries the signed APK on an emulator and publishes it as a GitHub release. When the emulator itself failed, re-run the failed jobs on the run's page, which builds nothing again. The app finds it there the next time it is opened, or on its next daily check.

## Signing

- **Releases** are signed by the tag's build, with a key that is only in the repository's GitHub secrets and in the owner's own backup. It is never in the repository. The build needs the secrets `RELEASE_KEYSTORE_BASE64` and `RELEASE_KEYSTORE_PASSWORD`.
- **Builds on your own computer, and check builds,** are signed with a debug key. They can't install over a released app, so uninstall that first, and save a backup before you do.

To check that an APK is a real release, run `apksigner verify --print-certs` on it. The certificate's SHA-256 has to be:

```
94cd8565fad46f03696f14733a95b5567fa306f0fc41f317b34d29feb38ac97a
```

## Change this wiki

The pages are in the repository's `docs/wiki` folder. Change them there through a pull request. Once it is on `main`, the **Wiki** workflow publishes them, over any edit made on the wiki itself.

## Rules to keep

- Update [CLAUDE.md](https://github.com/arv-qa/LirivonReader/blob/main/CLAUDE.md)'s guidance when the project changes, and read it before writing code.
- Keep the package name and the signing key. Without them, an update can't install over the app.
- Keep the exported Room schemas in `app/schemas`. The app moves older databases forward from them.
- Never create another repository under the project's old name, Novel-Reader. Versions up to 8.2.0 find updates through GitHub's redirect from it.

## Licence

Lirivon is under the [Apache 2.0 licence](https://github.com/arv-qa/LirivonReader/blob/main/LICENSE). Readium is under BSD 3-Clause, foliate-js and ebook-rs under MIT, and adblock-rust under MPL 2.0.
