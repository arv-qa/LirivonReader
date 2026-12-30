# CLAUDE.md

Guidance for anyone, human or AI, writing code in this repository.

## Project

Lirivon (called NovelReader before, a name the package and code keep) is an ad-free Android app for reading web novels, books and comics. Its Web Novels section is a shelf of novels, each added from one of its chapters (or its own page on WebNovel) and listing the ones opened or downloaded so far (package `novels`), whose pages show in three modes: Clean Web (filtered), Reader (native extracted chapter, with its pictures, italics, tables and scene breaks) and Normal Web (unfiltered, default). A novel's cover, publishing status and description come from its own page on the site (`NovelPage.kt`). Its Books section reads EPUB files with Readium (package `books`). Folders the reader added are looked through for new books (`BookFolders.kt`), and the reader's own fonts are served to a book's pages (`BookFonts.kt`). MOBI, Kindle and FB2 files are converted to EPUB in the cache (package `books.convert`), and PDF and CBZ files show as pictures of pages (`PagesReaderScreen`). Comics are listed apart from other books, and a folder of CBZ files is one comic (`Comics.kt`). Reading time, finished chapters and books, goals and the time left are counted on the phone (package `stats`). Read aloud (`ReadAloudService`) goes on from chapter to chapter, without the screen it was started from, and gives way to calls as a music player does. When Android stops the process of a web page or a book's page, the page loads again and the app stays open (`onRenderProcessGone`). Selected text is looked up on Google in a panel over the page (package `lookup`), and all highlights are in one list (package `highlights`). Incognito mode is the same app in a second process with its own storage (package `incognito`), so neither mode can reach the other's library.

- Kotlin, Jetpack Compose. There are no ViewModels: state lives in the screens and in the classes that `NovelReaderApp` holds. One `:app` module organized by package, plus one `:adblock` module for the native filter library.
- Only the filter engine sits behind an interface (`FilterEngine`). Don't add others without a reason.
- Extract chapter text from the rendered WebView DOM. Don't re-fetch pages.
- The app's colours are a `ColorTheme` picked in Appearance (package `appearance`), light or dark as the phone is unless the reader picks one. Take them from `MaterialTheme`, and write dates and times with `LocalDateTimeFormats`. Web pages keep their own colours: `Theme.NovelReader` keeps its light parent and `forceDarkAllowed` stays false, or sites become unreadable.
- minSdk 29 (Android 10), targetSdk 36.
- Reference devices: Samsung Galaxy M52 5G and Redmi Note 7 Pro.
- UI reference: [docs/design/mockup.jpg](docs/design/mockup.jpg) shows the three modes and the Browse Mode switcher. Match it for the look of the modes. The mockup's address bar, bottom bar, dropdown and sheet are not in the app, which has a row of three mode buttons. [docs/design/web-novels.png](docs/design/web-novels.png) shows the shelf, a novel's page and the reading view as they are now, [reader-mode.png](docs/design/reader-mode.png) Reader Mode and its text settings, and [welcome.png](docs/design/welcome.png), [books.png](docs/design/books.png), [comics.png](docs/design/comics.png), [reading-stats.png](docs/design/reading-stats.png), [night-mode.png](docs/design/night-mode.png), [appearance.png](docs/design/appearance.png), [incognito.png](docs/design/incognito.png) and [look-up-aloud-highlights.png](docs/design/look-up-aloud-highlights.png) the welcome screen, Books, Comics, reading stats, dark mode, Settings and Appearance, incognito mode, and look up, read aloud and the highlights.

## Releases

Every release updates the documents with it, in the same pull request as the version number, without being asked:

- `docs/releases/v<versionName>.md`: the release notes, which the app shows after an update.
- `.github/emulator/try_app.py`: a step for a new screen or feature. Each build tries the APK with it. A release waits for it. When only the emulator failed, re-run the failed jobs.
- `readme.html`: the version history, and the guide where a feature changed.
- `docs/wiki`: the version in simple words in `Updates.md`, marked as the latest there and in `Home.md`, and every page whose feature changed, `All-Features.md` and the diagrams in `Architecture.md` included. The Wiki workflow publishes the folder once it is on `main`.
- `README.md` and this file, where what they say changed.
- The pictures in `docs/design` and `docs/wiki/images`, where a screen changed.

## Coding guidelines

The guidelines below come from [multica-ai/andrej-karpathy-skills](https://github.com/multica-ai/andrej-karpathy-skills). Follow them for all coding work.

### 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

### 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

### 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

### 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.
