package app.amisles.hanime.data.asr

import android.util.Log
import java.io.Closeable
import java.io.File
import org.json.JSONObject
import org.tensorflow.lite.Interpreter

/**
 * 日语 Zipformer CTC（LiteRT）识别一张 16 秒窗口。
 *
 * 图里自带 1D 卷积前端，输入是原始波形而不是声学特征：调用方只需保证 16 kHz 单声道，
 * 不必实现 fbank。窗口固定 256000 采样，长度不足补零，真实音频两侧各留 0.5 秒静音，
 * 与导出时的约定一致；掩码按卷积栈的真实帧数给出，否则补零区会被当成语音解码出幻觉。
 */
internal class ZipformerCtcRecognizer(
    modelFile: File,
    vocabFile: File
) : Closeable {

    private val interpreter = Interpreter(modelFile, Interpreter.Options().setNumThreads(THREADS))

    private val pieces: Array<String?> = loadPieces(vocabFile)

    private val waveform = Array(1) { FloatArray(WINDOW_SAMPLES) }
    private val mask799 = Array(1) { FloatArray(FRAMES) }
    private val mask400 = Array(1) { FloatArray(FRAMES / 2) }
    private val mask200 = Array(1) { FloatArray(FRAMES / 4) }
    private val mask100 = Array(1) { FloatArray(FRAMES / 8) }
    private val logits = Array(1) { Array(FRAMES) { FloatArray(VOCAB_SIZE) } }

    private val waveformIndex: Int
    private val maskIndexes: IntArray

    init {
        val slots = HashMap<Int, Int>()
        for (index in 0 until interpreter.inputTensorCount) {
            val shape = interpreter.getInputTensor(index).shape()
            if (shape.size == 2) slots[shape[1]] = index
        }
        waveformIndex = requireNotNull(slots[WINDOW_SAMPLES]) { "模型缺少波形输入" }
        maskIndexes = intArrayOf(
            requireNotNull(slots[FRAMES]) { "模型缺少 799 帧掩码输入" },
            requireNotNull(slots[FRAMES / 2]) { "模型缺少 400 帧掩码输入" },
            requireNotNull(slots[FRAMES / 4]) { "模型缺少 200 帧掩码输入" },
            requireNotNull(slots[FRAMES / 8]) { "模型缺少 100 帧掩码输入" }
        )
    }

    /**
     * @param samples 16 kHz 单声道，最多 [MAX_AUDIO_SAMPLES] 个采样；更长的部分会被截断。
     */
    fun recognize(samples: FloatArray): List<RecognizedToken> {
        val length = minOf(samples.size, MAX_AUDIO_SAMPLES)
        val buffer = waveform[0]
        buffer.fill(0f)
        samples.copyInto(buffer, LEAD_SAMPLES, 0, length)
        val realSamples = length + 2 * LEAD_SAMPLES
        val validFrames = minOf(validFrames(realSamples), FRAMES)
        fillMasks(validFrames)

        val inputs = arrayOfNulls<Any>(interpreter.inputTensorCount)
        inputs[waveformIndex] = waveform
        inputs[maskIndexes[0]] = mask799
        inputs[maskIndexes[1]] = mask400
        inputs[maskIndexes[2]] = mask200
        inputs[maskIndexes[3]] = mask100
        interpreter.runForMultipleInputsOutputs(inputs, mapOf(0 to logits))

        return decode(validFrames)
    }

    private fun fillMasks(validFrames: Int) {
        val full = mask799[0]
        for (frame in 0 until FRAMES) full[frame] = if (frame < validFrames) 0f else MASK_PAD
        subSample(full, mask400[0], 2)
        subSample(full, mask200[0], 4)
        subSample(full, mask100[0], 8)
    }

    private fun subSample(source: FloatArray, target: FloatArray, step: Int) {
        for (index in target.indices) target[index] = source[index * step]
    }

    private fun validFrames(samples: Int): Int {
        var length = samples
        for (stack in CONV_STACKS) length = (length - stack[0]) / stack[1] + 1
        return length
    }

    private fun decode(validFrames: Int): List<RecognizedToken> {
        val tokens = ArrayList<RecognizedToken>(validFrames / 2)
        var previous = -1
        for (frame in 0 until validFrames) {
            val row = logits[0][frame]
            var best = 0
            var bestScore = row[0]
            for (index in 1 until VOCAB_SIZE) {
                if (row[index] > bestScore) {
                    bestScore = row[index]
                    best = index
                }
            }
            if (best != previous && best != BLANK_ID) {
                val startMs = frame * FRAME_MS - LEAD_MS
                if (startMs >= 0) {
                    tokens += RecognizedToken(pieces.getOrNull(best).orEmpty(), startMs, startMs + FRAME_MS)
                }
            }
            previous = best
        }
        return tokens
    }

    override fun close() {
        runCatching { interpreter.close() }
    }

    private fun loadPieces(file: File): Array<String?> {
        val root = JSONObject(file.readText())
        val maxId = root.keys().asSequence().maxOf { root.getInt(it) }
        val result = arrayOfNulls<String>(maxId + 1)
        for (key in root.keys()) {
            val id = root.getInt(key)
            if (id in result.indices) result[id] = key
        }
        return result
    }

    private companion object {
        const val TAG = "ZipformerAsr"

        const val SAMPLE_RATE = 16_000
        const val WINDOW_SAMPLES = 256_000
        const val LEAD_SAMPLES = 8_000
        const val MAX_AUDIO_SAMPLES = WINDOW_SAMPLES - 2 * LEAD_SAMPLES
        const val FRAMES = 799
        const val VOCAB_SIZE = 3004
        const val BLANK_ID = 0
        const val FRAME_MS = 20L
        const val LEAD_MS = LEAD_SAMPLES * 1000L / SAMPLE_RATE
        const val MASK_PAD = -1000f
        const val THREADS = 4

        val CONV_STACKS = arrayOf(
            intArrayOf(10, 5),
            intArrayOf(3, 2),
            intArrayOf(3, 2),
            intArrayOf(3, 2),
            intArrayOf(3, 2),
            intArrayOf(2, 2),
            intArrayOf(2, 2)
        )
    }
}
