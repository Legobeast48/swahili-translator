package com.jlegg.sikiliza

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

data class PhraseResult(val swahili: String, val english: String)

/** Turns one phrase of Swahili audio into Swahili text plus English text. Blocking: call off the main thread. */
interface Translator {
    fun translate(pcm: ByteArray, context: List<String>): PhraseResult
}

class ApiException(val code: Int, detail: String) : Exception(detail)

object Http {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .build()

    fun postJson(url: String, body: JSONObject, headers: Map<String, String> = emptyMap()): JSONObject {
        val builder = Request.Builder().url(url).post(body.toString().toRequestBody(JSON))
        for ((k, v) in headers) builder.header(k, v)
        return execute(builder.build())
    }

    fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw ApiException(resp.code, errorMessage(text))
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private fun errorMessage(text: String): String = try {
        when (val e = JSONObject(text).opt("error")) {
            is JSONObject -> e.optString("message", text.take(200))
            is String -> e
            else -> text.take(200)
        }
    } catch (ex: Exception) {
        text.take(200)
    }
}

object Wav {
    fun fromPcm16(pcm: ByteArray, sampleRate: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + pcm.size)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1.toShort())          // PCM
        header.putShort(1.toShort())          // mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2)         // byte rate
        header.putShort(2.toShort())          // block align
        header.putShort(16.toShort())         // bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcm.size)
        val out = ByteArrayOutputStream(44 + pcm.size)
        out.write(header.array())
        out.write(pcm)
        return out.toByteArray()
    }
}

/** Google Cloud Speech-to-Text (Swahili) + Google Cloud Translation. One API key covers both. */
class GoogleTranslator(private val key: String, private val locale: String) : Translator {
    override fun translate(pcm: ByteArray, context: List<String>): PhraseResult {
        val config = JSONObject()
            .put("encoding", "LINEAR16")
            .put("sampleRateHertz", AudioSegmenter.SAMPLE_RATE)
            .put("languageCode", locale)
            .put("enableAutomaticPunctuation", true)
        val body = JSONObject()
            .put("config", config)
            .put("audio", JSONObject().put("content", Base64.encodeToString(pcm, Base64.NO_WRAP)))
        val stt = Http.postJson("https://speech.googleapis.com/v1/speech:recognize?key=$key", body)

        val results = stt.optJSONArray("results") ?: return PhraseResult("", "")
        val sb = StringBuilder()
        for (i in 0 until results.length()) {
            val alts = results.getJSONObject(i).optJSONArray("alternatives") ?: continue
            if (alts.length() > 0) sb.append(alts.getJSONObject(0).optString("transcript")).append(' ')
        }
        val swahili = sb.toString().trim()
        if (swahili.isEmpty()) return PhraseResult("", "")

        val tr = Http.postJson(
            "https://translation.googleapis.com/language/translate/v2?key=$key",
            JSONObject()
                .put("q", swahili)
                .put("source", "sw")
                .put("target", "en")
                .put("format", "text")
        )
        val english = tr.getJSONObject("data").getJSONArray("translations")
            .getJSONObject(0).optString("translatedText").trim()
        return PhraseResult(swahili, english)
    }
}

/** OpenAI speech-to-text (Swahili) + a chat model for the translation. */
class OpenAiTranslator(
    private val key: String,
    private val transcribeModel: String,
    private val translateModel: String,
) : Translator {
    override fun translate(pcm: ByteArray, context: List<String>): PhraseResult {
        val wav = Wav.fromPcm16(pcm, AudioSegmenter.SAMPLE_RATE)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", transcribeModel)
            .addFormDataPart("language", "sw")
            .addFormDataPart("response_format", "json")
            .addFormDataPart("file", "speech.wav", wav.toRequestBody("audio/wav".toMediaType()))
            .build()
        val req = Request.Builder()
            .url("https://api.openai.com/v1/audio/transcriptions")
            .header("Authorization", "Bearer $key")
            .post(form)
            .build()
        val swahili = Http.execute(req).optString("text").trim()
        if (swahili.isEmpty()) return PhraseResult("", "")

        val system = buildString {
            append("You translate spoken Swahili (including Sheng and mixed Swahili-English) ")
            append("into natural, concise English. Reply with the English translation only, ")
            append("with no notes or explanations. If the text is already English, return it unchanged.")
            if (context.isNotEmpty()) {
                append("\nEarlier in the conversation, for context only (do not translate this): ")
                append(context.joinToString(" | "))
            }
        }
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", swahili))
        val resp = Http.postJson(
            "https://api.openai.com/v1/chat/completions",
            JSONObject().put("model", translateModel).put("messages", messages),
            mapOf("Authorization" to "Bearer $key")
        )
        val english = resp.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").optString("content").trim()
        return PhraseResult(swahili, english)
    }
}

/** Google Gemini: one call listens to the Swahili audio and returns both transcript and translation. */
class GeminiTranslator(private val key: String, private val model: String) : Translator {
    companion object {
        const val BACKUP_MODEL = "gemini-flash-lite-latest"
        private val BUSY_CODES = setOf(429, 500, 503, 504)
    }

    /** Tries the chosen model, retries once if Google is busy, then falls back to the lighter model. */
    override fun translate(pcm: ByteArray, context: List<String>): PhraseResult {
        val models = if (model == BACKUP_MODEL) listOf(model, model) else listOf(model, BACKUP_MODEL)
        var last: ApiException? = null
        for ((i, m) in models.withIndex()) {
            try {
                return translateWith(m, pcm, context)
            } catch (e: ApiException) {
                if (e.code !in BUSY_CODES) throw e
                last = e
                if (i == 0) Thread.sleep(700)
            }
        }
        throw last ?: ApiException(503, "Gemini is busy")
    }

    private fun translateWith(model: String, pcm: ByteArray, context: List<String>): PhraseResult {
        val wav = Wav.fromPcm16(pcm, AudioSegmenter.SAMPLE_RATE)
        val prompt = buildString {
            append("This audio is a short piece of live speech, mostly in Swahili ")
            append("(it may include Sheng or some English). ")
            append("1) Write down exactly what is said, in the language spoken. ")
            append("2) Translate it into natural, concise English. ")
            append("If there is no clear speech, return empty strings. Never invent words that were not spoken. ")
            append("Reply only with JSON: {\"swahili\": \"...\", \"english\": \"...\"}")
            if (context.isNotEmpty()) {
                append("\nEarlier in the conversation, for context only: ")
                append(context.joinToString(" | "))
            }
        }
        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "audio/wav")
                        .put("data", Base64.encodeToString(wav, Base64.NO_WRAP))
                )
            )
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("temperature", 0)
            )
        val resp = Http.postJson(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            body,
            mapOf("x-goog-api-key" to key)
        )
        val candidates = resp.optJSONArray("candidates") ?: return PhraseResult("", "")
        if (candidates.length() == 0) return PhraseResult("", "")
        val outParts = candidates.getJSONObject(0).optJSONObject("content")?.optJSONArray("parts")
            ?: return PhraseResult("", "")
        val sb = StringBuilder()
        for (i in 0 until outParts.length()) {
            val p = outParts.getJSONObject(i)
            if (!p.optBoolean("thought", false)) sb.append(p.optString("text"))
        }
        var text = sb.toString().trim()
        if (text.startsWith("```")) {
            text = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return PhraseResult("", "")
        val json = JSONObject(text.substring(start, end + 1))
        return PhraseResult(json.optString("swahili").trim(), json.optString("english").trim())
    }
}
