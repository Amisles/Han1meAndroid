package app.amisles.hanime.domain.model

/** 听译的音频来源：已下载到本机的视频文件，或站点给出的 mp4 直链。 */
sealed interface AsrAudioSource {
    data class LocalFile(val path: String) : AsrAudioSource
    data class RemoteUrl(val url: String) : AsrAudioSource
}

/** VAD 切出的一段语音及其识别文本；时间相对音频起点。 */
data class AsrSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val lang: String = ""
)

/** 一次听译的产出：WAV 落点、总时长与按句切好的识别结果。 */
data class AsrOutcome(
    val ok: Boolean,
    val message: String = "",
    val wavLocation: String = "",
    val audioDurationMs: Long = 0L,
    val segments: List<AsrSegment> = emptyList()
)
