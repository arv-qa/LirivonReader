package com.arvqa.novelreader.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings.Secure
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arvqa.novelreader.MainActivity
import com.arvqa.novelreader.NovelReaderApp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.feedback.SessionLog
import com.arvqa.novelreader.stats.ReadItem
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * A title for read aloud: [item] names it for the reading stats. [next] gives the chapter after one, or
 * null at the end, and throws with the reason when there is one that can't be read. [heard] keeps a
 * paragraph as the reader's place, and [ended] is told of each chapter read to its end. All outlive the
 * screen they come from. A PDF has pages and no [chapters].
 */
class AloudTitle(
    val item: ReadItem?,
    val chapters: Boolean = true,
    val next: suspend (Chapter) -> Chapter?,
    val heard: (Chapter, paragraph: Int) -> Unit,
    val ended: (Chapter) -> Unit = {},
)

/** What read aloud is reading, for the screens to show. Written on the main thread. */
object ReadAloud {
    var chapter by mutableStateOf<Chapter?>(null)
        private set

    /** The chapter read last, which stays after reading stops, so a screen that was off can catch up. */
    var last by mutableStateOf<Chapter?>(null)
        private set

    /** The index in [Chapter.blocks] of the paragraph being read, or read last. */
    var paragraph by mutableIntStateOf(0)
        internal set

    var playing by mutableStateOf(false)
        internal set

    var title: AloudTitle? = null
        private set

    /** When the sleep timer stops the reading, by the phone's clock since it started, or null. */
    var sleepAt by mutableStateOf<Long?>(null)
        private set

    /** The minutes [sleepAt] was set with. */
    var sleepMinutes by mutableStateOf<Int?>(null)
        private set

    /** The sleep timer stops the reading at the end of the chapter. */
    var sleepAtEnd by mutableStateOf(false)
        private set

    /** Reads [chapter] of [title] aloud from block [from], with the screen on or off. */
    fun play(context: Context, chapter: Chapter, from: Int, title: AloudTitle) {
        this.title = title
        show(chapter, from.coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0)))
        resume(context)
    }

    /** Goes on after [pause], or reads the paragraph again with a new speed or voice. */
    fun resume(context: Context) {
        if (isTimeToSleep()) sleep()
        playing = true
        context.startForegroundService(Intent(context, serviceIn(context)))
    }

    fun pause(context: Context) {
        context.startService(Intent(context, serviceIn(context)).setAction(ACTION_PAUSE))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, serviceIn(context)).setAction(ACTION_STOP))
    }

    /** Stops after [minutes], at the end of the paragraph, or [atEnd] of the chapter, or not at all. */
    fun sleep(minutes: Int? = null, atEnd: Boolean = false) {
        sleepAt = minutes?.let { SystemClock.elapsedRealtime() + it * 60_000L }
        sleepMinutes = minutes
        sleepAtEnd = atEnd
    }

    internal fun isTimeToSleep() = sleepAt?.let { SystemClock.elapsedRealtime() >= it } == true

    private fun serviceIn(context: Context) =
        if ((context.applicationContext as NovelReaderApp).incognito) IncognitoReadAloudService::class.java else ReadAloudService::class.java

    internal fun show(chapter: Chapter, from: Int) {
        // The paragraph first, as the screens follow the two together.
        paragraph = from
        this.chapter = chapter
        last = chapter
    }

    internal fun stopped() {
        playing = false
        chapter = null
        title = null
        sleep()
    }
}

private const val ACTION_PLAY = "play"
private const val ACTION_PAUSE = "pause"
private const val ACTION_STOP = "stop"
private const val CHANNEL = "read_aloud"
private const val NOTIFICATION_ID = 2

/** Both modes can read aloud, or pause, at once. */
private const val INCOGNITO_NOTIFICATION_ID = 12

/** The next chapter is fetched this many paragraphs before the end, so there is no wait for it. */
private const val FETCH_AHEAD = 5

/** The longest that fetching a chapter keeps the phone awake. */
private const val FETCH_MS = 5 * 60_000L

/**
 * Speaks [ReadAloud.chapter] paragraph by paragraph with Android's text-to-speech, as a
 * foreground service with a notification, so reading goes on with the screen off. Each
 * paragraph it starts is kept as the reader's place, and after a chapter comes the next one.
 */
open class ReadAloudService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private lateinit var tts: TextToSpeech
    private var ready = false
    private val stats get() = (application as NovelReaderApp).stats
    private val settings get() = (application as NovelReaderApp).settings

    /** Whether any of the chapter could be spoken. */
    private var spoke = false

    /** The chapter after the one with this address, on its way. */
    private var upcoming: Pair<String, Deferred<Result<Chapter?>>>? = null

    /** Waiting for [upcoming], with nothing left to say. */
    private var goingOn: Job? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                if (ReadAloud.playing) speakFrom(ReadAloud.paragraph)
            } else {
                stopBecause("Text-to-speech isn't available on this phone")
            }
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                main.post { if (isCurrent(utteranceId)) started(paragraphOf(utteranceId)) }
            }

            override fun onDone(utteranceId: String) {
                main.post { if (isCurrent(utteranceId)) done(paragraphOf(utteranceId), spoken = true) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                main.post { if (isCurrent(utteranceId)) done(paragraphOf(utteranceId), spoken = false) }
            }
        })
    }

    // Speech goes by the round it was asked for in, as news of the paragraph cut off can come after a new start.
    private var round = 0

    private fun isCurrent(utterance: String) = ReadAloud.playing && utterance.substringBefore(':') == "$round"

    private fun paragraphOf(utterance: String) = utterance.substringAfter(':').toInt()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                hush()
                ReadAloud.playing = false
                stats.hear(null)
                showNotification()
            }
            ACTION_STOP -> finish()
            else -> {
                if (ReadAloud.chapter == null) {
                    finish()
                } else {
                    ReadAloud.playing = true
                    stats.hear(ReadAloud.title?.item)
                    showNotification()
                    if (ready) speakFrom(ReadAloud.paragraph)
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Stops speaking, and waiting for the next chapter. */
    private fun hush() {
        round++
        goingOn?.cancel()
        goingOn = null
        tts.stop()
    }

    private fun speakFrom(index: Int) {
        val blocks = ReadAloud.chapter?.blocks ?: return
        hush()
        spoke = false
        // The rate set in the phone's own settings stops counting once an app sets one.
        val usual = Secure.getInt(contentResolver, "tts_default_rate", 100) / 100f
        tts.setSpeechRate(usual * settings.aloudSpeed)
        // A voice taken off the phone since gives way to the phone's own.
        val voice = settings.aloudVoice?.let { name -> tts.voices.orEmpty().find { it.name == name } } ?: tts.defaultVoice
        if (voice != null && voice != tts.voice) tts.voice = voice
        for (i in index until blocks.size) tts.speak(blocks[i].text, TextToSpeech.QUEUE_ADD, null, "$round:$i")
    }

    private fun lastBlock() = (ReadAloud.chapter?.blocks?.size ?: 0) - 1

    private fun started(index: Int) {
        val chapter = ReadAloud.chapter ?: return
        ReadAloud.paragraph = index
        ReadAloud.title?.heard?.invoke(chapter, index)
        if (index > lastBlock() - FETCH_AHEAD && goesOn()) fetchAfter(chapter)
    }

    private fun done(index: Int, spoken: Boolean) {
        spoke = spoke || spoken
        if (index != lastBlock()) {
            if (ReadAloud.isTimeToSleep()) finish()
            return
        }
        // A voice that can't speak would otherwise race through the whole novel.
        if (!spoke) return stopBecause("This voice can't read the text aloud")
        val chapter = ReadAloud.chapter ?: return
        ReadAloud.title?.ended?.invoke(chapter)
        if (!goesOn() || ReadAloud.sleepAtEnd || ReadAloud.isTimeToSleep()) return finish()
        val fetched = fetchAfter(chapter)
        goingOn = scope.launch {
            fetched.await().fold(
                onSuccess = { next ->
                    if (next == null) return@launch finish()
                    ReadAloud.show(next, 0)
                    showNotification()
                    speakFrom(0)
                },
                onFailure = {
                    SessionLog.log("Read aloud: no next chapter, ${it.javaClass.simpleName}", it)
                    stopBecause("The next chapter couldn't be read aloud: ${it.message ?: "something went wrong"}")
                },
            )
        }
    }

    /** Whether reading goes on after this chapter. The pages of a PDF always follow each other. */
    private fun goesOn() = ReadAloud.title?.let { settings.aloudContinue || !it.chapters } == true

    /** Fetches the chapter after [chapter], once if that works. */
    private fun fetchAfter(chapter: Chapter): Deferred<Result<Chapter?>> {
        upcoming?.let { (after, fetched) -> if (after == chapter.url) return fetched }
        upcoming?.second?.cancel()
        val title = ReadAloud.title
        // The screen may be off, and nothing is heard once the chapter has ended.
        val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lirivon:next-chapter")
        awake.acquire(FETCH_MS)
        val fetched = scope.async {
            // After a failure the next paragraph tries again.
            runCatching { title?.next?.invoke(chapter) }.onFailure { if (upcoming?.first == chapter.url) upcoming = null }
        }
        fetched.invokeOnCompletion { if (awake.isHeld) awake.release() }
        upcoming = chapter.url to fetched
        return fetched
    }

    private fun stopBecause(reason: String) {
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun showNotification() {
        val incognito = (application as NovelReaderApp).incognito
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Read aloud", NotificationManager.IMPORTANCE_LOW))
        // The launcher's intent brings the app back as it was, rather than opening a second copy.
        val home = Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val open = PendingIntent.getActivity(this, 0, home, PendingIntent.FLAG_IMMUTABLE)
        val toggle = if (ReadAloud.playing) {
            Notification.Action.Builder(null, "Pause", action(ACTION_PAUSE)).build()
        } else {
            Notification.Action.Builder(null, "Play", action(ACTION_PLAY)).build()
        }
        // Notifications show outside the app, so incognito mode names nothing there.
        val chapter = ReadAloud.chapter.takeUnless { incognito }
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reader_mode)
            .setContentTitle(chapter?.chapterTitle ?: "Reading aloud")
            .setContentText(chapter?.novelTitle)
            .setContentIntent(open.takeUnless { incognito }) // Only the menu opens incognito mode.
            .setOngoing(true)
            .addAction(toggle)
            .addAction(Notification.Action.Builder(null, "Stop", action(ACTION_STOP)).build())
            .build()
        startForeground(if (incognito) INCOGNITO_NOTIFICATION_ID else NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun action(name: String) = PendingIntent.getService(
        this, name.hashCode(), Intent(this, javaClass).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun finish() {
        hush()
        ReadAloud.stopped()
        stats.hear(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tts.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** [ReadAloudService] in the process of incognito mode. */
class IncognitoReadAloudService : ReadAloudService()
