package app.amisles.hanime.data.asr

/** 一个 CTC token：原始 BPE 片段与它在音频里的时间。 */
internal data class RecognizedToken(
    val piece: String,
    val startMs: Long,
    val endMs: Long
)

/** 一句字幕：时间相对整条音轨。 */
internal data class CueText(val startMs: Long, val endMs: Long, val text: String)

/**
 * 把逐 token 的识别结果合成整句。
 *
 * 没有独立的 VAD 模型：句末标点和词间空白就是句子边界。停顿阈值定得太小会把一句话切成
 * 三五字的碎片，碎片再被最短长度丢掉——看起来就是「好几句话没识别出来」。
 *
 * 长度与时长上限先在词首找机会断开：从句中切开会把一个词劈成两行，翻译模型拿到半边词只能
 * 乱译；实在等不到词首就按硬上限切，否则一句独白会顶满整块字幕带而被截断。
 */
internal object CueSegmenter {

    /**
     * @param core 只保留中点落在该区间的句子，区间与 [offsetMs] 同坐标系（相对窗口起点）；
     *   缺省保留全部。
     */
    fun cues(tokens: List<RecognizedToken>, offsetMs: Long, core: LongRange? = null): List<CueText> {
        val result = ArrayList<CueText>()
        val builder = StringBuilder()
        var cueStart = -1L
        var cueEnd = -1L
        var closed = false

        fun flush() {
            val text = detokenize(builder.toString())
            if (text.length >= MIN_TEXT_LENGTH && cueEnd > cueStart) {
                if (core == null || (cueStart + cueEnd) / 2 in core) {
                    result += CueText(cueStart + offsetMs, cueEnd + offsetMs, text)
                }
            }
            builder.setLength(0)
            cueStart = -1L
            cueEnd = -1L
            closed = false
        }

        for (token in tokens) {
            val piece = token.piece
            if (piece.isEmpty()) continue
            if (cueStart >= 0L) {
                val gap = token.startMs - cueEnd
                val span = token.endMs - cueStart
                val wordStart = piece.startsWith(SPACE_PIECE)
                val tooLong = span > MAX_CUE_MS || builder.length >= MAX_TEXT_LENGTH
                val tooLongHard = span > MAX_CUE_MS * 2 || builder.length >= MAX_TEXT_LENGTH * 2
                if (gap > MAX_GAP_MS || closed || tooLongHard || (wordStart && tooLong)) flush()
            }
            if (cueStart < 0L) cueStart = token.startMs
            builder.append(piece)
            cueEnd = token.endMs
            if (piece in SENTENCE_END) closed = true
        }
        flush()
        return result
    }

    /**
     * 接续追加，把与上一句时间上大面积重叠的两份识别结果合成一句。
     *
     * 相邻窗口对同一段语音的分句边界未必一致，同一句话会各出一份，其中一份常是被窗口边缘
     * 截断的半句：留字数多的那份，否则字幕会缺半句。
     */
    fun append(target: MutableList<CueText>, incoming: List<CueText>) {
        for (cue in incoming) {
            val previous = target.lastOrNull()
            if (previous == null || !overlaps(previous, cue)) {
                target += cue
                continue
            }
            if (cue.text.length > previous.text.length) {
                target[target.size - 1] = CueText(
                    minOf(previous.startMs, cue.startMs),
                    maxOf(previous.endMs, cue.endMs),
                    cue.text
                )
            }
        }
    }

    private fun overlaps(first: CueText, second: CueText): Boolean {
        val shared = minOf(first.endMs, second.endMs) - maxOf(first.startMs, second.startMs)
        val shorter = minOf(first.endMs - first.startMs, second.endMs - second.startMs)
        return shared > 0L && shared * 2 > shorter
    }

    /** BPE 片段用 ▁ 表示词首空格，拼回整句后统一还原。 */
    fun detokenize(pieces: String): String = pieces.replace(SPACE_PIECE, ' ').trim()

    private const val SPACE_PIECE = '\u2581'

    private val SENTENCE_END = setOf("。", "?", "!", "？", "！")

    private const val MAX_GAP_MS = 500L
    private const val MAX_CUE_MS = 6_500L
    private const val MAX_TEXT_LENGTH = 28
    private const val MIN_TEXT_LENGTH = 2
}
