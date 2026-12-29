For anyone who wants to read or change the code. The rules for writing it are in [CLAUDE.md](https://github.com/arv-qa/LirivonReader/blob/main/CLAUDE.md).

## At a glance

| | |
| --- | --- |
| Language and UI | Kotlin, Jetpack Compose (Material 3) |
| Android | minSdk 29 (Android 10), targetSdk 36, arm64-v8a only |
| Web pages | Android WebView |
| Ad filtering | Brave's [adblock-rust](https://github.com/brave/adblock-rust), called through JNI, with EasyList and EasyPrivacy |
| Books | [Readium Kotlin toolkit](https://github.com/readium/kotlin-toolkit) for EPUB |
| Kindle and MOBI | Code based on [foliate-js](https://github.com/johnfactotum/foliate-js) and [ebook-rs](https://github.com/SV-stark/ebook-rs), rewritten in Kotlin |
| PDF | Android's own PDF renderer |
| Data | Room and SharedPreferences |
| Package name | `com.arvqa.novelreader`, kept from the app's first name so that updates install over it |

## Modules

- **`:app`** is the application, organised by package.
- **`:adblock`** is the native filter library: a Rust crate, its JNI bridge and the `FilterEngine` interface. See its [README](https://github.com/arv-qa/LirivonReader/blob/main/adblock/README.md).

## Packages in `:app`

| Package | What it holds |
| --- | --- |
| `about` | The About screen and the shared ⋮ menu |
| `appearance` | The themes, date and time formats, and the Appearance screen |
| `backup` | Backup files, the automatic backups, and the cloud backup file |
| `books` | The library, the book and page readers, comics, search and marks |
| `books.convert` | MOBI, Kindle, KFX and FB2 to EPUB |
| `browser` | The reading view: tabs, Clean Web, find in page and error pages |
| `data` | The Room database and its tables |
| `extract` | Finding the chapter text in a page |
| `feedback` | The feedback form and the scrubbed log |
| `home` | The welcome screen, with what to go on reading, and the banners |
| `incognito` | The second process, its storage and the lock |
| `library` | Selecting, statuses and search shared by the lists |
| `novels` | The Web Novels shelf, a novel's page and its chapter list |
| `offline` | Downloads, saved chapters and the check before a download |
| `reader` | Reader Mode, highlights and read aloud |
| `settings` | Settings, the mode of each site, and the Settings screen |
| `stats` | The clock that counts reading, the estimates of time left, and the Reading stats screen |
| `storage` | The Lirivon folder, and the Storage and backups screen |
| `update` | The update check and the release notes |

There are no ViewModels. State lives in the screens and in the classes that `NovelReaderApp` holds.

## How the main parts work

```mermaid
flowchart LR
    Site[Website] --> WebView
    Filters[EasyList and EasyPrivacy] --> Engine[adblock-rust]
    Engine -->|blocks and hides ads| WebView
    WebView --> Clean[Clean Web]
    WebView --> Normal[Normal Web]
    WebView -->|rendered page| Extract[ChapterExtractor]
    Extract --> Reader[Reader Mode]
    Extract --> Files[Saved chapters]
    Files --> Reader
```

- **Clean Web** checks each request a page makes against the filter lists before it goes out, and adds CSS that hides leftover ad boxes. The lists are compiled once after an install or update, and the engine loads when the first page opens.
- **Reader Mode** takes the chapter from the page as the WebView rendered it. It never fetches the page a second time.
- **Downloads** render each chapter in a WebView that is never shown, one at a time with at least two seconds between them. A chapter counts as saved only when its file matches its checksum, so stopping the app at any point loses nothing.
- **Covers, status and descriptions:** a chapter's page links to the novel's own page (`novelLink`). `Shelf.fetchDetails` renders that page out of sight, `novelPage` reads the status, the description and the addresses of possible covers from it, and `NovelCovers` keeps the first picture that is higher than wide in the app's private files. `Shelf.refreshAll` does this for every novel, one at a time, and looks for a next chapter. A chapter counts as new only when an earlier check found none after the same last chapter.
- **Themes:** each `ColorTheme` is a Material 3 colour scheme, and `ColorThemeTest` checks that its text has a contrast of at least 4.5 to 1. The app's theme in the resources keeps a light parent and `forceDarkAllowed` off. With a dark parent, WebView asks websites for their dark style, which made pages unreadable in 1.0.1.
- **Books** are opened by what the file holds, whatever its name. MOBI, Kindle and FB2 files become an EPUB in the cache. Scripts are removed from book pages, and books can't load anything from the internet.
- **Converting a book:** `BookOpener` looks at the first bytes of the file and picks the reader in `books.convert`. That reader takes the book apart (text, pictures, contents, title), and `writeEpub` writes them as an EPUB in the cache, named by the file's fingerprint, which Readium then opens. A converted book is made again when the cache was cleared. `ConvertTest` and `KfxTest` build small books of each kind and convert them.
- **The database** (`AppDatabase`) has the reader's places, novels, chapters, books, marks and history. A chapter's text and a book's file are not in it, only where they are. It moves up from every version with an exported schema in `app/schemas`, and `UpgradeTest` takes a database through those steps.
- **Reading stats:** the screens tell `ReadingStats` what they show and how far the reader got, and `ReadingClock` turns that into sessions, saved every minute. Two tables hold them, `reading_session` and `finished`, without links to the library, so removing a title keeps its stats. `ReadingClockTest`, `PaceTest` and `SummaryTest` cover the counting.
- **Incognito mode** is the same app in a second process, with its own database, settings, files and WebView data, so neither mode can reach the other's library.
