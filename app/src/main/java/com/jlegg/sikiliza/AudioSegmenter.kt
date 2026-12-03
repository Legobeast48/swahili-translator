package com.jlegg.sikiliza

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.sqrt

/**
 * Listens to the phone's own microphone and cuts the sound into phrases at
 * natural pauses. Each phrase is handed on as 16 kHz mono 16-bit PCM bytes.
 */
class AudioSegmenter(
    private val pauseMs: Int,
    sensitivity: Float,
    private val onLevel: (Float) -> Unit,
    private val onPhrase: (ByteArray) -> Unit,
    private val onError: (String) -> Unit,
) {
    companion object {
        const val SAMPLE_RATE = 16000
        private const val FRAME_MS = 20
        private const val FRAME = SAMPLE_RATE * FRAME_MS / 1000 // 320 samples
        private const val PRE_ROLL_FRAMES = 15        // keep 300 ms before speech starts
        private const val ONSET_FRAMES = 3            // 60 ms of sound to count as speech
        private const val MIN_SPEECH_FRAMES = 15      // ignore blips shorter than 300 ms
        private const val MAX_PHRASE_FRAMES = 12_000 / FRAME_MS // cut very long phrases at 12 s
    }

    /** While true, sound is ignored (used when the app's voice is coming out of the speaker). */
    @Volatile
    var paused = false

    @Volatile
    private var running = false
    private var thread: Thread? = null

    private val sens = sensitivity.coerceIn(0f, 1f)
    private val factor = 6f - 4.2f * sens           // threshold above background noise
    private val minAbsRms = 260f - 200f * sens      // absolute floor (out of 32768)

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "Sikiliza-audio").also { it.start() }
    }

    fun stop() {
        running = false
        thread?.join(1500)
        thread = null
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufSize = maxOf(minBuf, FRAME * 2 * 20)
        for (source in listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            try {
                val r = AudioRecord(
                    source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufSize
                )
                if (r.state == AudioRecord.STATE_INITIALIZED) return r
                r.release()
            } catch (e: Exception) {
                // try the next source
            }
        }
        return null
    }

    private fun loop() {
        val record = openRecorder()
        if (record == null) {
            running = false
            onError("Could not open the microphone")
            return
        }
        try {
            record.startRecording()
        } catch (e: Exception) {
            record.release()
            running = false
            onError("Could not start the microphone")
            return
        }

        val buf = ShortArray(FRAME)
        val preRoll = ArrayDeque<ShortArray>()
        val phrase = ArrayList<ShortArray>()
        var inSpeech = false
        var onset = 0
        var speechFrames = 0
        var silenceFrames = 0
        var noiseFloor = 200f
        val silenceLimit = (pauseMs / FRAME_MS).coerceAtLeast(5)

        try {
            while (running) {
                var read = 0
                while (read < FRAME && running) {
                    val n = record.read(buf, read, FRAME - read)
                    if (n <= 0) {
                        Thread.sleep(10)
                        break
                    }
                    read += n
                }
                if (read < FRAME) continue

                val rms = rms(buf)
                onLevel((rms / 3000f).coerceIn(0f, 1f))

                if (paused) {
                    preRoll.clear(); phrase.clear()
                    inSpeech = false; onset = 0; speechFrames = 0; silenceFrames = 0
                    continue
                }

                val chunk = buf.copyOf()
                val threshold = maxOf(minAbsRms, noiseFloor * factor)
                val loud = rms > threshold

                // Background noise level: adapts quickly in quiet, very slowly otherwise
                noiseFloor = if (!loud && !inSpeech) {
                    0.95f * noiseFloor + 0.05f * rms
                } else {
                    0.998f * noiseFloor + 0.002f * rms
                }.coerceAtLeast(40f)

                if (!inSpeech) {
                    preRoll.addLast(chunk)
                    if (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
                    if (loud) {
                        onset++
                        if (onset >= ONSET_FRAMES) {
                            inSpeech = true
                            phrase.addAll(preRoll)
                            preRoll.clear()
                            speechFrames = onset
                            silenceFrames = 0
                        }
                    } else {
                        onset = 0
                    }
                } else {
                    phrase.add(chunk)
                    if (loud) {
                        speechFrames++
                        silenceFrames = 0
                    } else {
                        silenceFrames++
                    }
                    val tooLong = phrase.size >= MAX_PHRASE_FRAMES
                    if (silenceFrames >= silenceLimit || tooLong) {
                        if (speechFrames >= MIN_SPEECH_FRAMES) emit(phrase)
                        phrase.clear()
                        speechFrames = 0
                        silenceFrames = 0
                        onset = 0
                        // If we cut mid-speech, carry straight on into the next phrase
                        inSpeech = tooLong && loud
                    }
                }
            }
        } finally {
            try { record.stop() } catch (e: Exception) { }
            record.release()
            onLevel(0f)
        }
    }

    private fun emit(frames: List<ShortArray>) {
        val total = frames.sumOf { it.size }
        val bytes = ByteArray(total * 2)
        var i = 0
        for (f in frames) {
            for (s in f) {
                val v = s.toInt()
                bytes[i++] = (v and 0xFF).toByte()
                bytes[i++] = ((v shr 8) and 0xFF).toByte()
            }
        }
        onPhrase(bytes)
    }

    private fun rms(b: ShortArray): Float {
        var sum = 0.0
        for (s in b) {
            val d = s.toDouble()
            sum += d * d
        }
        return sqrt(sum / b.size).toFloat()
    }
}
