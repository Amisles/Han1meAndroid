package app.amisles.hanime.data.translate

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import org.json.JSONObject

/**
 * 在设备上复刻 SentencePiece unigram 分词。
 *
 * 配置取自模型自带的 `source.spm`：identity 规范化 + 加前缀 ▁ + 空格转 ▁ + 去掉多余空格，
 * 不做 NFKC 之类的通用规范化 —— 与训练时保持一致，改这里等于挪动了模型的输入分布。
 */
internal class SentencePieceUnigram private constructor(
    private val pieces: List<String>,
    private val scores: FloatArray,
    private val pieceIds: Map<String, Int>,
    private val unknownId: Int
) {
    private val maxPieceCodePoints: Int = pieces.maxOfOrNull { it.codePointCount(0, it.length) } ?: 1
    private val minScore: Float = scores.minOrNull() ?: 0f
    private val bytePieceIds: IntArray = IntArray(256) { byte ->
        pieceIds[String.format(Locale.US, "<0x%02X>", byte)] ?: unknownId
    }

    fun encode(text: String): IntArray {
        val codePoints = normalize(text)
        if (codePoints.isEmpty()) return IntArray(0)
        val size = codePoints.size
        val best = DoubleArray(size + 1) { Double.NEGATIVE_INFINITY }
        val backLength = IntArray(size + 1)
        val backId = IntArray(size + 1) { UNKNOWN }
        val unknownScore = minScore - 10.0
        best[0] = 0.0
        for (position in 0 until size) {
            if (best[position] == Double.NEGATIVE_INFINITY) continue
            val maxLength = minOf(maxPieceCodePoints, size - position)
            for (length in 1..maxLength) {
                val piece = String(codePoints, position, length)
                val id = pieceIds[piece] ?: continue
                val score = best[position] + scores[id]
                if (score > best[position + length]) {
                    best[position + length] = score
                    backLength[position + length] = length
                    backId[position + length] = id
                }
            }
            if (best[position + 1] < best[position] + unknownScore) {
                best[position + 1] = best[position] + unknownScore
                backLength[position + 1] = 1
                backId[position + 1] = UNKNOWN
            }
        }
        if (best[size] == Double.NEGATIVE_INFINITY) return IntArray(0)

        val chunks = ArrayList<List<Int>>()
        var position = size
        while (position > 0) {
            val length = backLength[position]
            val id = backId[position]
            position -= length
            chunks += if (id == UNKNOWN) {
                byteFallback(codePoints[position])
            } else {
                listOf(id)
            }
        }
        val ids = ArrayList<Int>(size)
        for (index in chunks.indices.reversed()) ids += chunks[index]
        return ids.toIntArray()
    }

    fun decode(ids: IntArray): String {
        val text = StringBuilder()
        val pendingBytes = ByteArrayOutputStream()
        fun flushBytes() {
            if (pendingBytes.size() == 0) return
            text.append(pendingBytes.toByteArray().toString(Charsets.UTF_8))
            pendingBytes.reset()
        }
        for (id in ids) {
            val piece = pieces.getOrNull(id) ?: continue
            when {
                piece == EOS || piece == UNKNOWN_PIECE || piece == BOS || piece == PAD -> Unit
                piece.startsWith("<0x") && piece.endsWith(">") && piece.length == 6 ->
                    pendingBytes.write(piece.substring(3, 5).toInt(16))
                else -> {
                    flushBytes()
                    text.append(piece)
                }
            }
        }
        flushBytes()
        return text.toString().replace('\u2581', ' ').trim()
    }

    private fun normalize(text: String): IntArray {
        if (text.isEmpty()) return IntArray(0)
        val builder = StringBuilder(text.length + 1)
        var lastWasSpace = true
        for (char in text) {
            if (char == ' ') {
                if (!lastWasSpace) {
                    builder.append(' ')
                    lastWasSpace = true
                }
            } else {
                builder.append(char)
                lastWasSpace = false
            }
        }
        while (builder.isNotEmpty() && builder.last() == ' ') builder.setLength(builder.length - 1)
        if (builder.isEmpty()) return IntArray(0)
        builder.insert(0, '\u2581')
        for (index in builder.indices) if (builder[index] == ' ') builder.setCharAt(index, '\u2581')
        return builder.toString().codePoints().toArray()
    }

    private fun byteFallback(codePoint: Int): List<Int> {
        val bytes = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
        return bytes.map { bytePieceIds[it.toInt() and 0xFF] }
    }

    companion object {
        private const val UNKNOWN = -1
        private const val EOS = "</s>"
        private const val UNKNOWN_PIECE = "<unk>"
        private const val BOS = "<s>"
        private const val PAD = "<pad>"

        fun load(file: File): SentencePieceUnigram = fromJson(file.readText())

        fun fromJson(json: String): SentencePieceUnigram {
            val root = JSONObject(json)
            val array = root.getJSONArray("pieces")
            val pieces = ArrayList<String>(array.length())
            val scores = FloatArray(array.length())
            val ids = HashMap<String, Int>(array.length() * 2)
            for (index in 0 until array.length()) {
                val entry = array.getJSONObject(index)
                val piece = entry.getString("p")
                pieces += piece
                scores[index] = entry.getDouble("s").toFloat()
                ids[piece] = index
            }
            return SentencePieceUnigram(
                pieces = pieces,
                scores = scores,
                pieceIds = ids,
                unknownId = root.optInt("unkId", 1)
            )
        }
    }
}
