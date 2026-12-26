package io.github.ahanafy41.waraqa.storage

import android.content.Context
import android.content.SharedPreferences
import io.github.ahanafy41.waraqa.domain.OcrConfig
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

class SettingsStore(private val preferences: SharedPreferences) {
    private val writeLock: Any = Any()

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun load(): OcrConfig = decodeConfig(preferences.getString(PREF_CONFIG_JSON, null))

    fun save(config: OcrConfig) {
        synchronized(writeLock) {
            preferences.edit().putString(PREF_CONFIG_JSON, encodeConfig(config)).apply()
        }
    }

    fun update(transform: (OcrConfig) -> OcrConfig): OcrConfig {
        synchronized(writeLock) {
            val current = decodeConfig(preferences.getString(PREF_CONFIG_JSON, null))
            val updated = transform(current)
            preferences.edit().putString(PREF_CONFIG_JSON, encodeConfig(updated)).apply()
            return updated
        }
    }

    fun toEngineConfigJson(config: OcrConfig, modelsDir: File, arabicFontPath: String): String =
        Companion.toEngineConfigJson(config, modelsDir, arabicFontPath)

    @Serializable
    private data class EngineConfigPayload(
        val modelsDir: String,
        val recognizerFile: String,
        val useLayout: Boolean,
        val useTables: Boolean,
        val useCouplets: Boolean,
        val noEnglish: Boolean,
        val pageBreaks: Boolean,
        val pageSeparator: String,
        val fullPage: Boolean,
        val noCrop: Boolean,
        val noSplit: Boolean,
        val customModelPath: String?,
        val customLayoutPath: String?,
        val arabicFontPath: String,
    )

    companion object {
        private const val PREFS_NAME = "waraqa_settings"
        private const val PREF_CONFIG_JSON = "ocr_config_json"
        private val VALID_RECOGNIZERS = setOf("v1.onnx", "v1-int8.onnx")

        @OptIn(ExperimentalSerializationApi::class)
        private val JSON_CODEC = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = true
        }

        fun decodeConfig(rawJson: String?): OcrConfig {
            if (rawJson.isNullOrBlank()) return OcrConfig()
            val parsed = runCatching {
                JSON_CODEC.decodeFromString(OcrConfig.serializer(), rawJson)
            }.getOrElse { OcrConfig() }
            val safeRecognizer = if (parsed.recognizerFile in VALID_RECOGNIZERS) {
                parsed.recognizerFile
            } else {
                OcrConfig().recognizerFile
            }
            return parsed.copy(recognizerFile = safeRecognizer)
        }

        fun encodeConfig(config: OcrConfig): String =
            JSON_CODEC.encodeToString(OcrConfig.serializer(), config)

        fun toEngineConfigJson(config: OcrConfig, modelsDir: File, arabicFontPath: String): String {
            val payload = EngineConfigPayload(
                modelsDir = modelsDir.absolutePath,
                recognizerFile = config.recognizerFile,
                useLayout = config.useLayout,
                useTables = config.useTables,
                useCouplets = config.useCouplets,
                noEnglish = config.noEnglish,
                pageBreaks = config.pageBreaks,
                pageSeparator = config.pageSeparator,
                fullPage = config.fullPage,
                noCrop = config.noCrop,
                noSplit = config.noSplit,
                customModelPath = config.customModelPath?.takeIf { path -> path.isNotBlank() },
                customLayoutPath = config.customLayoutPath?.takeIf { path -> path.isNotBlank() },
                arabicFontPath = arabicFontPath,
            )
            return JSON_CODEC.encodeToString(EngineConfigPayload.serializer(), payload)
        }
    }
}
