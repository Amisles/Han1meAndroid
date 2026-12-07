package app.amisles.hanime.data.asr

/**
 * 重叠滑窗的几何：15 秒窗口、12 秒步长，每句只由「中点落在本窗核心区」的那一窗负责。
 *
 * 窗口两端认不准：结尾会把正在说的话切在半句上，被截断的词又会让整句连坐消失。所以相邻
 * 窗口重叠 3 秒，每窗只认领中点落在核心区的句子——各窗核心区首尾相接，既不重复也不漏。
 * 把步长改回整窗长度，接缝处就会重新丢句。
 */
internal object SlidingWindow {

    const val SAMPLE_RATE = 16_000

    const val WINDOW_SAMPLES = 15 * SAMPLE_RATE

    /** 两侧各留 1.5 秒给模型上下文，这段的识别结果不认领。 */
    const val TRIM_SAMPLES = SAMPLE_RATE * 3 / 2

    const val HOP_SAMPLES = WINDOW_SAMPLES - 2 * TRIM_SAMPLES

    const val HOP_MS = HOP_SAMPLES.toLong() * 1000 / SAMPLE_RATE

    const val TRIM_MS = TRIM_SAMPLES.toLong() * 1000 / SAMPLE_RATE

    /** 滑到下一窗后仍留在缓冲区开头的那段采样数。 */
    const val RETAINED_SAMPLES = WINDOW_SAMPLES - HOP_SAMPLES

    /** 本窗口负责的句子中点区间，相对窗口起点；首窗不裁开头，末窗不裁结尾。 */
    fun core(first: Boolean, last: Boolean): LongRange {
        val from = if (first) 0L else TRIM_MS
        val to = if (last) Long.MAX_VALUE else TRIM_MS + HOP_MS - 1
        return from..to
    }
}
