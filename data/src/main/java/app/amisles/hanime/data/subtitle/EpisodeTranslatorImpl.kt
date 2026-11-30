package app.amisles.hanime.data.subtitle

import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.domain.model.AsrAudioSource
import app.amisles.hanime.domain.model.EpisodeTranslationResult
import app.amisles.hanime.domain.model.SubtitleCue
import app.amisles.hanime.domain.repository.AsrRepository
import app.amisles.hanime.domain.repository.EpisodeTranslator
import app.amisles.hanime.domain.repository.SubtitleRepository
import app.amisles.hanime.domain.repository.SubtitleTranslator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 整片听译的编排：识别整条音轨 → 逐句翻译 → 覆盖式落库。
 *
 * 逐句翻译而不是整段拼一起：模型按单句训练，拼长段既超上下文又会让时间轴对不齐。
 */
@Singleton
class EpisodeTranslatorImpl @Inject constructor(
    private val asr: AsrRepository,
    private val translator: SubtitleTranslator,
    private val subtitles: SubtitleRepository
) : EpisodeTranslator {

    override fun missingModelFiles(): List<String> =
        asr.missingModelFiles() + translator.missingModelFiles()

    override suspend fun translateEpisode(
        source: AsrAudioSource,
        videoId: String,
        title: String,
        onProgress: (done: Int, total: Int) -> Unit
    ): EpisodeTranslationResult = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext EpisodeTranslationResult(false, message = "缺少视频标识")
        val missingTranslation = translator.missingModelFiles()
        if (missingTranslation.isNotEmpty()) {
            AppLogger.log(TAG, "翻译模型缺失，跳过：" + missingTranslation.joinToString())
            return@withContext EpisodeTranslationResult(false, message = "翻译模型缺失")
        }

        if (source is AsrAudioSource.RemoteUrl) {
            AppLogger.log(TAG, "整片听译用直链边下边解，流量与耗时都按整集计；建议先下载该视频")
        }
        val outcome = asr.transcribe(source, title, maxSeconds = 0)
        if (!outcome.ok) return@withContext EpisodeTranslationResult(false, message = outcome.message)
        if (outcome.segments.isEmpty()) {
            return@withContext EpisodeTranslationResult(false, message = "没有识别出语句")
        }

        val cues = ArrayList<SubtitleCue>(outcome.segments.size)
        outcome.segments.forEachIndexed { index, segment ->
            val translated = runCatching { translator.translate(segment.text) }
                .getOrElse { error ->
                    AppLogger.log(
                        TAG,
                        "第 " + (index + 1) + " 句翻译失败：" + (error.message ?: error.javaClass.simpleName)
                    )
                    null
                }
                .orEmpty()
            if (translated.isNotBlank()) {
                cues += SubtitleCue(
                    videoId = videoId,
                    startMs = segment.startMs,
                    endMs = segment.endMs,
                    sourceText = segment.text,
                    translatedText = translated
                )
            }
            onProgress(index + 1, outcome.segments.size)
        }
        if (cues.isEmpty()) return@withContext EpisodeTranslationResult(false, message = "没有可用的字幕")

        subtitles.replaceCues(videoId, cues)
        AppLogger.log(TAG, "字幕落库：videoId=" + videoId + "，" + cues.size + " 句")
        EpisodeTranslationResult(ok = true, cueCount = cues.size)
    }

    private companion object {
        const val TAG = "SUB"
    }
}
