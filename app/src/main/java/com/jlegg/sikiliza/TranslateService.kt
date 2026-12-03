package com.jlegg.sikiliza

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Foreground service: keeps listening and translating while the screen is off.
 * Phrases are translated in parallel but spoken strictly in the order heard.
 */
class TranslateService : Service() {

    companion object {
        const val ACTION_STOP = "com.jlegg.sikiliza.STOP"
        private const val CHANNEL_ID = "live_translation"
        private const val NOTIFICATION_ID = 1

        private val junkPhrases = listOf(
            "asante kwa kutazama", "thank you for watching", "subtitles by",
            "tafadhali jiandikishe", "manukuu",
        )
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var segmenter: AudioSegmenter? = null
    private var speaker: Speaker? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var queue: Channel<Deferred<Result<PhraseResult>>>? = null
    private var transcriptFile: File? = null
    private var settings = AppSettings()
    private val recentSwahili = ArrayDeque<String>()
    private var nextId = System.currentTimeMillis()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        if (!LiveState.running.value) {
            startInForeground()
            begin()
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live translation", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TranslateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sikiliza is listening")
            .setContentText("Translating Swahili into English")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun begin() {
        settings = AppSettings.load(this)
        if (!settings.hasKey()) {
            LiveState.status.value = "Add your API key in Settings first"
            stopEverything()
            return
        }
        val translator: Translator = when (settings.provider) {
            Provider.GEMINI -> GeminiTranslator(settings.geminiKey.trim(), settings.geminiModel.trim())
            Provider.GOOGLE -> GoogleTranslator(settings.googleKey.trim(), settings.swahiliLocale)
            Provider.OPENAI -> OpenAiTranslator(
                settings.openAiKey.trim(),
                settings.openAiTranscribeModel.trim(),
                settings.openAiTranslateModel.trim(),
            )
        }

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sikiliza:listening").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }

        speaker = Speaker(
            this,
            onSpeakingChanged = { speaking ->
                // Without headphones, stop listening while our own voice plays from the speaker
                segmenter?.paused = speaking && !AudioRoute.headphonesConnected(this)
            },
            onError = { LiveState.status.value = it },
        ).also { it.configure(settings.englishVoice, settings.speechRate) }

        transcriptFile = newTranscriptFile()
        recentSwahili.clear()

        val q = Channel<Deferred<Result<PhraseResult>>>(Channel.UNLIMITED)
        queue = q
        scope.launch {
            for (job in q) handle(job.await())
        }
        scope.launch {
            LiveState.commands.collect { cmd ->
                if (cmd == LiveState.Command.REPEAT_LAST) {
                    LiveState.entries.value.lastOrNull { it.error == null && it.english.isNotBlank() }
                        ?.let { speaker?.speak(it.english) }
                }
            }
        }

        LiveState.running.value = true
        LiveState.status.value = "Listening…"

        segmenter = AudioSegmenter(
            pauseMs = settings.pauseMs,
            sensitivity = settings.sensitivity,
            onLevel = { LiveState.level.value = it },
            onPhrase = { pcm -> onPhrase(pcm, translator) },
            onError = { msg ->
                LiveState.status.value = msg
                scope.launch { stopEverything() }
            },
        ).also { it.start() }
    }

    /** Called on the audio thread for each phrase heard. */
    private fun onPhrase(pcm: ByteArray, translator: Translator) {
        val q = queue ?: return
        val context = synchronized(recentSwahili) { recentSwahili.toList() }
        LiveState.pending.update { it + 1 }
        val job = scope.async(Dispatchers.IO) {
            runCatching { translator.translate(pcm, context) }
        }
        q.trySend(job)
    }

    private fun handle(result: Result<PhraseResult>) {
        LiveState.pending.update { (it - 1).coerceAtLeast(0) }
        result.onSuccess { p ->
            val sw = p.swahili.trim()
            val lower = sw.lowercase(Locale.ROOT)
            if (p.english.isBlank() || sw.length < 2 || junkPhrases.any { lower.contains(it) }) return
            val entry = Entry(nextId++, System.currentTimeMillis(), sw, p.english.trim())
            LiveState.add(entry)
            appendTranscript(entry)
            synchronized(recentSwahili) {
                recentSwahili.addLast(sw)
                while (recentSwahili.size > 3) recentSwahili.removeFirst()
            }
            if (settings.speakAloud) speaker?.speak(entry.english)
            if (LiveState.running.value) LiveState.status.value = "Listening…"
        }.onFailure { ex ->
            val msg = friendlyError(ex)
            LiveState.status.value = msg
            if (LiveState.entries.value.lastOrNull()?.error != msg) {
                LiveState.add(Entry(nextId++, System.currentTimeMillis(), "", "", error = msg))
            }
        }
    }

    private fun friendlyError(ex: Throwable): String = when (ex) {
        is UnknownHostException -> "No internet connection"
        is SocketTimeoutException -> "Connection too slow — timed out"
        is ApiException -> when (ex.code) {
            400 -> "Request rejected: ${ex.message}"
            401, 403 -> "API key problem: ${ex.message}"
            429 -> "Quota or rate limit reached: ${ex.message}"
            else -> "Service error ${ex.code}: ${ex.message}"
        }
        else -> "Error: ${ex.message ?: ex.javaClass.simpleName}"
    }

    private fun newTranscriptFile(): File? = try {
        val dir = File(getExternalFilesDir(null) ?: filesDir, "transcripts")
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(Date())
        File(dir, "session_$stamp.txt")
    } catch (e: Exception) {
        null
    }

    private fun appendTranscript(e: Entry) {
        val f = transcriptFile ?: return
        try {
            val t = SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(e.time))
            f.appendText("[$t]\nSW: ${e.swahili}\nEN: ${e.english}\n\n")
        } catch (ex: Exception) {
        }
    }

    private fun stopEverything() {
        segmenter?.stop()
        segmenter = null
        speaker?.shutdown()
        speaker = null
        queue?.close()
        queue = null
        scope.coroutineContext.cancelChildren()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        LiveState.running.value = false
        LiveState.level.value = 0f
        LiveState.pending.value = 0
        if (LiveState.status.value == "Listening…") LiveState.status.value = "Stopped"
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (LiveState.running.value) {
            segmenter?.stop()
            speaker?.shutdown()
            wakeLock?.let { if (it.isHeld) it.release() }
            LiveState.running.value = false
            LiveState.level.value = 0f
            LiveState.pending.value = 0
            LiveState.status.value = "Stopped"
        }
        scope.cancel()
        super.onDestroy()
    }
}
