package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.StartTranslationResult
import app.amisles.hanime.domain.model.TranslationRequest
import app.amisles.hanime.domain.model.VideoTranslationJob
import kotlinx.coroutines.flow.StateFlow

/**
 * 已下载视频的字幕翻译：音轨 → 识别 → 逐句翻译 → 写出与视频同目录的译文字幕文件。
 *
 * 只接受本地文件：翻译是长任务，直链边下边算既不可续也吃流量。
 */
interface VideoTranslationRepository {

    /** 以 videoId 为键的任务快照，界面据此在下载卡片上展示进度。 */
    val jobs: StateFlow<Map<String, VideoTranslationJob>>

    fun start(request: TranslationRequest): StartTranslationResult

    fun cancel(videoId: String)

    /** 该视频已生成的字幕文件路径；没有字幕或字幕为空时返回 null。 */
    fun subtitlePathFor(videoPath: String): String?

    /** 这批视频里已经有译文字幕的路径集合，供下载页区分「已翻译」。 */
    suspend fun translatedPaths(videoPaths: Collection<String>): Set<String>
}
