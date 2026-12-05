package app.amisles.hanime.data.asr

/**
 * Zipformer 的卷积降采样几何：把采样数换算成 CTC 帧数。
 *
 * 单独成对象是为了能在 JVM 单测里验证——帧数算错时错的是掩码长度，
 * 模型会直接拒绝推理，真机上很难看出差在哪一帧。
 */
internal object ZipformerFrames {

    /** 16 kHz 下的帧率是 50 Hz，一帧 320 采样。 */
    const val SAMPLES_PER_FRAME = 320

    /** 依次是 (kernel, stride)；与导出模型的卷积栈一致。 */
    val CONV_STACKS: Array<IntArray> = arrayOf(
        intArrayOf(10, 5),
        intArrayOf(3, 2),
        intArrayOf(3, 2),
        intArrayOf(3, 2),
        intArrayOf(3, 2),
        intArrayOf(2, 2),
        intArrayOf(2, 2)
    )

    /** 给定采样数，返回卷积栈输出（有效）帧数。 */
    fun validFrames(samples: Int): Int {
        var length = samples
        for (stack in CONV_STACKS) length = (length - stack[0]) / stack[1] + 1
        return length.coerceAtLeast(0)
    }

    /** 掩码按 [step] 抽稀后的长度；799 帧抽 2 是 400 而不是 399。 */
    fun maskLength(frames: Int, step: Int): Int = (frames + step - 1) / step

    /** 由抽稀后的长度反推抽稀步长。 */
    fun maskStep(frames: Int, maskLength: Int): Int = (frames + maskLength - 1) / maskLength
}
