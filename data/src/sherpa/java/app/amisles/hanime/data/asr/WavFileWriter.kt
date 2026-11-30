package app.amisles.hanime.data.asr

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class WavFileWriter(private val context: Context) {

    /** 写到公共下载目录的 Hanime/asr 下（MediaStore，无需存储权限）；失败退到应用专属目录。 */
    fun write(samples: FloatArray, sampleRate: Int, titleHint: String): String {
        val name = fileNameOf(titleHint)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "audio/x-wav")
            put(MediaStore.Downloads.RELATIVE_PATH, RELATIVE_DIR)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return writeToAppDir(samples, sampleRate, name)
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                writeWav(samples, sampleRate, out)
            } != null
        }.getOrDefault(false)
        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return writeToAppDir(samples, sampleRate, name)
        }
        runCatching {
            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                null,
                null
            )
        }
        return RELATIVE_DIR + "/" + name
    }

    private fun writeToAppDir(samples: FloatArray, sampleRate: Int, name: String): String {
        val dir = context.getExternalFilesDir("asr") ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val file = java.io.File(dir, name)
        return runCatching {
            file.outputStream().use { writeWav(samples, sampleRate, it) }
            file.absolutePath
        }.getOrDefault("")
    }

    private fun writeWav(samples: FloatArray, sampleRate: Int, out: java.io.OutputStream) {
        val dataBytes = samples.size * 2
        out.write(headerOf(dataBytes, sampleRate))
        val chunk = ByteArray(dataBytes.coerceAtMost(CHUNK_BYTES))
        var index = 0
        while (index < samples.size) {
            var bytes = 0
            while (bytes < chunk.size && index < samples.size) {
                val value = (samples[index].coerceIn(-1f, 1f) * 32767f).toInt()
                chunk[bytes++] = (value and 0xFF).toByte()
                chunk[bytes++] = ((value shr 8) and 0xFF).toByte()
                index++
            }
            out.write(chunk, 0, bytes)
        }
        out.flush()
    }

    private fun headerOf(dataBytes: Int, sampleRate: Int): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        ascii("RIFF").copyInto(header, 0)
        writeInt(header, 4, 36 + dataBytes)
        ascii("WAVE").copyInto(header, 8)
        ascii("fmt ").copyInto(header, 12)
        writeInt(header, 16, 16)
        writeShort(header, 20, 1)
        writeShort(header, 22, 1)
        writeInt(header, 24, sampleRate)
        writeInt(header, 28, sampleRate * 2)
        writeShort(header, 32, 2)
        writeShort(header, 34, 16)
        ascii("data").copyInto(header, 36)
        writeInt(header, 40, dataBytes)
        return header
    }

    private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

    private fun writeInt(header: ByteArray, offset: Int, value: Int) {
        header[offset] = (value and 0xFF).toByte()
        header[offset + 1] = ((value shr 8) and 0xFF).toByte()
        header[offset + 2] = ((value shr 16) and 0xFF).toByte()
        header[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShort(header: ByteArray, offset: Int, value: Int) {
        header[offset] = (value and 0xFF).toByte()
        header[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun fileNameOf(titleHint: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = titleHint.map { ch ->
            if (ch in FILE_NAME_UNSAFE || ch.isWhitespace()) '_' else ch
        }.joinToString("")
            .trim('_', ' ', '.')
            .take(MAX_TITLE_LENGTH)
            .ifEmpty { "asr" }
        return "asr_" + safeTitle + "_" + stamp + ".wav"
    }

    private companion object {
        const val RELATIVE_DIR = "Download/Hanime/asr"
        const val HEADER_BYTES = 44
        const val CHUNK_BYTES = 64 * 1024
        const val MAX_TITLE_LENGTH = 40
        const val FILE_NAME_UNSAFE = "\\/:*?\"<>|"
    }
}
