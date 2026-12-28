# NovelReader

An ad-free Android app for reading web novels and books. It has two sections, chosen on the welcome screen:

- **Web Novels** is a shelf of novels, each added by the page that lists its chapters, from Chrome's Share menu or by its address. The reader's place is kept in every mode, and chapters can be downloaded to read offline.
- **Books** reads EPUB, PDF, Kindle, MOBI, FB2 and CBZ files from the phone or from a link. A book whose text is locked by copy protection can't be opened.

![Design previews of the welcome screen, the Books library and its side menu](docs/design/welcome-and-books.png)

![Design previews of the shelf, a novel's page, the reading view and the offer to add another novel](docs/design/web-novels.png)

The user guide, [readme.html](readme.html), covers every feature and the version history. GitHub shows its source, so download it and open it in a browser.

## Modes

A web novel's pages show in one of three modes:

- **Normal Web** (default): the site unfiltered.
- **Clean Web**: the site with ads and trackers filtered out.
- **Reader**: the chapter text extracted from the page and shown natively.

## Install

Download the APK from the [latest release](https://github.com/arv-qa/Novel-Reader/releases/latest). It needs a 64-bit ARM phone with Android 10 or newer. The app checks for new versions once a day.

## Stack

- Kotlin, Jetpack Compose
- Android WebView, with filtering by Brave's adblock-rust through JNI
- [Readium](https://github.com/readium/kotlin-toolkit) for EPUB books
- Code from [foliate-js](https://github.com/johnfactotum/foliate-js), and [ebook-rs](https://github.com/SV-stark/ebook-rs), rewritten in Kotlin, for Kindle and MOBI books, which are converted to EPUB
- Android's own PDF renderer for PDF files
- Room and SharedPreferences for local data
- minSdk 29 (Android 10), targetSdk 36

## Modules

- `:app` is the application, organized by package.
- `:adblock` is the native filter library. Its [README](adblock/README.md) lists what a build needs besides the Android SDK and JDK 17.

## Build and release

`./gradlew assembleRelease lint testDebugUnitTest` builds the APK, signed with the debug key, and runs the checks. The Build workflow does the same when run by hand.

To release, change `versionCode` and `versionName` in `app/build.gradle.kts`, add the notes as `docs/releases/v<versionName>.md`, and add the version to the history in `readme.html`. Once that is on `main`, the Release workflow tags it, and the tag's build publishes the signed APK as a GitHub release.

## Design

The technical design spec is kept outside the repo. Ask the project owner for access.

## Contributing

Read [CLAUDE.md](CLAUDE.md) before writing code. It holds the coding guidelines for people and AI assistants alike.

## Licence

[Apache 2.0](LICENSE)
