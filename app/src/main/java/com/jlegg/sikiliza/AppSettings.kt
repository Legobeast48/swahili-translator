package com.jlegg.sikiliza

import android.content.Context

enum class Provider { GEMINI, GOOGLE, OPENAI }

data class AppSettings(
    val provider: Provider = Provider.GEMINI,
    val geminiKey: String = "",
    val geminiModel: String = "gemini-flash-latest",
    val googleKey: String = "",
    val swahiliLocale: String = "sw-TZ",
    val openAiKey: String = "",
    val openAiTranscribeModel: String = "gpt-4o-transcribe",
    val openAiTranslateModel: String = "gpt-4o-mini",
    val englishVoice: String = "en-GB",
    val speechRate: Float = 1.1f,
    val pauseMs: Int = 700,
    /** 0..1 — higher picks up quieter / more distant voices (and more noise). */
    val sensitivity: Float = 0.5f,
    val speakAloud: Boolean = true,
) {
    fun hasKey(): Boolean = when (provider) {
        Provider.GEMINI -> geminiKey.isNotBlank()
        Provider.GOOGLE -> googleKey.isNotBlank()
        Provider.OPENAI -> openAiKey.isNotBlank()
    }

    companion object {
        private const val PREFS = "sikiliza_settings"

        fun load(context: Context): AppSettings {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val d = AppSettings()
            val provider = try {
                Provider.valueOf(p.getString("provider", d.provider.name) ?: d.provider.name)
            } catch (e: IllegalArgumentException) {
                d.provider
            }
            return AppSettings(
                provider = provider,
                geminiKey = p.getString("geminiKey", d.geminiKey) ?: "",
                geminiModel = p.getString("geminiModel", d.geminiModel) ?: d.geminiModel,
                googleKey = p.getString("googleKey", d.googleKey) ?: "",
                swahiliLocale = p.getString("swahiliLocale", d.swahiliLocale) ?: d.swahiliLocale,
                openAiKey = p.getString("openAiKey", d.openAiKey) ?: "",
                openAiTranscribeModel = p.getString("openAiTranscribeModel", d.openAiTranscribeModel)
                    ?: d.openAiTranscribeModel,
                openAiTranslateModel = p.getString("openAiTranslateModel", d.openAiTranslateModel)
                    ?: d.openAiTranslateModel,
                englishVoice = p.getString("englishVoice", d.englishVoice) ?: d.englishVoice,
                speechRate = p.getFloat("speechRate", d.speechRate),
                pauseMs = p.getInt("pauseMs", d.pauseMs),
                sensitivity = p.getFloat("sensitivity", d.sensitivity),
                speakAloud = p.getBoolean("speakAloud", d.speakAloud),
            )
        }

        fun save(context: Context, s: AppSettings) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("provider", s.provider.name)
                .putString("geminiKey", s.geminiKey)
                .putString("geminiModel", s.geminiModel)
                .putString("googleKey", s.googleKey)
                .putString("swahiliLocale", s.swahiliLocale)
                .putString("openAiKey", s.openAiKey)
                .putString("openAiTranscribeModel", s.openAiTranscribeModel)
                .putString("openAiTranslateModel", s.openAiTranslateModel)
                .putString("englishVoice", s.englishVoice)
                .putFloat("speechRate", s.speechRate)
                .putInt("pauseMs", s.pauseMs)
                .putFloat("sensitivity", s.sensitivity)
                .putBoolean("speakAloud", s.speakAloud)
                .apply()
        }
    }
}
