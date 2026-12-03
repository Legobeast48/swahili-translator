package com.jlegg.sikiliza

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks English through the phone's text-to-speech engine. Output uses the
 * media stream, so it goes to connected Bluetooth headphones in full quality.
 */
class Speaker(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit = {},
    private val onError: (String) -> Unit = {},
) : TextToSpeech.OnInitListener {

    @Volatile
    private var ready = false
    private val pending = ArrayList<String>()
    private val active = AtomicInteger(0)
    private var counter = 0
    private var rate = 1.0f
    private var locale: Locale = Locale.UK

    // Declared last: the engine may call onInit straight away if none is installed.
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext, this)

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            onError("No text-to-speech engine. Install \"Speech Services by Google\".")
            return
        }
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                onSpeakingChanged(true)
            }

            override fun onDone(utteranceId: String?) = finished()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finished()

            override fun onError(utteranceId: String?, errorCode: Int) = finished()
        })
        applyVoice()
        ready = true
        val queued = synchronized(pending) { pending.toList().also { pending.clear() } }
        queued.forEach { speak(it) }
    }

    private fun finished() {
        if (active.decrementAndGet() <= 0) {
            active.set(0)
            onSpeakingChanged(false)
        }
    }

    private fun applyVoice() {
        val r = tts.setLanguage(locale)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            val r2 = tts.setLanguage(Locale.US)
            if (r2 == TextToSpeech.LANG_MISSING_DATA || r2 == TextToSpeech.LANG_NOT_SUPPORTED) {
                onError("English voice not installed in the phone's text-to-speech settings")
            }
        }
        tts.setSpeechRate(rate)
    }

    fun configure(languageTag: String, speechRate: Float) {
        locale = Locale.forLanguageTag(languageTag)
        rate = speechRate
        if (ready) applyVoice()
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        if (!ready) {
            synchronized(pending) { pending.add(text) }
            return
        }
        active.incrementAndGet()
        onSpeakingChanged(true)
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "u${counter++}")
    }

    fun shutdown() {
        ready = false
        try {
            tts.stop()
            tts.shutdown()
        } catch (e: Exception) {
        }
    }
}

object AudioRoute {
    private val bluetoothTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        26, // TYPE_BLE_HEADSET (Android 12+)
    )
    private val wiredTypes = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_USB_HEADSET,
    )

    private fun outputs(context: Context): List<AudioDeviceInfo> {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
    }

    fun headphonesConnected(context: Context): Boolean =
        outputs(context).any { it.type in bluetoothTypes || it.type in wiredTypes }

    fun label(context: Context): String {
        val outs = outputs(context)
        val bt = outs.firstOrNull { it.type in bluetoothTypes }
        if (bt != null) {
            val name = bt.productName?.toString()?.takeIf { it.isNotBlank() }
            return if (name != null) "Bluetooth: $name" else "Bluetooth headphones"
        }
        if (outs.any { it.type in wiredTypes }) return "Wired headphones"
        return "Phone speaker (connect headphones)"
    }
}
