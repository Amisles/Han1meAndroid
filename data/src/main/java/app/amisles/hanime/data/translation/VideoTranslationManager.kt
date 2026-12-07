package app.amisles.hanime.data.translation

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.Log
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.data.BuildConfig
import app.amisles.hanime.data.asr.CueSegmenter
import app.amisles.hanime.data.asr.CueText
import app.amisles.hanime.data.asr.SlidingWindow
import app.amisles.hanime.data.asr.ZipformerCtcRecognizer
import app.amisles.hanime.data.modelpack.ModelCatalog
import app.amisles.hanime.data.modelpack.ModelFileRole
import app.amisles.hanime.data.modelpack.ModelPack
import app.amisles.hanime.data.modelpack.ModelStore
import app.amisles.hanime.data.mt.MarianOnnxTranslator
import app.amisles.hanime.domain.model.ModelEngine
import app.amisles.hanime.domain.model.StartTranslationResult
import app.amisles.hanime.domain.model.TranslationError
import app.amisles.hanime.domain.model.TranslationRequest
import app.amisles.hanime.domain.model.TranslationStage
import app.amisles.hanime.domain.model.TranslationStatus
import app.amisles.hanime.domain.model.VideoTranslationJob
import app.amisles.hanime.domain.repository.VideoTranslationRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 整片翻译的编排：解音轨 → 逐窗识别 → 逐句翻译 → 烧录导出。
 *
 * 全程串行：识别模型近 200MB、翻译模型近 110MB，两条流水线并行会把中端机打爆；
 * 排队中的任务在界面上仍是 QUEUED，用户能看到「已排队」而不是无响应。
 */
@Singleton
internal class VideoTranslationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ModelStore,
    private val translator: MarianOnnxTranslator
) : VideoTranslationRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()

    private val _jobs = MutableStateFlow<Map<String, VideoTranslationJob>>(emptyMap())
    override val jobs: StateFlow<Map<String, VideoTranslationJob>> = _jobs.asStateFlow()

    private val coroutines = HashMap<String, Job>()

    @Synchronized
    override fun start(request: TranslationRequest): StartTranslationResult {
        val asrPack = ModelCatalog.byId(request.asrModelId) ?: return StartTranslationResult.MODELS_UNAVAILABLE
        val translationPack = ModelCatalog.byId(request.translationModelId)
            ?: return StartTranslationResult.MODELS_UNAVAILABLE
        if (!store.installed(asrPack) || !store.installed(translationPack)) {
            return StartTranslationResult.MODELS_UNAVAILABLE
        }
        val source = File(request.sourcePath)
        if (!source.isFile) return StartTranslationResult.SOURCE_UNAVAILABLE
        if (_jobs.value[request.videoId]?.isActive == true) return StartTranslationResult.ALREADY_RUNNING

        publish(
            VideoTranslationJob(
                videoId = request.videoId,
                title = request.title,
                status = TranslationStatus.QUEUED,
                stage = TranslationStage.PREPARING
            )
        )
        coroutines[request.videoId] = scope.launch { run(request, asrPack, translationPack, source) }
        return StartTranslationResult.STARTED
    }

    @Synchronized
    override fun cancel(videoId: String) {
        coroutines.remove(videoId)?.cancel()
        update(videoId) {
            it.copy(status = TranslationStatus.CANCELLED, error = null)
        }
    }

    private suspend fun run(
        request: TranslationRequest,
        asrPack: ModelPack,
        translationPack: ModelPack,
        source: File
    ) {
        val videoId = request.videoId
        try {
            gate.withLock {
                val output = outputFileFor(source)
                val durationMs = probeDurationMs(source)
                update(videoId) {
                    it.copy(
                        status = TranslationStatus.RUNNING,
                        stage = TranslationStage.RECOGNIZING,
                        progress = 0f,
                        outputPath = output.absolutePath
                    )
                }
                trace("开始识别：" + source.name + "，时长 " + durationMs + "ms")
                val cues = recognize(source, asrPack, durationMs) { fraction ->
                    update(videoId) {
                        it.copy(
                            status = TranslationStatus.RUNNING,
                            stage = TranslationStage.RECOGNIZING,
                            progress = fraction * STAGE_RECOGNIZE
                        )
                    }
                }
                if (cues.isEmpty()) throw PipelineFailure(TranslationError.NO_SPEECH)
                trace("识别完成：" + cues.size + " 句，时长 " + durationMs + "ms")

                update(videoId) {
                    it.copy(stage = TranslationStage.TRANSLATING, progress = STAGE_RECOGNIZE)
                }
                val translated = translate(cues, translationPack) { fraction ->
                    update(videoId) {
                        it.copy(
                            stage = TranslationStage.TRANSLATING,
                            progress = STAGE_RECOGNIZE + fraction * (STAGE_TRANSLATE - STAGE_RECOGNIZE)
                        )
                    }
                }
                if (translated.isEmpty()) throw PipelineFailure(TranslationError.NO_SPEECH)
                trace("翻译完成：" + translated.size + " 句，首句=" + translated.first().text)

                update(videoId) {
                    it.copy(stage = TranslationStage.BURNING, progress = STAGE_TRANSLATE)
                }
                trace("开始烧录：" + output.name)
                SubtitleBurner().burn(source, output, translated) { fraction ->
                    update(videoId) {
                        it.copy(
                            stage = TranslationStage.BURNING,
                            progress = STAGE_TRANSLATE + fraction * (1f - STAGE_TRANSLATE)
                        )
                    }
                }

                update(videoId) {
                    it.copy(
                        status = TranslationStatus.COMPLETED,
                        stage = TranslationStage.BURNING,
                        progress = 1f,
                        outputPath = output.absolutePath,
                        error = null
                    )
                }
                trace("烧录完成：" + output.absolutePath)
                AppLogger.i(TAG, "翻译完成：" + videoId + " → " + output.absolutePath)
            }
        } catch (e: CancellationException) {
            update(videoId) { it.copy(status = TranslationStatus.CANCELLED) }
            throw e
        } catch (e: PipelineFailure) {
            logFailure(videoId, "流程中止", e)
            update(videoId) { it.copy(status = TranslationStatus.FAILED, error = e.error) }
        } catch (e: AudioFailure) {
            val error = if (e.reason == AudioFailure.Reason.NO_AUDIO) {
                TranslationError.NO_AUDIO
            } else {
                TranslationError.FAILED
            }
            logFailure(videoId, "音轨处理失败", e)
            update(videoId) { it.copy(status = TranslationStatus.FAILED, error = error) }
        } catch (e: BurnFailure) {
            val error = when (e.reason) {
                BurnFailure.Reason.NO_AUDIO -> TranslationError.NO_AUDIO
                BurnFailure.Reason.UNSUPPORTED_VIDEO -> TranslationError.UNSUPPORTED_VIDEO
                BurnFailure.Reason.ENCODE_FAILED -> TranslationError.FAILED
            }
            logFailure(videoId, "烧录失败", e)
            update(videoId) { it.copy(status = TranslationStatus.FAILED, error = error) }
        } catch (e: Exception) {
            logFailure(videoId, "翻译异常", e)
            update(videoId) { it.copy(status = TranslationStatus.FAILED, error = TranslationError.FAILED) }
        } finally {
            translator.release()
            synchronized(this) { coroutines.remove(videoId) }
        }
    }

    /** 按引擎选择识别实现；新增引擎时在这里补一个分支和对应的内部类，其余流程不变。 */
    private fun recognize(
        source: File,
        pack: ModelPack,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ): List<CueText> = when (pack.model.engine) {
        ModelEngine.LITERT_ZIPFORMER_CTC -> recognizeZipformer(source, pack, durationMs, onProgress)
        else -> throw PipelineFailure(TranslationError.FAILED)
    }

    private fun recognizeZipformer(
        source: File,
        pack: ModelPack,
        durationMs: Long,
        onProgress: (Float) -> Unit
    ): List<CueText> {
        val modelId = pack.model.id
        val recognizer = ZipformerCtcRecognizer(
            modelFile = store.file(modelId, pack.file(ModelFileRole.WEIGHTS)),
            vocabFile = store.file(modelId, pack.file(ModelFileRole.VOCAB))
        )
        val cues = ArrayList<CueText>()
        val window = FloatArray(SlidingWindow.WINDOW_SAMPLES)
        var fill = 0
        var windowStartMs = 0L
        var first = true
        try {
            var windowIndex = 0
            fun drain(last: Boolean) {
                val audio = if (fill == window.size) window else window.copyOf(fill)
                val tokens = recognizer.recognize(audio)
                val core = SlidingWindow.core(first, last)
                val kept = CueSegmenter.cues(tokens, windowStartMs, core)
                CueSegmenter.append(cues, kept)
                trace(
                    "第 " + (++windowIndex) + " 窗 @" + windowStartMs + "ms：" + tokens.size + " token，" +
                        "采用 " + kept.size + " 句，累计 " + cues.size + " 句"
                )
                if (!last) {
                    window.copyInto(window, 0, SlidingWindow.HOP_SAMPLES)
                    fill = SlidingWindow.RETAINED_SAMPLES
                    windowStartMs += SlidingWindow.HOP_MS
                    first = false
                } else {
                    fill = 0
                }
                if (durationMs > 0L) {
                    val covered = if (last) durationMs else windowStartMs
                    onProgress((covered.toFloat() / durationMs).coerceIn(0f, 1f))
                }
            }
            AudioTrackExtractor().extract(source) { chunk ->
                var offset = 0
                while (offset < chunk.size) {
                    val take = minOf(window.size - fill, chunk.size - offset)
                    chunk.copyInto(window, fill, offset, offset + take)
                    fill += take
                    offset += take
                    if (fill == window.size) drain(false)
                }
            }
            if (fill > 0) drain(true)
        } finally {
            recognizer.close()
        }
        return cues
    }

    private suspend fun translate(
        cues: List<CueText>,
        pack: ModelPack,
        onProgress: (Float) -> Unit
    ): List<CueText> = when (pack.model.engine) {
        ModelEngine.ONNX_MARIAN -> translateMarian(cues, pack, onProgress)
        else -> throw PipelineFailure(TranslationError.FAILED)
    }

    private suspend fun translateMarian(
        cues: List<CueText>,
        pack: ModelPack,
        onProgress: (Float) -> Unit
    ): List<CueText> {
        val result = ArrayList<CueText>(cues.size)
        var failed = 0
        cues.forEachIndexed { index, cue ->
            val translated = runCatching { translator.translate(pack, cue.text) }
                .getOrElse { error ->
                    AppLogger.w(TAG, "第 " + (index + 1) + " 句翻译失败：" + (error.message ?: "?"))
                    null
                }
            // 单句翻译失败时留原文而不是留白：观众更可能看懂一句日语，而不是凭空少一行
            if (translated.isNullOrBlank()) {
                failed++
                result += cue
            } else {
                result += CueText(cue.startMs, cue.endMs, translated)
            }
            onProgress((index + 1).toFloat() / cues.size.coerceAtLeast(1))
        }
        if (failed > 0) AppLogger.w(TAG, "有 " + failed + " 句未译出，已保留原文")
        return result
    }

    private fun probeDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** 输出与原片同目录同名加 `_zh` 后缀，落在用户配置的下载目录里；同名已存在时追加序号。 */
    private fun outputFileFor(source: File): File {
        val parent = source.parentFile ?: context.getExternalFilesDir(null) ?: context.filesDir
        val base = source.nameWithoutExtension
        var candidate = File(parent, base + OUTPUT_SUFFIX + OUTPUT_EXTENSION)
        var index = 2
        while (candidate.exists()) {
            candidate = File(parent, base + OUTPUT_SUFFIX + " (" + index + ")" + OUTPUT_EXTENSION)
            index++
        }
        return candidate
    }

    private fun publish(job: VideoTranslationJob) {
        _jobs.value = _jobs.value + (job.videoId to job)
    }

    @Synchronized
    private fun update(videoId: String, transform: (VideoTranslationJob) -> VideoTranslationJob) {
        val current = _jobs.value[videoId] ?: return
        _jobs.value = _jobs.value + (videoId to transform(current))
    }

    /** 阶段轨迹只进 logcat：真机排查时才能回答「卡在哪一步」。 */
    private fun trace(message: String) {
        if (BuildConfig.DEBUG) Log.i(TAG, message)
    }

    /** 失败详情既进应用日志也进 logcat：真机上排查只能靠后者。 */
    private fun logFailure(videoId: String, message: String, error: Throwable) {
        AppLogger.w(TAG, message + "：" + videoId + " " + (error.message ?: error.javaClass.simpleName))
        if (BuildConfig.DEBUG) Log.w(TAG, message + " " + videoId, error)
    }

    private class PipelineFailure(val error: TranslationError) : Exception(error.name)

    private companion object {
        const val TAG = "Translate"

        const val OUTPUT_SUFFIX = "_zh"
        const val OUTPUT_EXTENSION = ".mp4"

        const val STAGE_RECOGNIZE = 0.40f
        const val STAGE_TRANSLATE = 0.60f
    }
}
