package app.amisles.hanime.data.asr

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.amisles.hanime.data.BuildConfig
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.core.common.util.BrowserUserAgent
import app.amisles.hanime.domain.model.AsrAudioSource
import app.amisles.hanime.domain.model.AsrOutcome
import app.amisles.hanime.domain.model.AsrSegment
import app.amisles.hanime.domain.remote.VideoAntiHotlink
import app.amisles.hanime.domain.repository.AsrRepository
import app.amisles.hanime.domain.repository.SiteSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 听译流水线的调试实现：解音轨 → 写 WAV → VAD 切句 → SenseVoice 逐段识别 → 打日志。
 *
 * 全流程串行：模型常驻内存要几百 MB，并发跑两条会把中端机直接打爆。
 * WAV 落在公共下载目录，方便用人耳核对分句是否贴合台词。
 */
@Singleton
class OfflineAsrEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: AsrModelLocator,
    private val settings: SiteSettings
) : AsrRepository {

    private val mutex = Mutex()

    override fun missingModelFiles(): List<String> = models.missing()

    override suspend fun transcribe(
        source: AsrAudioSource,
        title: String,
        maxSeconds: Int
    ): AsrOutcome = withContext(Dispatchers.IO) {
        mutex.withLock { runPipeline(source, title, maxSeconds) }
    }

    private fun runPipeline(source: AsrAudioSource, title: String, maxSeconds: Int): AsrOutcome {
        val missing = models.missing()
        if (missing.isNotEmpty()) {
            log("模型缺失，请放到 " + models.root().absolutePath + "（sensevoice/model.int8.onnx、sensevoice/tokens.txt、silero_vad.onnx）")
            missing.forEach { log("缺少：" + it) }
            return AsrOutcome(ok = false, message = "模型缺失")
        }

        val startedAt = SystemClock.elapsedRealtime()
        log("开始听译：" + describe(source) + "｜标题=" + title + "｜上限=" + maxSeconds + "s")

        val pcm = runCatching {
            AudioTrackPcmExtractor().extract(source, maxSeconds * 1000L, requestHeaders())
        }.getOrElse { error ->
            log("解码失败：" + (error.message ?: error.javaClass.simpleName))
            return AsrOutcome(ok = false, message = error.message ?: "解码失败")
        }
        log(
            "解码完成：" + pcm.sourceSampleRate + "Hz " + pcm.sourceChannels + "ch → 16000Hz 单声道，" +
                secondsText(pcm.durationMs) + if (pcm.truncated) "（已按上限截断）" else ""
        )

        val wavLocation = WavFileWriter(context).write(pcm.samples, SAMPLE_RATE, title)
        log("WAV 已保存：" + wavLocation + "（" + sizeText(pcm.samples.size) + "）")

        val chunks = SherpaVadSegmenter(models.sileroVad().absolutePath).use { it.split(pcm.samples) }
        log("VAD 切出 " + chunks.size + " 段")

        val segments = ArrayList<AsrSegment>(chunks.size)
        SenseVoiceRecognizer(
            modelPath = models.senseVoiceModel().absolutePath,
            tokensPath = models.senseVoiceTokens().absolutePath
        ).use { recognizer ->
            chunks.forEachIndexed { index, chunk ->
                val endMs = chunk.startMs + chunk.samples.size * 1000L / SAMPLE_RATE
                val recognized = runCatching { recognizer.recognize(chunk.samples) }.getOrElse { error ->
                    log("#" + (index + 1) + " 识别失败：" + (error.message ?: error.javaClass.simpleName))
                    RecognizedText("", "")
                }
                segments += AsrSegment(chunk.startMs, endMs, recognized.text, recognized.lang)
                log(
                    String.format(
                        Locale.US,
                        "#%02d %s-%s (%.2fs) %s %s",
                        index + 1,
                        clockText(chunk.startMs),
                        clockText(endMs),
                        (endMs - chunk.startMs) / 1000f,
                        recognized.lang.ifBlank { "-" },
                        recognized.text
                    )
                )
            }
        }

        val elapsedSeconds = (SystemClock.elapsedRealtime() - startedAt) / 1000
        log("完成：共 " + segments.size + " 段，耗时 " + elapsedSeconds + "s")
        return AsrOutcome(
            ok = true,
            wavLocation = wavLocation,
            audioDurationMs = pcm.durationMs,
            segments = segments
        )
    }

    private fun requestHeaders(): Map<String, String> = mapOf(
        "User-Agent" to BrowserUserAgent.VALUE,
        "Referer" to VideoAntiHotlink.refererOf(settings.baseUrl)
    )

    private fun describe(source: AsrAudioSource): String = when (source) {
        is AsrAudioSource.LocalFile -> "本地文件 " + source.path
        is AsrAudioSource.RemoteUrl -> "直链 " + source.url.substringBefore('?')
    }

    private fun secondsText(durationMs: Long): String =
        String.format(Locale.US, "%.1fs", durationMs / 1000f)

    private fun sizeText(sampleCount: Int): String =
        String.format(Locale.US, "%.1f MB", sampleCount * 2 / 1024f / 1024f)

    private fun clockText(positionMs: Long): String {
        val totalSeconds = positionMs / 1000
        return String.format(
            Locale.US,
            "%02d:%02d.%03d",
            totalSeconds / 60,
            totalSeconds % 60,
            positionMs % 1000
        )
    }

    private fun log(message: String) {
        AppLogger.log(TAG, message)
        if (BuildConfig.DEBUG) Log.i(TAG, message)
    }

    private companion object {
        const val TAG = "ASR"
    }
}
