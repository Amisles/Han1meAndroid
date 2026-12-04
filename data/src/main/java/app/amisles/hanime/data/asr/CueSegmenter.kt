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
 * 没有独立的 VAD 模型：词间空白本身就是句子边界，停顿超过 [MAX_GAP_MS] 或单句超过
 * 长度 / 时长上限就断开——多出来的规则是为了让一句中文不会在屏幕上停留过久。
 */
internal object CueSegmenter {

    fun cues(tokens: List<RecognizedToken>, offsetMs: Long): List<CueText> {
        val result = ArrayList<CueText>()
        val builder = StringBuilder()
        var cueStart = -1L
        var cueEnd = -1L

        fun flush() {
            val text = detokenize(builder.toString())
            if (text.length >= MIN_TEXT_LENGTH && cueEnd > cueStart) {
                result += CueText(cueStart + offsetMs, cueEnd + offsetMs, text)
            }
            builder.setLength(0)
            cueStart = -1L
            cueEnd = -1L
        }

        for (token in tokens) {
            val piece = token.piece
            if (piece.isEmpty()) continue
            if (cueStart >= 0L) {
                val gap = token.startMs - cueEnd
                val span = token.endMs - cueStart
                if (gap > MAX_GAP_MS || span > MAX_CUE_MS || builder.length >= MAX_TEXT_LENGTH) flush()
            }
            if (cueStart < 0L) cueStart = token.startMs
            builder.append(piece)
            cueEnd = token.endMs
        }
        flush()
        return result
    }

    /** BPE 片段用 ▁ 表示词首空格，拼回整句后统一还原。 */
    fun detokenize(pieces: String): String = pieces.replace(SPACE_PIECE, ' ').trim()

    private const val SPACE_PIECE = '\u2581'
    private const val MAX_GAP_MS = 400L
    private const val MAX_CUE_MS = 6_500L
    private const val MAX_TEXT_LENGTH = 28
    private const val MIN_TEXT_LENGTH = 2
}
