package app.amisles.hanime.data.asr

import java.io.Closeable
import java.io.File
import org.json.JSONObject
import org.tensorflow.lite.Interpreter

/**
 * 日语 Zipformer CTC（LiteRT）识别一张 16 秒窗口。
 *
 * 图里自带 1D 卷积前端，输入是原始波形而不是声学特征：调用方只需保证 16 kHz 单声道，
 * 不必实现 fbank。窗口固定 256000 采样，长度不足补零，真实音频两侧各留 0.5 秒静音，
 * 与导出时的约定一致；四个掩码按卷积栈的真实帧数给出，否则补零区会被当成语音解码出幻觉。
 *
 * 所有张量尺寸都从模型本身读：掩码长度按 [ZipformerFrames.maskLength] 向上取整，
 * 用 799 / 2 这类整数除法会得到 399，模型会直接拒绝推理。
 */
internal class ZipformerCtcRecognizer(
    modelFile: File,
    vocabFile: File
) : Closeable {

    private val interpreter = Interpreter(modelFile, Interpreter.Options().setNumThreads(THREADS))

    private val pieces: Array<String?> = loadPieces(vocabFile)

    private val windowSamples: Int
    private val waveform: Array<FloatArray>
    private val waveformIndex: Int
    private val maskIndexes: IntArray
    private val masks: Array<Array<FloatArray>>
    private val logits: Array<Array<FloatArray>>
    private val outputFrames: Int
    private val vocabSize: Int

    init {
        val rank2 = (0 until interpreter.inputTensorCount).mapNotNull { index ->
            val shape = interpreter.getInputTensor(index).shape()
            if (shape.size == 2 && shape[1] > 0) shape[1] to index else null
        }.sortedByDescending { it.first }
        require(rank2.size >= MASK_COUNT + 1) { "模型输入不匹配：需要 1 个波形 + " + MASK_COUNT + " 个掩码" }

        waveformIndex = rank2.first().second
        windowSamples = rank2.first().first
        waveform = Array(1) { FloatArray(windowSamples) }

        val maskSpecs = rank2.drop(1).take(MASK_COUNT)
        maskIndexes = IntArray(MASK_COUNT) { maskSpecs[it].second }
        masks = Array(MASK_COUNT) { mask -> Array(1) { FloatArray(maskSpecs[mask].first) } }

        val outputShape = interpreter.getOutputTensor(0).shape()
        outputFrames = if (outputShape.size >= 2) outputShape[1] else DEFAULT_FRAMES
        vocabSize = if (outputShape.size >= 3) outputShape[2] else DEFAULT_VOCAB
        logits = Array(1) { Array(outputFrames) { FloatArray(vocabSize) } }
    }

    /**
     * @param samples 16 kHz 单声道，最多「窗口 - 两侧静音」个采样；更长会被截断。
     */
    fun recognize(samples: FloatArray): List<RecognizedToken> {
        val capacity = windowSamples - 2 * LEAD_SAMPLES
        val length = minOf(samples.size, capacity)
        val buffer = waveform[0]
        buffer.fill(0f)
        samples.copyInto(buffer, LEAD_SAMPLES, 0, length)
        val validFrames = minOf(
            ZipformerFrames.validFrames(length + 2 * LEAD_SAMPLES),
            outputFrames
        )
        fillMasks(validFrames)

        val inputs = arrayOfNulls<Any>(interpreter.inputTensorCount)
        inputs[waveformIndex] = waveform
        for (mask in 0 until MASK_COUNT) inputs[maskIndexes[mask]] = masks[mask]
        interpreter.runForMultipleInputsOutputs(inputs, mapOf(0 to logits))

        return decode(validFrames)
    }

    private fun fillMasks(validFrames: Int) {
        val full = masks[0][0]
        for (frame in full.indices) full[frame] = if (frame < validFrames) 0f else MASK_PAD
        for (mask in 1 until MASK_COUNT) {
            val target = masks[mask][0]
            val step = ZipformerFrames.maskStep(full.size, target.size)
            for (index in target.indices) {
                target[index] = full[(index * step).coerceAtMost(full.size - 1)]
            }
        }
    }

    /**
     * CTC 贪心折叠。
     *
     * token 的结束时间取「它第一次被别的标签顶掉的那一帧」，而不是开始加一帧：一个长元音
     * 会占掉十几帧，按一帧算会让句子结束得比声音早，还会让 CueSegmenter 把正常语速判成停顿
     * 而断句。
     */
    private fun decode(validFrames: Int): List<RecognizedToken> {
        val tokens = ArrayList<RecognizedToken>(validFrames / 2)
        var previous = -1
        var startMs = -LEAD_MS
        for (frame in 0 until validFrames) {
            val row = logits[0][frame]
            var best = 0
            var bestScore = row[0]
            for (index in 1 until vocabSize) {
                if (row[index] > bestScore) {
                    bestScore = row[index]
                    best = index
                }
            }
            if (best == previous) continue
            val nowMs = frame * FRAME_MS - LEAD_MS
            if (previous > BLANK_ID && startMs >= 0) {
                val piece = pieces.getOrNull(previous).orEmpty()
                if (!isSpecial(piece)) tokens += RecognizedToken(piece, startMs, nowMs)
            }
            startMs = nowMs
            previous = best
        }
        if (previous > BLANK_ID && startMs >= 0) {
            val piece = pieces.getOrNull(previous).orEmpty()
            val endMs = validFrames * FRAME_MS - LEAD_MS
            if (!isSpecial(piece)) tokens += RecognizedToken(piece, startMs, endMs)
        }
        return tokens
    }

    /** 词表里混着 `<blk>`、`<sos/eos>` 这类控制符，直接拼进字幕会露出尖括号。 */
    private fun isSpecial(piece: String): Boolean =
        piece.length >= 3 && piece.startsWith('<') && piece.endsWith('>')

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
        const val MASK_COUNT = 4

        /** 导出约定：真实音频两侧各补 0.5 秒静音。 */
        const val LEAD_SAMPLES = 8_000
        const val SAMPLE_RATE = 16_000
        const val LEAD_MS = LEAD_SAMPLES * 1000L / SAMPLE_RATE

        const val FRAME_MS = 20L
        const val BLANK_ID = 0
        const val MASK_PAD = -1000f
        const val THREADS = 4

        const val DEFAULT_FRAMES = 799
        const val DEFAULT_VOCAB = 3004
    }
}
