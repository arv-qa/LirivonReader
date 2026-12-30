package com.arvqa.novelreader.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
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
import com.arvqa.novelreader.books.MAX_SPOKEN
import com.arvqa.novelreader.books.pieces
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

/** Ends the name of a piece of a paragraph that isn't its last. */
private const val MORE = ":more"

/** The longest that fetching a chapter keeps the phone awake. */
private const val FETCH_MS = 5 * 60_000L

/**
 * Speaks [ReadAloud.chapter] paragraph by paragraph with Android's text-to-speech, as a
 * foreground service with a notification, so reading goes on with the screen off. Each
 * paragraph it starts is kept as the reader's place, and after a chapter comes the next one.
 *
 * To the phone it is a media player: headset buttons and the lock screen control it through [session],
 * and it is quiet while another app has the sound, such as during a call.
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

    private lateinit var session: MediaSession
    private val audio get() = getSystemService(AudioManager::class.java)
    private val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(speech)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(::focusChanged, main)
        .build()

    /** Paused only until another app's sound ends. */
    private var interrupted = false

    /** Headphones were unplugged or switched off, and the phone would speak out loud. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ReadAloud.playing || interrupted) pause()
        }
    }

    /**
     * Silence. The speech engine is what makes the sound of the words, and Android gives the headset
     * buttons to the app that played something last, so this app plays something too. A phone that can't still reads aloud, without the buttons.
     */
    private val silence by lazy {
        val rate = 8000
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(speech)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(rate) // Half a second.
                .build()
                .apply { write(ByteArray(rate), 0, rate) }
        }.getOrNull()?.takeIf { it.state == AudioTrack.STATE_INITIALIZED }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        session = MediaSession(this, "Read aloud").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (ReadAloud.chapter != null) ReadAloud.resume(this@ReadAloudService)
                }

                override fun onPause() {
                    if (ReadAloud.playing) pause()
                }

                override fun onStop() = finish()

                override fun onCustomAction(action: String, extras: Bundle?) = finish()
            }, main)
            isActive = true
        }
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                if (ReadAloud.playing) speakFrom(ReadAloud.paragraph)
            } else {
                stopBecause("Text-to-speech isn't available on this phone")
            }
        }
        tts.setAudioAttributes(speech)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                main.post { if (isCurrent(utteranceId)) started(paragraphOf(utteranceId)) }
            }

            override fun onDone(utteranceId: String) {
                main.post { ended(utteranceId, spoken = true) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                main.post { ended(utteranceId, spoken = false) }
            }
        })
    }

    // Speech goes by the round it was asked for in, as news of the paragraph cut off can come after a new start.
    private var round = 0

    private fun isCurrent(utterance: String) = ReadAloud.playing && utterance.substringBefore(':') == "$round"

    private fun paragraphOf(utterance: String) = utterance.split(':')[1].toInt()

    private fun ended(utterance: String, spoken: Boolean) {
        if (!isCurrent(utterance)) return
        spoke = spoke || spoken
        if (!utterance.endsWith(MORE)) done(paragraphOf(utterance))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> pause()
            ACTION_STOP -> finish()
            else -> play()
        }
        return START_NOT_STICKY
    }

    private fun play() {
        if (ReadAloud.chapter == null) return finish()
        ReadAloud.playing = true
        // The notification first, as Android 15 gives the sound only to an app that is seen to play.
        showNotification()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Toast.makeText(this, "Another app is using the sound, such as a call", Toast.LENGTH_LONG).show()
            return pause()
        }
        interrupted = false
        stats.hear(ReadAloud.title?.item)
        if (ready) speakFrom(ReadAloud.paragraph)
    }

    /** Pauses, and with [interrupted] goes on by itself once the sound is this app's again. */
    private fun pause(interrupted: Boolean = false) {
        hush()
        ReadAloud.playing = false
        this.interrupted = interrupted
        if (!interrupted) audio.abandonAudioFocusRequest(focus)
        stats.hear(null)
        showNotification()
    }

    private fun focusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (interrupted) if (ReadAloud.isTimeToSleep()) finish() else play()
            AudioManager.AUDIOFOCUS_LOSS -> if (ReadAloud.playing || interrupted) pause()
            else -> if (ReadAloud.playing) pause(interrupted = true)
        }
    }

    /** Stops speaking, and waiting for the next chapter. */
    private fun hush() {
        round++
        goingOn?.cancel()
        goingOn = null
        tts.stop()
        silence?.stop()
    }

    private fun speakFrom(index: Int) {
        val blocks = ReadAloud.chapter?.blocks ?: return
        hush()
        spoke = false
        val last = lastBlock()
        if (last < 0) return stopBecause("There is no text to read aloud here")
        // The rate set in the phone's own settings stops counting once an app sets one.
        val usual = Secure.getInt(contentResolver, "tts_default_rate", 100) / 100f
        tts.setSpeechRate(usual * settings.aloudSpeed)
        // A voice taken off the phone since gives way to the phone's own.
        val voice = settings.aloudVoice?.let { name -> tts.voices.orEmpty().find { it.name == name } } ?: tts.defaultVoice
        if (voice != null && voice != tts.voice) tts.voice = voice
        silence?.reloadStaticData()
        silence?.play()
        for (i in minOf(index, last)..last) {
            if (blocks[i].text.isEmpty()) continue
            val pieces = pieces(blocks[i].text, MAX_SPOKEN)
            pieces.forEachIndexed { k, piece -> tts.speak(piece, TextToSpeech.QUEUE_ADD, null, "$round:$i" + if (k < pieces.lastIndex) MORE else "") }
        }
    }

    /** The last block with something to say, or -1. */
    private fun lastBlock() = ReadAloud.chapter?.blocks.orEmpty().indexOfLast { it.text.isNotEmpty() }

    private fun started(index: Int) {
        val chapter = ReadAloud.chapter ?: return
        ReadAloud.paragraph = index
        ReadAloud.title?.heard?.invoke(chapter, index)
        if (index > lastBlock() - FETCH_AHEAD && goesOn()) fetchAfter(chapter)
    }

    private fun done(index: Int) {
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
            button(R.drawable.ic_pause, "Pause", ACTION_PAUSE)
        } else {
            button(R.drawable.ic_play_arrow, "Play", ACTION_PLAY)
        }
        // Notifications show outside the app, so incognito mode names nothing there.
        val chapter = ReadAloud.chapter.takeUnless { incognito }
        val title = chapter?.chapterTitle ?: "Reading aloud"
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, chapter?.novelTitle)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(if (ReadAloud.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP)
                .addCustomAction(ACTION_STOP, "Stop", R.drawable.ic_close)
                .build(),
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reader_mode)
            .setContentTitle(title)
            .setContentText(chapter?.novelTitle)
            .setContentIntent(open.takeUnless { incognito }) // Only the menu opens incognito mode.
            .setOngoing(true)
            .addAction(toggle)
            .addAction(button(R.drawable.ic_close, "Stop", ACTION_STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
        startForeground(if (incognito) INCOGNITO_NOTIFICATION_ID else NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun button(icon: Int, name: String, action: String): Notification.Action {
        val intent = PendingIntent.getService(this, action.hashCode(), Intent(this, javaClass).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(this, icon), name, intent).build()
    }

    private fun finish() {
        hush()
        interrupted = false
        audio.abandonAudioFocusRequest(focus)
        ReadAloud.stopped()
        stats.hear(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        session.release()
        silence?.release()
        tts.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

/** [ReadAloudService] in the process of incognito mode. */
class IncognitoReadAloudService : ReadAloudService()
