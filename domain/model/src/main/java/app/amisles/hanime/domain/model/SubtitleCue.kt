package app.amisles.hanime.domain.model

/** 一条字幕：时间轴相对视频起点，[sourceText] 是听译原文，[translatedText] 是目标语言。 */
data class SubtitleCue(
    val videoId: String,
    val startMs: Long,
    val endMs: Long,
    val sourceText: String,
    val translatedText: String
)

/** 整片听译的结果：成功时给出落库的句数与耗时。 */
data class EpisodeTranslationResult(
    val ok: Boolean,
    val cueCount: Int = 0,
    val message: String = ""
)
