package com.arvqa.novelreader.reader

import android.content.Intent
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import com.arvqa.novelreader.offline.Page
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech

/** Reads chapters aloud with a phone that only pretends to speak. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NovelReaderApp::class)
class ReadAloudTest {
    private val app = RuntimeEnvironment.getApplication() as NovelReaderApp
    private val chapters = listOf("One" to 2, "Two" to 2, "Three" to 1).mapIndexed { i, (title, size) ->
        Chapter("https://a.example/$i", "Novel", title, List(size) { ReaderBlock.Paragraph("$title.$it") }, prevUrl = null, nextUrl = null)
    }
    private val heard = mutableListOf<String>()
    private val ended = mutableListOf<String?>()
    private lateinit var service: ReadAloudService

    private fun title(next: suspend (Chapter) -> Chapter? = { chapters.getOrNull(chapters.indexOf(it) + 1) }) = AloudTitle(
        item = null,
        next = next,
        heard = { chapter, paragraph -> heard += (chapter.blocks[paragraph] as ReaderBlock.Paragraph).text },
        ended = { ended += it.chapterTitle },
    )

    /** Starts reading the first chapter, and has the phone speak until it has no more to say. */
    private fun read(title: AloudTitle = title()) {
        ReadAloud.play(app, chapters[0], 0, title)
        service = Robolectric.buildService(ReadAloudService::class.java).create().get()
        obey()
        speak()
    }

    /** The phone's voice is ready, and speaks what it is given. */
    private fun speak() {
        shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance()).onInitListener.onInit(TextToSpeech.SUCCESS)
        ShadowLooper.idleMainLooper()
    }

    /** Gives the service what was asked of it. */
    private fun obey() = service.onStartCommand(shadowOf(app).nextStartedService, 0, 1)

    @After
    fun stop() = ReadAloud.stopped()

    @Test
    fun itGoesOnThroughTheChaptersAndStopsAfterTheLast() {
        read()
        assertEquals(listOf("One.0", "One.1", "Two.0", "Two.1", "Three.0"), heard)
        assertEquals(listOf("One", "Two", "Three"), ended)
        assertNull(ReadAloud.chapter)
        // A screen that was off can still go to where it stopped.
        assertEquals("Three", ReadAloud.last?.chapterTitle)
    }

    @Test
    fun itStopsAfterTheChapterWhenAskedTo() {
        app.settings.aloudContinue = false
        read()
        assertEquals(listOf("One.0", "One.1"), heard)

        app.settings.aloudContinue = true
        heard.clear()
        ReadAloud.sleep(atEnd = true)
        read()
        assertEquals(listOf("One.0", "One.1"), heard)
        // The timer is for one time only.
        assertEquals(false, ReadAloud.sleepAtEnd)
    }

    @Test
    fun theSleepTimerStopsAtTheEndOfAParagraph() {
        val title = title()
        // It runs out during the first paragraph.
        read(AloudTitle(null, next = title.next, heard = { chapter, paragraph ->
            title.heard(chapter, paragraph)
            ReadAloud.sleep(minutes = 0)
        }))
        assertEquals("One.0", heard.first())
        assertTrue("$heard", heard.size <= 2)
        assertNull(ReadAloud.chapter)
    }

    @Test
    fun aChapterThatCannotBeFetchedEndsTheReading() {
        read(title(next = { error("no connection") }))
        assertEquals(listOf("One.0", "One.1"), heard)
        assertNull(ReadAloud.chapter)
    }

    @Test
    fun aFailureBeforeTheEndIsTriedAgain() {
        var tries = 0
        read(title(next = { if (it == chapters[0] && tries++ == 0) error("no connection") else chapters.getOrNull(chapters.indexOf(it) + 1) }))
        assertEquals("Three.0", heard.last())
    }

    @Test
    fun pausingWhileTheNextChapterIsFetchedKeepsItQuiet() {
        val next = CompletableDeferred<Chapter?>()
        read(title(next = { if (it == chapters[0]) next.await() else null }))
        assertEquals("One", ReadAloud.chapter?.chapterTitle)
        ReadAloud.pause(app)
        obey()
        next.complete(chapters[1])
        ShadowLooper.idleMainLooper()
        assertEquals("One", ReadAloud.chapter?.chapterTitle)

        // Going on says the last paragraph again and then the chapter that has come.
        ReadAloud.resume(app)
        obey()
        ShadowLooper.idleMainLooper()
        assertEquals(listOf("One.0", "One.1", "One.1", "Two.0", "Two.1"), heard)
    }

    /** Starts reading a chapter of [blocks], with nothing spoken yet. */
    private fun begin(vararg blocks: ReaderBlock) {
        ReadAloud.play(app, chapters[2].copy(blocks = blocks.toList()), 0, title())
        service = Robolectric.buildService(ReadAloudService::class.java).create().get()
        obey()
    }

    /** Another app takes or gives back the sound. */
    private fun sound(change: Int) {
        shadowOf(app.getSystemService(AudioManager::class.java)).lastAudioFocusRequest.listener.onAudioFocusChange(change)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun aCallPausesTheReadingUntilItEnds() {
        begin(ReaderBlock.Paragraph("Hello"))
        sound(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(false, ReadAloud.playing)
        sound(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(ReadAloud.playing)

        // Music that another app starts is there to stay, and so is a pause by the reader.
        sound(AudioManager.AUDIOFOCUS_LOSS)
        sound(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(false, ReadAloud.playing)
        ReadAloud.resume(app)
        obey()
        sound(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        ReadAloud.pause(app)
        obey()
        sound(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(false, ReadAloud.playing)
    }

    @Test
    fun itStaysPausedWhileACallHasTheSound() {
        shadowOf(app.getSystemService(AudioManager::class.java)).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        begin(ReaderBlock.Paragraph("Hello"))
        assertEquals(false, ReadAloud.playing)
        assertEquals("Three", ReadAloud.chapter?.chapterTitle)
    }

    @Test
    fun unpluggingHeadphonesPausesTheReading() {
        begin(ReaderBlock.Paragraph("Hello"))
        app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        ShadowLooper.idleMainLooper()
        assertEquals(false, ReadAloud.playing)
    }

    @Test
    fun picturesAndBreaksArePassedOver() {
        app.settings.aloudContinue = false
        begin(ReaderBlock.Picture("https://a.example/map.jpg", ""), ReaderBlock.Paragraph("One"), ReaderBlock.Break, ReaderBlock.Paragraph("Two"), ReaderBlock.Break)
        speak()
        assertEquals(listOf("One", "Two"), heard)
        assertEquals(listOf("Three"), ended)

        begin(ReaderBlock.Picture("https://a.example/map.jpg", ""))
        speak()
        assertNull(ReadAloud.chapter)
    }

    @Test
    fun aLongParagraphIsSpokenInPieces() {
        app.settings.aloudContinue = false
        val long = "word ".repeat(1000).trim()
        begin(ReaderBlock.Paragraph(long), ReaderBlock.Paragraph("The end"))
        speak()
        val voice = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        assertEquals(long, voice.spokenTextList.dropLast(1).joinToString(" "))
        assertTrue(voice.spokenTextList.all { it.length <= TextToSpeech.getMaxSpeechInputLength() })
        assertEquals(listOf("Three"), ended)
    }

    @Test
    fun voicesAreNamedByLanguageWithThePhonesFirst() {
        fun voice(name: String, locale: Locale, online: Boolean = false, features: Set<String> = emptySet()) =
            Voice(name, locale, Voice.QUALITY_NORMAL, Voice.LATENCY_NORMAL, online, features)
        val voices = voicesOf(
            listOf(
                voice("fr-a", Locale.FRANCE),
                voice("us-b", Locale.US), voice("us-a", Locale.US), voice("us-online", Locale.US, online = true),
                voice("us-missing", Locale.US, features = setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)),
                voice("uk-a", Locale.UK),
            ),
            Locale.UK,
        )
        assertEquals(listOf("uk-a", "us-a", "us-b", "fr-a"), voices.map { it.second.name })
        assertEquals("English (United States) 2", voices[2].first)
        assertEquals("English (United Kingdom)", voices[0].first)
    }

    @Test
    fun speedsAreWrittenShort() = assertEquals(listOf("1×", "1.5×", "0.7×"), listOf(1f, 1.5f, 0.7f).map(::speedText))

    @Test
    fun aNovelsOwnPageIsNotReadAsAChapter() {
        val paragraph = "The rain fell on the old temple while the disciples waited for their master to speak again. "
        val chapter = "<html><head><title>Moon Sect - Chapter 12</title></head><body><h1>Chapter 12</h1><div>" +
            (1..12).joinToString("") { "<p>${paragraph.repeat(3)}$it</p>" } + "</div><a href='/moon/13'>Next chapter</a></body></html>"
        assertEquals(12, chapterOn(Page("https://a.example/moon/12", chapter), null)?.blocks?.count { it is ReaderBlock.Paragraph })
        val novel = "<html><head><title>Moon Sect</title></head><body><h1>Moon Sect</h1><p>$paragraph</p><ul>" +
            (1..12).joinToString("") { "<li><a href='/moon/$it'>Chapter $it</a></li>" } + "</ul></body></html>"
        assertNull(chapterOn(Page("https://a.example/moon", novel), null))
    }
}
