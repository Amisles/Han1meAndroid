package app.amisles.hanime.data.translation

import app.amisles.hanime.data.asr.CueText
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

internal object SubtitleSidecar {

    private const val SUFFIX = ".zh.srt"
    private const val TEMP_SUFFIX = ".tmp"
    private const val MIN_DURATION_MS = 700L

    fun fileFor(video: File): File =
        File(video.parentFile, video.nameWithoutExtension + SUFFIX)

    fun findFor(video: File): File? =
        fileFor(video).takeIf { it.isFile && it.length() > 0L }

    fun write(target: File, cues: List<CueText>) {
        val temp = File(target.parentFile, target.name + TEMP_SUFFIX)
        try {
            temp.bufferedWriter(Charsets.UTF_8).use { writer ->
                var index = 0
                var previousEnd = 0L
                for (cue in cues) {
                    val text = cue.text.trim()
                    if (text.isEmpty()) continue
                    val start = maxOf(cue.startMs, previousEnd)
                    if (cue.endMs <= start) continue
                    val end = maxOf(cue.endMs, start + MIN_DURATION_MS)
                    index++
                    writer.write(index.toString())
                    writer.write("\n")
                    writer.write(formatTimestamp(start))
                    writer.write(" --> ")
                    writer.write(formatTimestamp(end))
                    writer.write("\n")
                    writer.write(text)
                    writer.write("\n\n")
                    previousEnd = end
                }
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private fun formatTimestamp(ms: Long): String {
        val total = ms.coerceAtLeast(0L)
        return String.format(
            Locale.US,
            "%02d:%02d:%02d,%03d",
            total / 3_600_000L,
            total / 60_000L % 60L,
            total / 1_000L % 60L,
            total % 1_000L
        )
    }
}
