package app.amisles.hanime.data.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.domain.repository.SubtitleTranslator
import java.nio.LongBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 用 ONNX Runtime 跑 JimakuMT（MarianMT 70M）做日译中。
 *
 * 编码器一次前向，解码器逐 token 自回归、每次重喂完整前缀：导出的解码器不带 KV cache，
 * 换来的是整条链路只有两个 session、Kotlin 侧不需要维护缓存形状。实测桌面 CPU
 * int8 单句 20–45 ms，手机随之放大数倍，仍在字幕节奏内。
 */
@Singleton
class OnnxMarianTranslator @Inject constructor(
    private val models: TranslationModelLocator
) : SubtitleTranslator {

    private val mutex = Mutex()
    private var runtime: Runtime? = null

    private class Runtime(
        val environment: OrtEnvironment,
        val encoder: OrtSession,
        val decoder: OrtSession,
        val tokenizer: SentencePieceUnigram
    )

    override fun missingModelFiles(): List<String> = models.missing()

    override suspend fun translate(text: String): String? = withContext(Dispatchers.Default) {
        mutex.withLock {
            val runtime = ensureRuntime() ?: return@withLock null
            runCatching { greedyTranslate(runtime, text) }.getOrElse { error ->
                AppLogger.log(TAG, "翻译失败：" + (error.message ?: error.javaClass.simpleName))
                null
            }
        }
    }

    private fun ensureRuntime(): Runtime? {
        runtime?.let { return it }
        val missing = models.missing()
        if (missing.isNotEmpty()) {
            AppLogger.log(TAG, "翻译模型缺失：" + missing.joinToString())
            return null
        }
        return runCatching {
            val environment = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(TRANSLATE_THREADS)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            Runtime(
                environment = environment,
                encoder = environment.createSession(models.encoder().absolutePath, options),
                decoder = environment.createSession(models.decoder().absolutePath, options),
                tokenizer = SentencePieceUnigram.load(models.pieces())
            )
        }.onFailure { error ->
            AppLogger.log(TAG, "翻译模型加载失败：" + (error.message ?: error.javaClass.simpleName))
        }.getOrNull()?.also { runtime = it }
    }

    private fun greedyTranslate(runtime: Runtime, text: String): String? {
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
            val offset = (generated.size - 1) * VOCAB_SIZE
            var bestId = 0
            var bestScore = Float.NEGATIVE_INFINITY
            for (token in 0 until VOCAB_SIZE) {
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

        /** 模型导出的词表与特殊 token 固定，改模型时同步改这里。 */
        const val VOCAB_SIZE = 32001
        const val DECODER_START = 32000L
        const val EOS_ID = 0L
        const val PAD_ID = 32000L
        const val MAX_DECODE_STEPS = 64
        const val TRANSLATE_THREADS = 2
    }
}
