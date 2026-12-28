# NovelReader

An ad-free Android app for reading web novels: a shelf of novels, each added by the page that lists its chapters, with the reader's place kept in every mode. A Books section reads EPUB, PDF, Kindle, MOBI, FB2 and CBZ files. The [user guide](readme.html) covers every feature.

## Modes

- **Normal Web** (default): the site unfiltered.
- **Clean Web**: the site with ads and trackers filtered out.
- **Reader**: the chapter text extracted from the page and shown natively.

![NovelReader UI mockup](docs/design/mockup.jpg)

## Stack

- Kotlin, Jetpack Compose, MVVM
- Android WebView, with filtering by Brave's adblock-rust through JNI
- [Readium](https://github.com/readium/kotlin-toolkit) for EPUB books
- Code from [foliate-js](https://github.com/johnfactotum/foliate-js), and [ebook-rs](https://github.com/SV-stark/ebook-rs), rewritten in Kotlin, for Kindle and MOBI books
- Room and SharedPreferences for local data
- minSdk 29 (Android 10), targetSdk 36

## Modules

- `:app` is the application, organized by package.
- `:adblock` is the native filter library.

## Design

The technical design spec is kept outside the repo. Ask the project owner for access.

## Contributing

Read [CLAUDE.md](CLAUDE.md) before writing code. It holds the coding guidelines for people and AI assistants alike.
