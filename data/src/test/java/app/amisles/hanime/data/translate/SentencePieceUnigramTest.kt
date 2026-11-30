package app.amisles.hanime.data.translate

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分词器的逻辑自检：用一份合成词表复现 normalization / Viterbi / 字节兜底三条路径。
 * 真实词表 1.6MB 不入库，端上效果由「听译测试」的日志核对。
 */
class SentencePieceUnigramTest {

    private fun tokenizer(vararg pieces: Pair<String, Double>): SentencePieceUnigram {
        val array = JSONArray()
        pieces.forEach { (piece, score) ->
            array.put(JSONObject().put("p", piece).put("s", score).put("t", 1))
        }
        return SentencePieceUnigram.fromJson(
            JSONObject()
                .put("addDummyPrefix", true)
                .put("removeExtraWhitespaces", true)
                .put("escapeWhitespaces", true)
                .put("unkId", 1)
                .put("pieces", array)
                .toString()
        )
    }

    @Test
    fun `longer piece wins when its score is higher`() {
        val sp = tokenizer(
            "▁" to 0.0,
            "h" to 0.0,
            "e" to 0.0,
            "l" to 0.0,
            "o" to 0.0,
            "▁hello" to 1.0
        )
        assertEquals(listOf(5), sp.encode("hello").toList())
    }

    @Test
    fun `spaces are collapsed escaped and prefixed`() {
        val sp = tokenizer(
            "▁a" to -1.0,
            "▁b" to -1.0
        )
        assertEquals(listOf(0, 1), sp.encode("   a    b   ").toList())
    }

    @Test
    fun `unknown character falls back to utf8 bytes`() {
        val sp = tokenizer(
            "▁" to -1.0,
            "<0xE3>" to 0.0,
            "<0x81>" to 0.0,
            "<0x82>" to 0.0
        )
        assertEquals(listOf(0, 1, 2, 3), sp.encode("あ").toList())
    }

    @Test
    fun `decoding joins pieces and restores spaces`() {
        val sp = tokenizer(
            "▁hello" to -1.0,
            "▁world" to -1.0
        )
        assertEquals("hello world", sp.decode(intArrayOf(0, 1)))
    }

    @Test
    fun `blank input yields no tokens`() {
        val sp = tokenizer("▁" to -1.0)
        assertTrue(sp.encode("   ").isEmpty())
    }
}
