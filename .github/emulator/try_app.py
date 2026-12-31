"""Tries the app on a running emulator the way a reader would, by what is on the screen.

Usage: try_app.py <apk>. It fails at the first thing that isn't there, or when the app
crashed, and leaves a picture of the screen and the log in ./screens.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

APP = "com.arvqa.novelreader"
SCREENS = Path("screens")


def adb(*args, check=True):
    done = subprocess.run(["adb", *args], capture_output=True, timeout=120)
    if check and done.returncode:
        raise SystemExit(f"adb {' '.join(args)} failed: {done.stdout.decode()} {done.stderr.decode()}")
    return done.stdout.decode(errors="replace")


def nodes():
    """The texts and descriptions on the screen, with the middle of each."""
    # In all windows, as the menu over selected text is one of its own. It fails while something moves on the screen.
    dump = adb("exec-out", "uiautomator dump --windows /dev/tty", check=False)
    end = dump.find("</displays>")
    if end < 0:
        return []
    found = []
    for node in ET.fromstring(dump[dump.find("<displays"):end + len("</displays>")]).iter("node"):
        left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
        for words in (node.get("text"), node.get("content-desc")):
            if words:
                found.append((words, (left + right) // 2, (top + bottom) // 2))
    return found


def picture(name):
    SCREENS.mkdir(exist_ok=True)
    (SCREENS / f"{name}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def crashes():
    return [line for line in adb("logcat", "-b", "crash", "-d").splitlines() if "Process: " + APP in line or ">>> " + APP in line]


def see(words, wait=30, whole=False, last=False):
    """Waits until [words] are on the screen, as the [whole] of a text or a part, and says where: the first of them, or the [last]."""
    end = time.time() + wait
    while True:
        on_screen = nodes()
        for text, x, y in reversed(on_screen) if last else on_screen:
            if words == text or not whole and words in text:
                print("saw", words, flush=True)
                return x, y
        # The emulator's own apps may stop answering while it is slow.
        for text, x, y in on_screen:
            if text == "Wait":
                adb("shell", "input", "tap", str(x), str(y))
        if crashes():
            raise SystemExit("The app crashed while waiting for: " + words)
        if time.time() > end:
            raise SystemExit(f"Not on the screen: {words}. There is: {[text for text, _, _ in on_screen]}")


def tap(words, wait=30, last=False):
    x, y = see(words, wait, whole=True, last=last)
    adb("shell", "input", "tap", str(x), str(y))


def back():
    adb("shell", "input", "keyevent", "BACK")
    # What it closes still takes the next tap or Back until it is gone, which is slow on an emulator.
    time.sleep(3)


def on_screen(words, wait):
    end = time.time() + wait
    while time.time() < end:
        if any(words in text for text, _, _ in nodes()):
            return True
    return False


def bar_goes(words):
    """Scrolls down the page and back up a little: the bar at the top, which has [words], is gone in between."""
    see(words)
    width, height = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    adb("shell", "input", "swipe", str(width // 2), str(height * 6 // 10), str(width // 2), str(height * 3 // 10), "800")
    end = time.time() + 30
    # An empty list says that the screen couldn't be read.
    while not (texts := [text for text, _, _ in nodes()]) or any(words in text for text in texts):
        if time.time() > end:
            raise SystemExit(f"Still on the screen after scrolling down: {words}")
    print("gone", words, flush=True)
    adb("shell", "input", "swipe", str(width // 2), str(height * 4 // 10), str(width // 2), str(height * 5 // 10), "800")
    see(words)


def settings_and_back(words):
    """Opens Settings from the menu of a chapter, and goes back to the chapter, whose bar at the top has [words]."""
    tap("More options")
    tap("Settings")
    see("About and updates")
    back()
    see(words)


def open_book(how):
    """Opens the book with [how], from the Books library. The phone sometimes doesn't tell what a page says until it is opened again."""
    for _ in range(5):
        how()
        if on_screen("The lake was still.", wait=25):
            return
        # The first may only hide the controls.
        for _ in range(3):
            if not on_screen("Menu", wait=5):
                back()
    see("The lake was still.")


def stop_pages():
    """Stops the process that draws web pages and books, as Android does when memory is short. The app must stay open."""
    # The brackets keep the pattern from matching its own command. pkill and pgrep say nothing useful by their exit codes.
    drawing = "'[w]ebview:sandboxed_process'"
    app = adb("shell", "pidof", APP)
    before = set(adb("shell", "su", "0", "pgrep", "-f", drawing, check=False).split())
    adb("shell", "su", "0", "pkill", "-9", "-f", drawing, check=False)
    time.sleep(10)
    after = set(adb("shell", "su", "0", "pgrep", "-f", drawing, check=False).split())
    print("page processes before and after stopping them:", before, after, flush=True)
    if not before or before & after:
        raise SystemExit("The process that draws the pages wasn't there to stop, or didn't stop")
    if adb("shell", "pidof", APP, check=False) != app:
        raise SystemExit("The app closed with the process that draws its pages")


def send(*extras):
    adb("shell", "am", "start", "-n", f"{APP}/.MainActivity", *extras)


def make_book(path):
    chapter = '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>{0}</title></head><body><h1>{0}</h1><p>{1}</p></body></html>'
    with zipfile.ZipFile(path, "w") as book:
        book.writestr("mimetype", "application/epub+zip")
        book.writestr("META-INF/container.xml", '<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
        book.writestr("book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">try</dc:identifier><dc:title>The Lyre</dc:title><dc:language>en</dc:language><meta name="calibre:series" content="Lakes"/><meta name="calibre:series_index" content="1"/></metadata>
<manifest><item id="a" href="a.xhtml" media-type="application/xhtml+xml"/><item id="b" href="b.xhtml" media-type="application/xhtml+xml"/><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/></manifest>
<spine><itemref idref="a"/><itemref idref="b"/></spine></package>""")
        book.writestr("nav.xhtml", '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol><li><a href="a.xhtml">Morning</a></li><li><a href="b.xhtml">Evening</a></li></ol></nav></body></html>')
        book.writestr("a.xhtml", chapter.format("Morning", "The lake was still.</p><p>A heron stood where the reeds end, and the first light lay on the water like a sheet of paper nobody had written on yet.</p><p>Mira put down the oars and listened.</p><p><a epub:type='noteref' href='#note'>See note</a></p><aside epub:type='footnote' id='note'><p>A grey one.</p></aside><p>Nothing moved."))
        book.writestr("b.xhtml", chapter.format("Evening", "The wind had come."))


def try_app(apk):
    abis = adb("shell", "getprop", "ro.product.cpu.abilist").strip()
    print("The phone runs", abis, flush=True)
    # A library in the APK also has x86_64 code, which the emulator would pick by itself, but the app's own hasn't.
    adb("install", "-r", "--abi", "arm64-v8a", apk)
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    adb("logcat", "-b", "crash", "-c")

    adb("shell", "am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", f"{APP}/.MainActivity")
    # The first start is slow on an emulator.
    tap("Not now", wait=120)
    see("What would you like to open?")
    picture("1-welcome")
    tap("Web Novels")

    # A page that isn't a chapter opens in the browser, which starts the filters and the web view.
    send("-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", "https://example.com/")
    see("Add a novel")
    tap("Add", wait=5)
    see("Example Domain", wait=90)
    picture("2-page")
    tap("Clean")
    see("Example Domain", wait=60)
    # A word of the page, looked up.
    x, y = see("This domain is for use")
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
    see("Define", whole=True)
    picture("2-page-selected")
    tap("Define")
    see("Define with Google")
    back()
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
    see("Define", whole=True)
    # The menu over the text has no room for Translate. Its own button comes before the page's.
    tap("More options")
    tap("Translate")
    see("Translate with Google")
    back()
    stop_pages()
    see("Example Domain", wait=60)
    back()

    # Reader Mode, on a page with pictures and a table.
    send("-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", "https://github.com/arv-qa/LirivonReader/wiki/Reader-Mode")
    see("Add a novel")
    tap("Add", wait=5)
    for _ in range(5):
        # The page has the word too, and comes before the bar with the buttons.
        tap("Reader", wait=90, last=True)
        if on_screen("Find in chapter", wait=20):
            break
    picture("2-reader")
    bar_goes("Find in chapter")
    tap("Aa")
    see("Justify the text")
    picture("2-reader-text")
    back()
    settings_and_back("Find in chapter")
    tap("Back to the web page")
    bar_goes("Back to your novels")
    # The buttons in the page's menu. The tab had the first page before this one.
    tap("More options")
    see("Forward", whole=True)
    picture("2-menu")
    tap("Refresh")
    see("LirivonReader", wait=60)
    tap("More options")
    tap("Back")
    see("Example Domain", wait=60)
    tap("More options")
    tap("Forward")
    see("LirivonReader", wait=60)
    settings_and_back("Back to your novels")
    tap("Back to your novels")

    # Every screen that opens from Settings.
    tap("More options")
    tap("Settings")
    for screen, words in SETTINGS.items():
        tap(screen)
        see(words)
        picture(f"3-{screen}")
        back()
    see("Settings")
    back()

    # A book, from another app.
    make_book("try.epub")
    adb("push", "try.epub", "/sdcard/Download/try.epub")
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_file", "--arg", "/storage/emulated/0/Download/try.epub")
    row = re.search(r"_id=(\d+)", adb("shell", "content query --uri content://media/external/file --projection _id --where \"_display_name='try.epub'\""))
    if not row:
        raise SystemExit("Android's media list doesn't have the book")
    open_book(lambda: send("-a", "android.intent.action.VIEW", "-t", "application/epub+zip", "-d", f"content://media/external/file/{row[1]}", "--grant-read-uri-permission"))
    picture("4-book")
    stop_pages()
    picture("4-book-again")
    back()
    tap("Menu")
    tap("Go to incognito mode")
    # It unlocks by itself on a phone without a screen lock.
    tap("Menu", wait=90)
    tap("Leave incognito mode")
    # The menu is still open there.
    see("Go to incognito mode")
    back()

    # The library by series, as the book names its own.
    tap("View and filters")
    tap("Series")
    back()
    see("Lakes · 1")
    picture("5-series")

    # What can be done with a book's text.
    open_book(lambda: tap("The Lyre"))
    see("0%", whole=True)
    tap("See note")
    see("A grey one.")
    picture("5-note")
    tap("Go to the note")
    tap("Back to 1")
    width, height = map(int, re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size")).groups())
    _, y = see("The lake was still.")
    # Its second word, as the paragraph is as wide as the page.
    x = width // 5
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
    tap("Yellow")
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")
    picture("5-selected")
    tap("Define")
    see("Define with Google")
    time.sleep(10)
    picture("6-look-up")
    back()
    adb("shell", "input", "tap", str(width // 2), str(height // 2))
    tap("Read aloud")
    see("Read aloud · ")
    # As a headset's button does.
    adb("shell", "cmd", "media_session", "dispatch", "pause")
    see("Read aloud", whole=True)
    picture("7-aloud")
    adb("shell", "cmd", "media_session", "dispatch", "play")
    see("Pause reading aloud")
    tap("Speed, voice and sleep timer")
    see("Sleep timer")
    picture("7-aloud-options")
    back()
    # The next chapter, as the controls count them.
    see("2 of 2", wait=60)
    back()
    back()

    def open_highlight():
        tap("Menu")
        see("Highlights")
        picture("8-menu")
        tap("Highlights")
        see("The Lyre")
        picture("8-highlights")
        tap("Morning")

    open_book(open_highlight)
    print("Everything opened")


SETTINGS = {
    "Appearance": "Dark theme",
    "Reading stats": "In the last 7 days",
    "Storage and backups": "Where your files are",
    "About and updates": "Source code on GitHub",
}

if __name__ == "__main__":
    try:
        for left in (2, 1, 0):
            try:
                try_app(sys.argv[1])
                break
            except SystemExit as e:
                # A new phone restarts Google Play services after updating it, and Android then closes the
                # apps that are taking a font from it at that moment. That says nothing about the app.
                if not left or "DEPENDENCY DIED" not in adb("shell", "dumpsys", "activity", "exit-info", APP, check=False):
                    raise
                print(e, "\nGoogle Play services restarted and took the app with it, so it is tried again", flush=True)
                adb("uninstall", APP)
        if crashes():
            raise SystemExit("The app crashed")
    finally:
        picture("last")
        (SCREENS / "log.txt").write_text(adb("logcat", "-d", "-t", "3000", check=False))
        # Why Android closed the app, if it did, and what crashed.
        print(adb("shell", "dumpsys", "activity", "exit-info", APP, check=False)[-6000:])
        print(adb("logcat", "-b", "crash", "-d", check=False)[-8000:])
