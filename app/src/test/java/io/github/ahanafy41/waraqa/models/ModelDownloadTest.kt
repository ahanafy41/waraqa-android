package io.github.ahanafy41.waraqa.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class ModelDownloadTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun rejectsHttpSchemeAndHttpRedirectDowngrade() {
        val partFile = File(sandboxRule.root, "model.part")
        val transfer = HttpRangeTransfer(
            connectionOpener = UrlConnectionOpener { targetUrl ->
                FakeHttpConnection(targetUrl, 302, responseHeaders = mapOf("Location" to "http://insecure.example/model.onnx"))
            },
        )
        assertThrows(SecurityException::class.java) {
            transfer.downloadToPartFile("http://insecure.example/model.onnx", partFile)
        }
        assertThrows(SecurityException::class.java) {
            transfer.downloadToPartFile("https://huggingface.co/model.onnx", partFile)
        }
    }

    @Test
    fun resumesHttp206AndVerifiesFullFileSha256FromByteZero() {
        val partOne = "first-half-".toByteArray()
        val partTwo = "second-half-onnx".toByteArray()
        val fullPayload = partOne + partTwo
        val expectedDigest = FileHasher.sha256Hex(fullPayload)
        val partFile = File(sandboxRule.root, "v1.onnx.part").apply { writeBytes(partOne) }
        val finalFile = File(sandboxRule.root, "v1.onnx")
        var recordedRange: String? = null
        val transfer = HttpRangeTransfer(
            connectionOpener = UrlConnectionOpener { targetUrl ->
                FakeHttpConnection(
                    targetUrl = targetUrl,
                    statusCode = 206,
                    body = partTwo,
                    responseHeaders = mapOf("Content-Range" to "bytes ${partOne.size}-${fullPayload.size - 1}/${fullPayload.size}"),
                    onHeader = { key, value -> if (key == "Range") recordedRange = value },
                )
            },
        )
        val downloaded = transfer.downloadToPartFile("https://huggingface.co/v1.onnx", partFile, fullPayload.size.toLong())
        assertEquals("bytes=${partOne.size}-", recordedRange)
        assertEquals(fullPayload.size.toLong(), downloaded)
        assertTrue(FileHasher.commitVerifiedPart(partFile, finalFile, expectedDigest))
        assertTrue(finalFile.isFile)
        assertFalse(partFile.exists())
        assertEquals(expectedDigest, FileHasher.sha256Hex(finalFile))
    }

    @Test
    fun truncatesPartFileOnHttp200AndDeletesCorruptPartOnHashMismatch() {
        val stalePart = File(sandboxRule.root, "lines.onnx.part").apply { writeBytes("stale-prefix".toByteArray()) }
        val freshBytes = "fresh-complete-body".toByteArray()
        val transfer = HttpRangeTransfer(
            connectionOpener = UrlConnectionOpener { targetUrl -> FakeHttpConnection(targetUrl, 200, freshBytes) },
        )
        val written = transfer.downloadToPartFile("https://huggingface.co/lines.onnx", stalePart)
        assertEquals(freshBytes.size.toLong(), written)
        assertEquals(String(freshBytes), stalePart.readText())

        val finalFile = File(sandboxRule.root, "lines.onnx")
        assertFalse(FileHasher.commitVerifiedPart(stalePart, finalFile, "0".repeat(64)))
        assertFalse(stalePart.exists())
        assertFalse(finalFile.exists())
    }

    @Test
    fun manifestParsesModelsAndChecksMandatoryPresenceAndSpace() {
        val sampleCommit = "a".repeat(40)
        val sampleHash = "b".repeat(64)
        val rawManifest = """
            {"hf_commit":"$sampleCommit",
             "base_url_template":"https://huggingface.co/ieasybooks-org/waraqa/resolve/{commit}/{path}",
             "models":[
               {"id":"v1","roleLabelAr":"قراءة","hfRelativePath":"models/v1.onnx","localFileName":"v1.onnx","sizeBytes":100,"mandatory":true,"sha256":"$sampleHash"},
               {"id":"lines","roleLabelAr":"سطور","hfRelativePath":"book/lines.onnx","localFileName":"lines.onnx","sizeBytes":50,"mandatory":true,"sha256":"$sampleHash"}
             ]}
        """.trimIndent()
        val parsed = ModelManifest.parseJson(rawManifest)
        val expectedUrl = "https://huggingface.co/ieasybooks-org/waraqa/resolve/$sampleCommit/models/v1.onnx"
        assertEquals(expectedUrl, ModelManifest.buildDownloadUrl(parsed, parsed.models.first()))

        val modelsDir = sandboxRule.newFolder("models_v1")
        assertFalse(ModelManifest.hasMandatoryModels(modelsDir))
        File(modelsDir, "lines.onnx").writeBytes(byteArrayOf(1, 2, 3))
        assertFalse(ModelManifest.hasMandatoryModels(modelsDir))
        File(modelsDir, "v1-int8.onnx").writeBytes(byteArrayOf(4, 5, 6))
        assertTrue(ModelManifest.hasMandatoryModels(modelsDir))
        assertTrue(FileHasher.hasEnoughSpace(200_000_000L, FileHasher.requiredDownloadBytes(50_000_000L)))
        assertFalse(FileHasher.hasEnoughSpace(100_000_000L, FileHasher.requiredDownloadBytes(50_000_000L)))
    }

    private class FakeHttpConnection(
        targetUrl: String,
        private val statusCode: Int,
        private val body: ByteArray = ByteArray(0),
        private val responseHeaders: Map<String, String> = emptyMap(),
        private val onHeader: (String, String) -> Unit = { _, _ -> },
    ) : HttpURLConnection(URL(targetUrl)) {
        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null && value != null) onHeader(key, value)
        }
        override fun getResponseCode(): Int = statusCode
        override fun getHeaderField(name: String?): String? = responseHeaders[name]
        override fun getContentLengthLong(): Long = body.size.toLong()
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
    }
}
