package app.amisles.hanime.data.mt

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.data.modelpack.ModelFileRole
import app.amisles.hanime.data.modelpack.ModelPack
import app.amisles.hanime.data.modelpack.ModelStore
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * MarianMT（JimakuMT ja→zh 70M）的 ONNX 推理：编码器一次前向，解码器逐 token 贪心。
 *
 * 导出的解码器不带 KV cache，每步重喂完整前缀：换来整条链路只有两个 session、
 * 不必维护缓存形状；单句仍是几十毫秒量级，够用。
 *
 * 同一时刻只保留一个模型在内存：换模型时释放上一份，避免 100MB 级权重常驻叠加。
 */
@Singleton
internal class MarianOnnxTranslator @Inject constructor(
    private val store: ModelStore
) {

    private val mutex = Mutex()
    private var loadedId: String? = null
    private var runtime: Runtime? = null

    private class Runtime(
        val environment: OrtEnvironment,
        val encoder: OrtSession,
        val decoder: OrtSession,
        val tokenizer: SentencePieceUnigram
    ) {
        fun close() {
            runCatching { encoder.close() }
            runCatching { decoder.close() }
        }
    }

    suspend fun translate(pack: ModelPack, text: String): String? = withContext(Dispatchers.Default) {
        mutex.withLock {
            val source = text.trim()
            if (source.isEmpty()) return@withLock null
            val runtime = ensureRuntime(pack) ?: return@withLock null
            runCatching { greedy(runtime, source) }.getOrElse { error ->
                AppLogger.w(TAG, "翻译失败：" + (error.message ?: error.javaClass.simpleName))
                null
            }
        }
    }

    fun release() {
        val current = runtime ?: return
        runtime = null
        loadedId = null
        runCatching { current.close() }
    }

    private fun ensureRuntime(pack: ModelPack): Runtime? {
        if (loadedId == pack.model.id) runtime?.let { return it }
        release()
        return runCatching {
            val environment = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(THREADS)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val modelId = pack.model.id
            Runtime(
                environment = environment,
                encoder = environment.createSession(
                    store.file(modelId, pack.file(ModelFileRole.ENCODER)).absolutePath,
                    options
                ),
                decoder = environment.createSession(
                    store.file(modelId, pack.file(ModelFileRole.DECODER)).absolutePath,
                    options
                ),
                tokenizer = SentencePieceUnigram.load(
                    store.file(modelId, pack.file(ModelFileRole.SENTENCE_PIECE))
                )
            )
        }.onFailure { error ->
            AppLogger.w(TAG, "翻译模型加载失败：" + (error.message ?: error.javaClass.simpleName))
        }.getOrNull()?.also {
            runtime = it
            loadedId = pack.model.id
        }
    }

    private fun greedy(runtime: Runtime, text: String): String? {
        val tokens = runtime.tokenizer.encode(text)
        if (tokens.isEmpty()) return null
        // Marian 的源端以 </s> 结尾；缺这一位时贪心解码会退化成重复短语。
        val sourceIds = tokens + EOS_ID.toInt()
        val environment = runtime.environment
        val inputIds = OnnxTensor.createTensor(
            environment,
            LongBuffer.wrap(LongArray(sourceIds.size) { sourceIds[it].toLong() }),
            longArrayOf(1, sourceIds.size.toLong())
        )
        val attentionMask = OnnxTensor.createTensor(
            environment,
            LongBuffer.wrap(LongArray(sourceIds.size) { 1L }),
            longArrayOf(1, sourceIds.size.toLong())
        )
        var encoderOutput: OrtSession.Result? = null
        try {
            encoderOutput = runtime.encoder.run(
                mapOf("input_ids" to inputIds, "attention_mask" to attentionMask)
            )
            val hidden = encoderOutput.get(0) as OnnxTensor
            val generated = ArrayList<Long>(MAX_DECODE_STEPS)
            generated += DECODER_START
            while (generated.size < MAX_DECODE_STEPS) {
                val next = decodeStep(runtime, hidden, attentionMask, generated)
                if (next == EOS_ID || next == PAD_ID) break
                generated += next
            }
            if (generated.size <= 1) return null
            val translated = runtime.tokenizer.decode(generated.drop(1).map { it.toInt() }.toIntArray())
            return translated.ifBlank { null }
        } finally {
            encoderOutput?.close()
            inputIds.close()
            attentionMask.close()
        }
    }

    private fun decodeStep(
        runtime: Runtime,
        encoderHidden: OnnxTensor,
        attentionMask: OnnxTensor,
        generated: List<Long>
    ): Long {
        val environment = runtime.environment
        val decoderInput = OnnxTensor.createTensor(
            environment,
            LongBuffer.wrap(LongArray(generated.size) { generated[it] }),
            longArrayOf(1, generated.size.toLong())
        )
        val result = try {
            runtime.decoder.run(
                mapOf(
                    "encoder_attention_mask" to attentionMask,
                    "input_ids" to decoderInput,
                    "encoder_hidden_states" to encoderHidden
                )
            )
        } finally {
            decoderInput.close()
        }
        return result.use {
            val logits = (it.get(0) as OnnxTensor).floatBuffer
            // 词表大小由 logits 反推：换同结构的模型不必改这里
            val vocabSize = logits.limit() / generated.size
            val offset = (generated.size - 1) * vocabSize
            var bestId = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (token in 0 until vocabSize) {
                val score = logits.get(offset + token)
                if (score > bestScore) {
                    bestScore = score
                    bestId = token
                }
            }
            bestId.toLong()
        }
    }

    private companion object {
        const val TAG = "MT"

        const val DECODER_START = 32000L
        const val EOS_ID = 0L
        const val PAD_ID = 32000L
        const val MAX_DECODE_STEPS = 64
        const val THREADS = 2
    }
}
