package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.StartTranslationResult
import app.amisles.hanime.domain.model.TranslationRequest
import app.amisles.hanime.domain.model.VideoTranslationJob
import kotlinx.coroutines.flow.StateFlow

/**
 * 已下载视频的字幕翻译：音轨 → 识别 → 逐句翻译 → 烧录进画面并导出新文件。
 *
 * 只接受本地文件：翻译是长任务，直链边下边算既不可续也吃流量。
 */
interface VideoTranslationRepository {

    /** 以 videoId 为键的任务快照，界面据此在下载卡片上展示进度。 */
    val jobs: StateFlow<Map<String, VideoTranslationJob>>

    fun start(request: TranslationRequest): StartTranslationResult

    fun cancel(videoId: String)
}
