package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.SubtitleModelState
import kotlinx.coroutines.flow.StateFlow

/**
 * 字幕翻译模型的分发：从模型仓库下载运行时文件，按清单里的字节数与 SHA-256 校验。
 *
 * 不复用 [TranslationRepository]：那是实时翻译的模型槽位，体积、来源与消费方都不同；
 * 也不并入 [DownloadRepository]：那套队列面向用户下载的视频，带并发门控与前台服务通知，
 * 而模型是随应用版本固定的单份资源。
 */
interface SubtitleModelRepository {

    val state: StateFlow<SubtitleModelState>

    fun download()

    /** 只停当前任务，已下好的分片保留，下次 [download] 接着下。 */
    fun cancel()

    fun delete()
}
