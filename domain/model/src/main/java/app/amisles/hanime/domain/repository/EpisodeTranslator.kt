package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.AsrAudioSource
import app.amisles.hanime.domain.model.EpisodeTranslationResult

/**
 * 整片听译：音轨 → 分句识别 → 逐句翻译 → 落库。
 *
 * 首次观看要等几分钟，之后直接读 [SubtitleRepository] 的缓存；这是「伪实时」的前提。
 */
interface EpisodeTranslator {

    /** 听译或翻译模型缺失时返回缺失文件的绝对路径。 */
    fun missingModelFiles(): List<String>

    /**
     * @param onProgress 已译句数 / 总句数；总数为 0 表示还没切出句子。
     */
    suspend fun translateEpisode(
        source: AsrAudioSource,
        videoId: String,
        title: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): EpisodeTranslationResult
}
