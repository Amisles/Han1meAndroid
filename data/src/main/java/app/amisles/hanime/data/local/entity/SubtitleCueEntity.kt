package app.amisles.hanime.data.local.entity

import androidx.room.Entity
import app.amisles.hanime.domain.model.SubtitleCue

/** 字幕表：主键带上 videoId，同一段视频的一条字幕只可能有一份。 */
@Entity(tableName = "subtitle_cues", primaryKeys = ["videoId", "startMs"])
data class SubtitleCueEntity(
    val videoId: String,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val translatedText: String
)

fun SubtitleCueEntity.toDomain(): SubtitleCue = SubtitleCue(
    videoId = videoId,
    startMs = startMs,
    endMs = endMs,
    sourceText = sourceText,
    translatedText = translatedText
)

fun SubtitleCue.toEntity(): SubtitleCueEntity = SubtitleCueEntity(
    videoId = videoId,
    startMs = startMs,
    endMs = endMs,
    sourceText = sourceText,
    translatedText = translatedText
)
