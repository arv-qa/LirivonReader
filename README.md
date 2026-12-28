# Lirivon

An ad-free Android app for reading web novels and books, with a section for each. Web Novels keeps a shelf of novels from the web and strips the ads from their pages. Books is an e-reader for the book files you have: EPUB, PDF, Kindle, MOBI, FB2 and CBZ comics. A welcome screen asks which one to open.

<img src="docs/design/welcome.png" alt="Design preview of the welcome screen, with a Web Novels button and a Books button" width="280">

The user guide, [readme.html](readme.html), covers every feature and the version history. GitHub shows its source, so download it and open it in a browser.

## Books

![Design previews of the library, its view and filter menu, a book being read and the side menu](docs/design/books.png)

- **Add books** from files, a whole folder, or a link, including share links from Google Drive, Dropbox and OneDrive. Files on the phone are read from where they are.
- **Library** as a grid of covers or a list, with search, sorting, reading status and your own categories. History and bookmarks cover all your books.
- **Comics** have their own list. A folder of CBZ chapters is one comic, and each comic is read left to right, right to left or as a webtoon you scroll.
- **Reading:** pages that slide or curl, or scrolling; text size, font, margins, themes and brightness; a slider through the book and its contents.
- **Highlights and notes, bookmarks, search and read aloud.**

| File | How it opens |
| --- | --- |
| EPUB | As it is |
| Kindle and MOBI (.mobi, .prc, .azw, .azw3, .azw8, .kfx), FB2 | Converted to an EPUB on the phone, with the same features |
| PDF | Page by page, with zoom, themes and bookmarks. Search, read aloud and passwords need Android 15, or Android 12 to 14 with recent system updates |
| CBZ comics | Page by page with zoom, or as a webtoon to scroll, with bookmarks |

A book whose text is locked by copy protection can't be opened.

## Web Novels

![Design previews of the shelf, a novel's page, the reading view and the offer to add another novel](docs/design/web-novels.png)

- **Add a novel** by the page that lists its chapters, from Chrome's Share menu or by its address. Without a page like that, add it from a chapter, and the list grows as you read or download.
- **Your place** is kept in every mode, and **Continue** goes back to it.
- **Download chapters** to read offline.
- **Bookmarks, history, highlights, tabs and read aloud.**

A novel's pages show in one of three modes:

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
