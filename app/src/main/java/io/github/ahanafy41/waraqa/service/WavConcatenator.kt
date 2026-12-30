package io.github.ahanafy41.waraqa.service

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class WavFormatInfo(
    val audioFormat: Int,
    val channels: Int,
    val sampleRate: Int,
    val byteRate: Int,
    val blockAlign: Int,
    val bitsPerSample: Int,
)

data class ParsedWav(
    val format: WavFormatInfo,
    val dataOffset: Long,
    val dataSize: Int,
)

object WavConcatenator {
    private const val HEADER_SIZE = 44
    private const val COPY_BUFFER_SIZE = 16 * 1024

    fun parseWavHeader(file: File): ParsedWav {
        RandomAccessFile(file, "r").use { raf ->
            require(raf.length() >= HEADER_SIZE) { "ملف WAV تالف أو أقصر من الترويسة القياسية." }
            val riff = readTag(raf)
            raf.skipBytes(4)
            val wave = readTag(raf)
            require(riff == "RIFF" && wave == "WAVE") { "ترويسة ملف WAV غير صالحة." }
            return scanChunks(raf)
        }
    }

    fun concatenate(inputFiles: List<File>, outputFile: File): Long {
        require(inputFiles.isNotEmpty()) { "قائمة ملفات الصوت فارغة." }
        val parsedList = inputFiles.map { it to parseWavHeader(it) }
        val baseFmt = parsedList.first().second.format
        val totalDataBytes = parsedList.sumOf { (_, parsed) ->
            require(isCompatible(baseFmt, parsed.format)) { "تنسيق ملفات الصوت غير متطابق." }
            parsed.dataSize.toLong()
        }
        require(totalDataBytes <= Int.MAX_VALUE - HEADER_SIZE) { "حجم الملف الصوتي يتجاوز حد WAV القياسي." }
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { out ->
            out.write(buildStandardHeader(baseFmt, totalDataBytes.toInt()))
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            for ((file, parsed) in parsedList) {
                copyPcmPayload(file, parsed.dataOffset, parsed.dataSize, buffer, out)
            }
        }
        return outputFile.length()
    }

    private fun scanChunks(raf: RandomAccessFile): ParsedWav {
        var fmt: WavFormatInfo? = null
        while (raf.filePointer + 8 <= raf.length()) {
            val chunkId = readTag(raf)
            val chunkSize = readIntLE(raf)
            val payloadPos = raf.filePointer
            if (chunkId == "fmt ") {
                fmt = readFmtChunk(raf, chunkSize)
            } else if (chunkId == "data" && fmt != null) {
                val boundedSize = minOf(chunkSize.toLong(), raf.length() - payloadPos).toInt().coerceAtLeast(0)
                return ParsedWav(fmt, payloadPos, boundedSize)
            }
            val nextPos = payloadPos + chunkSize + (chunkSize and 1)
            if (nextPos > raf.length() || chunkSize < 0) break
            raf.seek(nextPos)
        }
        throw IllegalArgumentException("لم يتم العثور على بيانات الصوت (data chunk) داخل ملف WAV.")
    }

    private fun readFmtChunk(raf: RandomAccessFile, size: Int): WavFormatInfo {
        val bytes = ByteArray(size.coerceAtLeast(16))
        raf.readFully(bytes, 0, 16)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return WavFormatInfo(
            audioFormat = buf.short.toInt() and 0xFFFF,
            channels = buf.short.toInt() and 0xFFFF,
            sampleRate = buf.int,
            byteRate = buf.int,
            blockAlign = buf.short.toInt() and 0xFFFF,
            bitsPerSample = buf.short.toInt() and 0xFFFF,
        )
    }

    private fun buildStandardHeader(fmt: WavFormatInfo, dataSize: Int): ByteArray {
        val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(fmt.audioFormat.toShort())
        buf.putShort(fmt.channels.toShort())
        buf.putInt(fmt.sampleRate)
        buf.putInt(fmt.byteRate)
        buf.putShort(fmt.blockAlign.toShort())
        buf.putShort(fmt.bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        return buf.array()
    }

    private fun copyPcmPayload(file: File, offset: Long, size: Int, buffer: ByteArray, out: FileOutputStream) {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            var remaining = size
            while (remaining > 0) {
                val read = raf.read(buffer, 0, minOf(buffer.size, remaining))
                if (read <= 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
        }
    }

    private fun isCompatible(a: WavFormatInfo, b: WavFormatInfo): Boolean =
        a.sampleRate == b.sampleRate && a.channels == b.channels && a.bitsPerSample == b.bitsPerSample

    private fun readTag(raf: RandomAccessFile): String {
        val b = ByteArray(4)
        raf.readFully(b)
        return String(b, Charsets.US_ASCII)
    }

    private fun readIntLE(raf: RandomAccessFile): Int {
        val b = ByteArray(4)
        raf.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
    }
}
