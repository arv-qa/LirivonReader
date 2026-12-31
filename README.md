# Lirivon

An ad-free Android app for reading web novels, books and comics.

- **Web Novels** keeps a shelf of novels from the web and strips the ads from their pages.
- **Books** is an e-reader for the book files you have: EPUB, PDF, Kindle, MOBI and FB2.
- **Comics** reads CBZ files as pages or as a webtoon. It is a list of its own inside Books.

A welcome screen asks which section to open, and has the novel, book and comic you read last to go on with. Above them is how long you read today.

<img src="docs/design/welcome.png" alt="Design preview of the welcome screen, with a Web Novels button, a Books button, today's reading, and the last novel, book and comic" width="280">

The user guide, [readme.html](readme.html), covers every feature and the version history. GitHub shows its source, so download it and open it in a browser. The [wiki](https://github.com/arv-qa/LirivonReader/wiki) has the same by topic, with every version explained in simple words. The pictures here and in the guide are drawn design previews, not photos of a phone.

## Web Novels

![Design previews of the shelf as a grid, a novel's page, a chapter in Clean Web with the download menu open, and the same chapter in Reader Mode](docs/design/web-novels.png)

- **Add a novel** from any of its chapters, from Chrome's Share menu or by its address. Its list has the chapters you open or download, in order, with an icon on the downloaded ones and a choice of sorting.
- **Your shelf** is a list or a grid of covers, with search, sorting and reading status. **Continue** goes back to the paragraph you stopped at. A novel's page says what it is about and whether it is ongoing or completed, when its site does. **Refresh all** updates every novel and marks those with a new chapter. **Edit address** keeps your place when a novel's site moves.
- **Three ways to read:** Normal Web (default) shows the site as it is, Clean Web filters out ads and trackers, and Reader shows just the chapter text.
- **Look up or translate** selected text with Google in all three modes, and go back, forward or refresh with the buttons in the page's menu.
- **More room for the text:** the bar at the top goes away as you scroll down a chapter, and comes back when you scroll up.
- **Download** a chapter or the whole novel to read offline, with the arrow in any of the three modes.
- **Reader** shows the chapter with its pictures, italics and tables. It has themes, text settings, highlights, search, and read aloud that goes on from chapter to chapter, pauses for calls and follows the buttons on your headphones. Bookmarks, history and tabs cover all your novels.

  ![Design previews of a chapter in Reader Mode, one with a picture, a table and a scene break, the same in the dark theme with larger text, and the text settings](docs/design/reader-mode.png)

## Books

![Design previews of the library, a book with the progress line and the way back after a link, a footnote over the page, and the text settings](docs/design/books.png)

- **Add books** from files, a whole folder, or a link, including share links from Google Drive, Dropbox and OneDrive. New books in a folder you added are found by themselves. Files on the phone are read from where they are.
- **Your library** is a grid of covers or a list, with search, sorting, reading status, your own categories, and groups by series or author. **Continue** opens the last book at your place.
- **Reading:** pages that slide or curl, or scrolling; text size, margins, themes and brightness; your own fonts; footnotes over the page; a line with your progress; a slider through the book and its contents.
- **Highlights and notes, look up, search and read aloud** in the whole book, and one list of the highlights in all your novels and books.

  ![Define in the menu over selected text, the read aloud options, the side menu with Highlights, and the list of highlights](docs/design/look-up-aloud-highlights.png)
- **Bookmarks and history** cover all your books and comics.

| File | How it opens |
| --- | --- |
| EPUB | As it is |
| Kindle and MOBI (.mobi, .prc, .azw, .azw3, .azw8, .kfx), FB2 | Converted to an EPUB on the phone, with the same features |
| PDF | Page by page, with zoom, themes and bookmarks. Search, read aloud and passwords need Android 15, or Android 12 to 14 with recent system updates |

A book whose text is locked by copy protection can't be opened.

## Comics

![Design previews of the comics list, a comic's page with its controls, the reading direction setting, and a webtoon](docs/design/comics.png)

- **Add comics** (CBZ) from files, a folder or a link. A folder of chapters becomes one comic, and files you put in it later show up as new chapters.
- **Your comics** have a list of their own, apart from your other books, with the same grid or list, search, sorting, status and categories.
- **Reading direction:** left to right, right to left as for manga, or a webtoon you scroll. The slider runs the same way, and each comic remembers its own.
- **Chapters follow each other:** turn or scroll past the last page and the next one opens. Contents lists them all.
- **Pages** zoom with two fingers and turn with a slide or a curl, in their own colours. Bookmark any of them.

## Reading stats

![Design previews of the reading stats, the same screen scrolled down, the goals, and a book that says how long the rest takes](docs/design/reading-stats.png)

- **Reading time** in web novels, books and comics, with the chapters, pages and books finished, by week, month, year or in all.
- **Streaks and goals:** days in a row, minutes a day and books a year.
- **Time left** in a chapter, book or comic, at your own pace.
- **On your phone only,** and in your backups. Turn it off or clear it in the same screen.

## Settings and appearance

![Design previews of Settings, Appearance with its light and dark themes, Appearance in the Midnight theme, and the shelf in the Paper theme](docs/design/appearance.png)

- **Themes:** five light and five dark, or the colours of your wallpaper on Android 12 and newer.
- **Mode:** as your phone is, always light or always dark.
- **Date and time formats,** as on the phone or your own choice.
- **One Settings screen,** in the ⋮ menu of Web Novels, Books and an open web novel chapter, also has reading stats, storage and backups, feedback and updates.

## Dark mode

![Design previews in dark mode: the shelf, a novel's page, a chapter in Reader Mode and the Books library](docs/design/night-mode.png)

The app is dark when your phone is, unless you pick Light or Dark in Appearance. Pages in Reader Mode and in books follow the app too, until you pick a theme for them. Websites keep their own colours.

## Incognito mode

![Design previews of the side menu with Go to incognito mode, the lock, and the Web Novels shelf and the library in incognito mode](docs/design/incognito.png)

- **A second library** with its own web novels, books, comics, history, bookmarks, reading stats, settings and website sign-ins. Nothing you do in one mode shows in the other.
- **Open it** from the side menu of Web Novels or Books, with your fingerprint or the phone's PIN. The app always starts in normal mode.
- **Kept private:** downloads stay out of the app's folder and out of the automatic backups, screenshots are blocked, and notifications show no titles.
- **Not hidden:** websites and your internet provider still see your visits.
- **Back it up yourself** with ⋮ > Settings > Storage and backups inside incognito mode, as uninstalling the app deletes that library.

## In every section

- **Hold to select:** press and hold a novel, book or comic, tap others, and remove them or change their status together.
- **One folder on your phone,** named Lirivon, holds downloaded chapters, books added by a link, backups and logs. With the access it asks for, the folder stays if you uninstall the app.
- **Storage and backups,** in Settings, shows the last backup, where your files are and the room they take.
- **Automatic backups** keep your library, places, bookmarks and highlights, and come back by themselves when you install the app again.
- **Cloud backup,** if you turn it on, keeps one backup file updated in your own cloud, such as Google Drive, every few hours.
- **Light on the battery:** a web page pauses while something covers it.
- **Small to download:** about 5 MB, with no ads and no account.

## Install

Download the APK from the [latest release](https://github.com/arv-qa/LirivonReader/releases/latest). It needs a 64-bit ARM phone with Android 10 or newer. The first time it opens, tap **Allow access** so it can make its folder. The app checks for new versions when you open it and once a day, and offers them on its welcome screen.

## Stack

- Kotlin, Jetpack Compose
- Android WebView, with filtering by Brave's adblock-rust through JNI
- [Readium](https://github.com/readium/kotlin-toolkit) for EPUB books
- Code from [foliate-js](https://github.com/johnfactotum/foliate-js), and [ebook-rs](https://github.com/SV-stark/ebook-rs), rewritten in Kotlin, for Kindle and MOBI books, which are converted to EPUB
- Android's own PDF renderer for PDF files, and the same page view for CBZ comics
- Room and SharedPreferences for local data
- minSdk 29 (Android 10), targetSdk 36

## Modules

- `:app` is the application, organized by package.
- `:adblock` is the native filter library. Its [README](adblock/README.md) lists what a build needs besides the Android SDK and JDK 17.

## Build and release

`./gradlew assembleRelease lint testDebugUnitTest` builds the APK, signed with the debug key, and runs the checks. The Build workflow does the same when run by hand, and then tries the APK on an emulator.

To release, change `versionCode` and `versionName` in `app/build.gradle.kts`, add the notes as `docs/releases/v<versionName>.md`, add the version to the history in `readme.html`, and explain it in simple words in `docs/wiki/Updates.md` (make it the latest version there and in `docs/wiki/Home.md`). Once that is on `main`, the Release workflow tags it, and the tag's build tries the signed APK on an emulator and publishes it as a GitHub release. The [wiki](https://github.com/arv-qa/LirivonReader/wiki/Building-and-Releasing#signing) says how releases are signed and how to check an APK.

The wiki's pages are in `docs/wiki`. Change them there: once that is on `main`, the Wiki workflow publishes them, over any edit made on the wiki itself.

## Design

The wiki explains the [architecture](https://github.com/arv-qa/LirivonReader/wiki/Architecture): the packages, and how filtering, Reader Mode, downloads, book conversion and the database work.

## Contributing

Read [CLAUDE.md](CLAUDE.md) before writing code. It holds the coding guidelines for people and AI assistants alike.

## Licence

[Apache 2.0](LICENSE)
