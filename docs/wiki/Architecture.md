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

## The whole app

The names in brackets are the packages in the table below.

```mermaid
flowchart TD
    Welcome["Welcome screen<br>(home)"] --> Shelf
    Welcome --> Library
    subgraph WN["Web Novels"]
        Shelf["Shelf, a novel's page, its chapters<br>(novels)"]
        Shelf --> Reading["Clean Web, Normal Web, tabs<br>(browser, :adblock)"]
        Shelf --> Down["Downloads, saved chapters<br>(offline)"]
        Reading --> Reader["Reader Mode, read aloud, highlights<br>(extract, reader, highlights)"]
        Down --> Reader
    end
    subgraph BK["Books"]
        Library["Library and Comics<br>(books)"]
        Library --> Convert["Kindle, MOBI, FB2 to EPUB<br>(books.convert)"]
        Library --> Pages["PDF and comic pages<br>(books)"]
        Library --> Epub
        Convert --> Epub["EPUB reader<br>(books)"]
    end
    Reader --> Shared
    Epub --> Shared
    Pages --> Shared
    Shared["Shared by both:<br>database (data)<br>settings and themes (settings, appearance)<br>reading stats (stats)<br>Lirivon folder (storage)<br>backups and cloud file (backup)<br>update check (update)<br>feedback (feedback)"]
    Shared ~~~ Private["Incognito mode (incognito):<br>both sections again in a second process,<br>with their own database, settings and files"]
```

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
| `highlights` | The list of all highlights, and saving it as a file |
| `home` | The welcome screen, with what to go on reading, and the banners |
| `incognito` | The second process, its storage and the lock |
| `library` | Selecting, statuses, search, menus and other screen parts shared by the lists and screens |
| `lookup` | Define and Translate, with Google |
| `novels` | The Web Novels shelf, a novel's page and its chapter list |
| `offline` | Downloads, saved chapters and the check before a download |
| `reader` | Reader Mode, highlights and read aloud |
| `settings` | Settings, the mode of each site, and the Settings screen |
| `stats` | The clock that counts reading, the estimates of time left, and the Reading stats screen |
| `storage` | The Lirivon folder, and the Storage and backups screen |
| `update` | The update check and the release notes |

There are no ViewModels. State lives in the screens and in the classes that `NovelReaderApp` holds.

## How the main parts work

### Web pages

```mermaid
flowchart LR
    Site[Website] --> WebView
    Filters[EasyList and EasyPrivacy] --> Engine[adblock-rust]
    Engine -->|blocks and hides ads| WebView
    WebView --> Clean[Clean Web]
    WebView --> Normal[Normal Web]
    WebView -->|rendered page| Extract[ChapterExtractor]
    Extract --> Reader[Reader Mode]
    Extract --> Files[Saved chapters and their pictures]
    Files --> Reader
    Reader --> Aloud[Read aloud]
    Aloud -->|next chapter| Files
    Aloud -->|next chapter| Hidden[A page out of sight]
    Hidden --> Extract
    Reader -->|selected text| Google[Define or Translate with Google]
    Clean -->|selected text| Google
    Normal -->|selected text| Google
```

- **Clean Web** checks each request a page makes against the filter lists before it goes out, and adds CSS that hides leftover ad boxes. The lists are compiled once after an install or update, and the engine loads when the first page opens.
- **Reader Mode** takes the chapter from the page as the WebView rendered it. It never fetches the page a second time. `ChapterExtractor` makes blocks of it: paragraphs with their italics and bold, headings, pictures, tables and scene breaks. Only the pictures are fetched, when they show or the chapter is saved, and not those the filter lists name.
- **WebNovel** has rules of its own, in `data/WebNovel.kt`: its pages have two addresses each, its phone site shows chapters on the novel's own page, below the reviews, and a chapter's page takes in the next ones as the reader scrolls. `WebNovelTest` covers them.
- **Downloads** render each chapter in a WebView that is never shown, one at a time with at least two seconds between them. A chapter counts as saved only when its file matches its checksum, so stopping the app at any point loses nothing. `ChapterPictures` keeps the pictures beside the chapters, in a folder for each.
- **Covers, status and descriptions:** a chapter's page links to the novel's own page (`novelLink`). `Shelf.fetchDetails` renders that page out of sight, `novelPage` reads the status, the description and the addresses of possible covers from it, and `NovelCovers` keeps the first picture that is higher than wide in the app's private files. `Shelf.refreshAll` does this for every novel, one at a time, and looks for a next chapter. A chapter counts as new only when an earlier check found none after the same last chapter.

- **Read aloud:** `ReadAloudService` speaks with Android's text-to-speech, and `ReadAloud` tells the screens what it reads. It gets each next chapter from an `AloudTitle`, which outlives the screen: `webAloud` takes it from the saved chapters or renders its page out of sight as a download does, and `bookAloud` opens the book's file again. The next chapter is fetched five paragraphs before the end. `ReadAloudTest` covers it. It takes the phone's audio focus while it speaks, so that calls and other players pause it, and its `MediaSession` takes the buttons of headphones and the lock screen. Android sends those to the app that last played sound of its own, which speech isn't, so the service also plays half a second of silence.
- **Define and Translate:** `rememberLookUp` shows a Google page in a WebView of its own over the screen. Translate hands the text to the Google Translate app instead when that is installed, but not in incognito mode. On a web page, `PageFrame` holds the WebView and adds the two to the menu that it makes over selected text. `PageLookUpTest` covers it.
- **A page's process that stops:** Android can stop the process that draws web pages, and closes the app unless it handles that. `CleanWebViewClient` does: `BrowserScreen` drops the WebView and loads the page again, once in 20 seconds. `PageLoader` counts the page as not loaded, and `LostPages` does the same for Readium's pages, whose book opens again at its place. `PageGoneTest` covers it.
- **The bar at the top** of a chapter is in a `RetractingBar`, which hides it when a finger scrolls down. It watches the finger and not the page's scrolling, as the page also scrolls by itself when its height changes with the bar.
- **Pausing pages:** `BrowserScreen` pauses the selected tab's WebView a few seconds after something covers it, once its page has loaded and given its chapter, as Reader Mode's Next loads the next page underneath. Only the last three tabs keep a WebView, and when Android asks for memory only the selected one does.

### Books and comics

```mermaid
flowchart LR
    File["File, folder or link"] --> Opener["BookOpener reads the first bytes"]
    Opener -->|EPUB| Readium
    Opener -->|"Kindle, MOBI, KFX, FB2"| Convert["books.convert"]
    Convert --> Cache["EPUB in the cache"]
    Cache --> Readium
    Opener -->|"PDF, CBZ"| Pages["Pictures of pages"]
    Readium --> Screen["Book screen: contents, search, marks, look up, read aloud"]
    Pages --> PageScreen["Page screen: zoom, reading direction, bookmarks"]
```

- **Books** are opened by what the file holds, whatever its name. MOBI, Kindle and FB2 files become an EPUB in the cache. Scripts are removed from book pages, and books can't load anything from the internet.
- **Folders of books:** `BookFolders` remembers the files seen in each folder the reader added. `BookLibrary.findNew` looks through them when Books opens and adds only the others.
- **Fonts and notes:** `BookFonts` copies the reader's fonts into the app's storage, and `FontFiles` serves them to a book's pages as if they were in the book. Readium finds the text of a footnote, and `NoteSheet` shows it.
- **Converting a book:** `BookOpener` looks at the first bytes of the file and picks the reader in `books.convert`. That reader takes the book apart (text, pictures, contents, title), and `writeEpub` writes them as an EPUB in the cache, named by the file's fingerprint, which Readium then opens. A converted book is made again when the cache was cleared. `ConvertTest` and `KfxTest` build small books of each kind and convert them.

### Your data

```mermaid
flowchart LR
    Screens["Web Novels and Books"] --> Room["Room database: novels, books, places, marks, history, stats"]
    Screens --> Prefs["SharedPreferences: settings"]
    Screens --> Folder["Lirivon folder: chapters, linked books"]
    Room --> Auto["Backup when you leave the app"]
    Prefs --> Auto
    Auto --> Three["Lirivon folder: the last three days"]
    Auto -->|every few hours| Cloud["One file in your cloud, if turned on"]
```

- **The database** (`AppDatabase`) has the reader's places, novels, chapters, books, marks and history. A chapter's text and a book's file are not in it, only where they are. It moves up from every version with an exported schema in `app/schemas`, and `UpgradeTest` takes a database through those steps.
- **Backups** are made off the main thread, at most once in 15 minutes. `CloudBackup.saveIfDue` writes the cloud file at most once in four hours, or at the next backup after a failure.
- **Reading stats:** the screens tell `ReadingStats` what they show and how far the reader got, and `ReadingClock` turns that into sessions, saved every minute. Two tables hold them, `reading_session` and `finished`, without links to the library, so removing a title keeps its stats. `ReadingClockTest`, `PaceTest` and `SummaryTest` cover the counting.

### Incognito mode

```mermaid
flowchart LR
    subgraph N["Normal mode: the app's main process"]
        A["Screens"] --> B["Database, settings, website data, Lirivon folder"]
    end
    subgraph I["Incognito mode: the :incognito process"]
        L["Lock"] --> C["The same screens"] --> D["Its own database, settings, website data and private files"]
    end
    A -->|side menu| L
    F["Compiled ad filters"] --> A
    F --> C
```

- **Incognito mode** is the same app in a second process, with its own database, settings, files and WebView data, so neither mode can reach the other's library.

### Themes

- **Themes:** each `ColorTheme` is a Material 3 colour scheme, and `ColorThemeTest` checks that its text has a contrast of at least 4.5 to 1. The app's theme in the resources keeps a light parent and `forceDarkAllowed` off. With a dark parent, WebView asks websites for their dark style, which made pages unreadable in 1.0.1.
