package io.github.ahanafy41.waraqa.ui.reader

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import io.github.ahanafy41.waraqa.domain.TtsEngineInfo
import io.github.ahanafy41.waraqa.domain.TtsVoiceInfo
import java.util.Locale

data class TtsRuntimeConfig(
    val enginePackage: String? = null,
    val voiceName: String? = null,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
)

object TtsEngineCatalog {
    private val ARABIC_LOCALE = Locale("ar")

    fun listInstalledEngines(tts: TextToSpeech?): List<TtsEngineInfo> {
        val engines = runCatching { tts?.engines.orEmpty() }.getOrDefault(emptyList())
        return engines
            .filter { it.name.isNotBlank() }
            .distinctBy { it.name }
            .map { engine ->
                TtsEngineInfo(
                    packageName = engine.name,
                    label = engine.label?.takeIf { it.isNotBlank() } ?: engine.name,
                )
            }
            .sortedBy { it.label.lowercase(Locale.ROOT) }
    }

    fun listArabicVoices(tts: TextToSpeech?): List<TtsVoiceInfo> {
        val voices = runCatching { tts?.voices.orEmpty() }.getOrDefault(emptyList())
        return voices
            .filter { isUsableArabicVoice(it) }
            .map { voice ->
                TtsVoiceInfo(
                    name = voice.name,
                    localeTag = voice.locale.toLanguageTag(),
                    displayLabel = formatVoiceLabel(voice),
                    isNetwork = voice.isNetworkConnectionRequired,
                )
            }
            .sortedWith(compareBy<TtsVoiceInfo> { it.isNetwork }.thenBy { it.displayLabel })
    }

    fun resolveVoice(tts: TextToSpeech, preferredVoiceName: String?): Voice? {
        val voices = runCatching { tts.voices.orEmpty() }.getOrDefault(emptyList())
        if (!preferredVoiceName.isNullOrBlank()) {
            val matched = voices.firstOrNull { it.name == preferredVoiceName && !isNotInstalled(it) }
            if (matched != null) return matched
        }
        val arabicVoices = voices.filter { isUsableArabicVoice(it) }
        return arabicVoices
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality })
            .firstOrNull()
    }

    private fun isUsableArabicVoice(voice: Voice): Boolean {
        val lang = voice.locale?.language ?: return false
        return lang.equals(ARABIC_LANG_CODE, ignoreCase = true) && !isNotInstalled(voice)
    }

    private fun isNotInstalled(voice: Voice): Boolean {
        val features = runCatching { voice.features }.getOrNull().orEmpty()
        return features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
    }

    private fun formatVoiceLabel(voice: Voice): String {
        val country = voice.locale.getDisplayCountry(ARABIC_LOCALE).takeIf { it.isNotBlank() }
        val base = if (country != null) "العربية ($country)" else "العربية"
        val mode = if (voice.isNetworkConnectionRequired) "شبكي" else "محلي"
        val shortTag = voice.name.substringAfterLast('-').take(10)
        return "$base — $mode ($shortTag)"
    }

    private const val ARABIC_LANG_CODE = "ar"
}
