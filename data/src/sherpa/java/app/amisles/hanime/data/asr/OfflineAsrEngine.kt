package app.amisles.hanime.data.asr

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.core.common.util.BrowserUserAgent
import app.amisles.hanime.data.BuildConfig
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
 * 听译：解音轨 → 流式 VAD 切句 → 逐句识别，边解边识别，句级结果直接可当字幕行。
 *
 * 全程串行：模型常驻内存要几百 MB，并发跑两条会把中端机打爆。
 * `maxSeconds > 0` 时只处理开头这么多秒并把 16kHz PCM 导成 WAV（调试用）；
 * 0 表示整条音轨且不落 WAV，避免整集音频在下载目录里留几十 MB。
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

        val limitMs = if (maxSeconds > 0) maxSeconds * 1000L else Long.MAX_VALUE
        log(
            "开始听译：" + describe(source) + "｜标题=" + title + "｜" +
                if (maxSeconds > 0) "上限=" + maxSeconds + "s（导出 WAV）" else "整条音轨"
        )
        val startedAt = SystemClock.elapsedRealtime()

        val vad = SherpaVadSegmenter(models.sileroVad().absolutePath)
        val recognizer = SenseVoiceRecognizer(
            modelPath = models.senseVoiceModel().absolutePath,
            tokensPath = models.senseVoiceTokens().absolutePath
        )
        val segments = ArrayList<AsrSegment>()
        val recorded = if (maxSeconds > 0) FloatSamplesBuilder(maxSeconds * SAMPLE_RATE) else null
        val window = FloatArray(SherpaVadSegmenter.WINDOW_SIZE)
        var windowFill = 0
        var totalSamples = 0L
        var segmentIndex = 0

        fun drainSegments() {
            vad.takeSegments().forEach { chunk ->
                segmentIndex++
                val endMs = chunk.startMs + chunk.samples.size * 1000L / SAMPLE_RATE
                val recognized = runCatching { recognizer.recognize(chunk.samples) }
                    .getOrElse { error ->
                        log("#" + segmentIndex + " 识别失败：" + (error.message ?: error.javaClass.simpleName))
                        RecognizedText("", "")
                    }
                segments += AsrSegment(chunk.startMs, endMs, recognized.text, recognized.lang)
                log(
                    String.format(
                        Locale.US,
                        "#%02d %s-%s (%.2fs) %s %s",
                        segmentIndex,
                        clockText(chunk.startMs),
                        clockText(endMs),
                        (endMs - chunk.startMs) / 1000f,
                        recognized.lang.ifBlank { "-" },
                        recognized.text
                    )
                )
            }
        }

        try {
            AudioTrackPcmExtractor().extract(source, requestHeaders(), limitMs) { chunk ->
                totalSamples += chunk.size
                recorded?.append(chunk)
                var offset = 0
                while (offset < chunk.size) {
                    val take = minOf(window.size - windowFill, chunk.size - offset)
                    chunk.copyInto(window, windowFill, offset, offset + take)
                    windowFill += take
                    offset += take
                    if (windowFill == window.size) {
                        vad.accept(window)
                        windowFill = 0
                        drainSegments()
                    }
                }
            }
            // 尾巴不足一窗时补零：silero 只接受整窗输入
            if (windowFill > 0) {
                window.fill(0f, windowFill)
                vad.accept(window)
                drainSegments()
            }
            vad.flush()
            drainSegments()
        } catch (error: Exception) {
            log("解码失败：" + (error.message ?: error.javaClass.simpleName))
            return AsrOutcome(ok = false, message = error.message ?: "解码失败")
        } finally {
            runCatching { vad.close() }
            runCatching { recognizer.close() }
        }

        val durationMs = totalSamples * 1000L / SAMPLE_RATE
        log("识别完成：" + segments.size + " 段，" + secondsText(durationMs))

        val wavLocation = recorded?.let { samples ->
            WavFileWriter(context).write(samples.toArray(), SAMPLE_RATE, title)
        }.orEmpty()
        if (wavLocation.isNotEmpty()) {
            log("WAV 已保存：" + wavLocation + "（" + sizeText(totalSamples) + "）")
        }

        log("完成：共 " + segments.size + " 段，耗时 " + ((SystemClock.elapsedRealtime() - startedAt) / 1000) + "s")
        return AsrOutcome(
            ok = true,
            wavLocation = wavLocation,
            audioDurationMs = durationMs,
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

    private fun sizeText(sampleCount: Long): String =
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

private class FloatSamplesBuilder(initialCapacity: Int) {
    private var data = FloatArray(initialCapacity.coerceAtLeast(SAMPLE_RATE))
    private var size = 0

    fun append(chunk: FloatArray) {
        ensure(size + chunk.size)
        chunk.copyInto(data, size)
        size += chunk.size
    }

    private fun ensure(capacity: Int) {
        if (capacity <= data.size) return
        data = data.copyOf(maxOf(capacity, data.size * 2))
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
