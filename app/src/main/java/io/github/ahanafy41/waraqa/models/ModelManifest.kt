package io.github.ahanafy41.waraqa.models

import android.content.Context
import io.github.ahanafy41.waraqa.domain.ModelDescriptor
import io.github.ahanafy41.waraqa.domain.PathSanitizer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class ManifestData(
    @SerialName("hf_commit")
    val hfCommit: String,
    @SerialName("base_url_template")
    val baseUrlTemplate: String,
    val models: List<ModelDescriptor>,
)

object ModelManifest {
    const val ASSET_PATH: String = "model_manifest.json"
    const val MODELS_SUBDIR: String = "models/v1"
    const val LINES_FILE: String = "lines.onnx"
    const val FP16_FILE: String = "v1.onnx"
    const val INT8_FILE: String = "v1-int8.onnx"

    private const val COMMIT_PLACEHOLDER: String = "{commit}"
    private const val PATH_PLACEHOLDER: String = "{path}"
    private const val HTTPS_PREFIX: String = "https://"
    private val COMMIT_REGEX: Regex = Regex("^[0-9a-f]{40}$")
    private val JSON_CODEC: Json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): ManifestData {
        val rawJson = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseJson(rawJson)
    }

    fun parseJson(rawJson: String): ManifestData {
        val manifest = JSON_CODEC.decodeFromString(ManifestData.serializer(), rawJson)
        require(COMMIT_REGEX.matches(manifest.hfCommit)) { "Invalid pinned HF commit format" }
        require(manifest.baseUrlTemplate.startsWith(HTTPS_PREFIX)) { "Manifest base URL must use HTTPS" }
        require(manifest.models.isNotEmpty()) { "Manifest models list must not be empty" }
        manifest.models.forEach(::validateDescriptor)
        return manifest
    }

    fun buildDownloadUrl(manifest: ManifestData, descriptor: ModelDescriptor): String {
        val resolved = manifest.baseUrlTemplate
            .replace(COMMIT_PLACEHOLDER, manifest.hfCommit)
            .replace(PATH_PLACEHOLDER, descriptor.hfRelativePath.trimStart('/'))
        require(resolved.startsWith(HTTPS_PREFIX)) { "Model download URL must use HTTPS" }
        return resolved
    }

    fun findById(manifest: ManifestData, modelId: String): ModelDescriptor? =
        manifest.models.firstOrNull { entry -> entry.id == modelId }

    fun resolveModelsDir(filesDir: File): File = File(filesDir, MODELS_SUBDIR)

    fun resolveModelFile(modelsDir: File, descriptor: ModelDescriptor): File =
        PathSanitizer.requireInsideDir(modelsDir, File(modelsDir, descriptor.localFileName))

    fun hasMandatoryModels(modelsDir: File): Boolean {
        val hasLines = isUsableModelFile(File(modelsDir, LINES_FILE))
        val hasFp16 = isUsableModelFile(File(modelsDir, FP16_FILE))
        val hasInt8 = isUsableModelFile(File(modelsDir, INT8_FILE))
        return hasLines && (hasFp16 || hasInt8)
    }

    fun isModelInstalled(modelsDir: File, descriptor: ModelDescriptor): Boolean =
        isUsableModelFile(resolveModelFile(modelsDir, descriptor))

    private fun validateDescriptor(descriptor: ModelDescriptor) {
        val name = descriptor.localFileName
        require(name.isNotBlank() && !name.contains('/') && !name.contains('\\') && !name.contains("..")) {
            "Unsafe model localFileName: $name"
        }
        require(descriptor.sizeBytes > 0L) { "Model sizeBytes must be positive: ${descriptor.id}" }
        require(FileHasher.isValidSha256Hex(descriptor.sha256)) { "Invalid SHA-256 digest: ${descriptor.id}" }
    }

    private fun isUsableModelFile(file: File): Boolean = file.isFile && file.length() > 0L
}
