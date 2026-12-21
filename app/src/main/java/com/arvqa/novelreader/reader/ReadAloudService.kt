package com.arvqa.novelreader.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import com.arvqa.novelreader.data.ChapterProgress
import com.arvqa.novelreader.data.normalizeUrl
import com.arvqa.novelreader.extract.Chapter
import com.arvqa.novelreader.extract.ReaderBlock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** What read aloud is reading, for the Reader screen to show. Written on the main thread. */
object ReadAloud {
    var chapter by mutableStateOf<Chapter?>(null)
        private set

    /** The index in [Chapter.blocks] of the paragraph being read. */
    var paragraph by mutableIntStateOf(0)
        internal set

    var playing by mutableStateOf(false)
        internal set

    /** Whether each paragraph read is saved as reading progress; not for incognito tabs. */
    internal var saveProgress = true
        private set

    /** Reads [chapter] aloud from block [from], with the screen on or off. */
    fun play(context: Context, chapter: Chapter, from: Int, saveProgress: Boolean) {
        this.chapter = chapter
        this.saveProgress = saveProgress
        paragraph = from.coerceIn(0, (chapter.blocks.size - 1).coerceAtLeast(0))
        playing = true
        context.startForegroundService(Intent(context, ReadAloudService::class.java))
    }

    fun pause(context: Context) {
        context.startService(Intent(context, ReadAloudService::class.java).setAction(ACTION_PAUSE))
    }

    internal fun stopped() {
        playing = false
        chapter = null
    }
}

private const val ACTION_PLAY = "play"
private const val ACTION_PAUSE = "pause"
private const val ACTION_STOP = "stop"
private const val CHANNEL = "read_aloud"
private const val NOTIFICATION_ID = 2

/**
 * Speaks [ReadAloud.chapter] paragraph by paragraph with Android's text-to-speech, as a
 * foreground service with a notification, so reading goes on with the screen off. Each
 * paragraph it starts is saved as the chapter's reading progress.
 */
class ReadAloudService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var tts: TextToSpeech
    private var ready = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                if (ReadAloud.playing) speakFrom(ReadAloud.paragraph)
            } else {
                Toast.makeText(this, "Text-to-speech isn't available on this phone", Toast.LENGTH_LONG).show()
                finish()
            }
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                main.post { started(utteranceId.toInt()) }
            }

            override fun onDone(utteranceId: String) {
                main.post { if (ReadAloud.playing && utteranceId.toInt() == lastBlock()) finish() }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                onDone(utteranceId)
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                tts.stop()
                ReadAloud.playing = false
                showNotification()
            }
            ACTION_STOP -> finish()
            else -> {
                if (ReadAloud.chapter == null) {
                    finish()
                } else {
                    ReadAloud.playing = true
                    showNotification()
                    if (ready) speakFrom(ReadAloud.paragraph)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun speakFrom(index: Int) {
        val blocks = ReadAloud.chapter?.blocks ?: return
        tts.stop()
        for (i in index until blocks.size) {
            val text = when (val block = blocks[i]) {
                is ReaderBlock.Paragraph -> block.text
                is ReaderBlock.Heading -> block.text
            }
            tts.speak(text, TextToSpeech.QUEUE_ADD, null, i.toString())
        }
    }

    private fun lastBlock() = (ReadAloud.chapter?.blocks?.size ?: 0) - 1

    private fun started(index: Int) {
        val chapter = ReadAloud.chapter ?: return
        ReadAloud.paragraph = index
        if (!ReadAloud.saveProgress) return
        val progress = ChapterProgress(
            chapterUrl = normalizeUrl(chapter.url),
            siteDomain = Uri.parse(chapter.url).host.orEmpty(),
            novelTitle = chapter.novelTitle,
            chapterTitle = chapter.chapterTitle,
            paragraphIndex = index,
            percent = (index + 1f) / chapter.blocks.size,
            updatedAt = System.currentTimeMillis(),
        )
        scope.launch { (application as NovelReaderApp).database.chapterProgress().save(progress) }
    }

    private fun showNotification() {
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
        val chapter = ReadAloud.chapter
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reader_mode)
            .setContentTitle(chapter?.chapterTitle ?: "Reading aloud")
            .setContentText(chapter?.novelTitle)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(toggle)
            .addAction(Notification.Action.Builder(null, "Stop", action(ACTION_STOP)).build())
            .build()
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun action(name: String) = PendingIntent.getService(
        this, name.hashCode(), Intent(this, ReadAloudService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun finish() {
        ReadAloud.stopped()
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
