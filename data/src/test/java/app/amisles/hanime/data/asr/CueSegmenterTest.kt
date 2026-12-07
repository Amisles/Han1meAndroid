package app.amisles.hanime.data.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CueSegmenterTest {

    private fun token(piece: String, startMs: Long, endMs: Long = startMs + 100L) =
        RecognizedToken(piece, startMs, endMs)

    @Test
    fun `joins tokens without a long pause into one cue`() {
        val cues = CueSegmenter.cues(
            listOf(token("\u2581こん", 0), token("にちは", 120, 400), token("。", 420, 520)),
            0L
        )
        assertEquals(1, cues.size)
        assertEquals("こんにちは。", cues[0].text)
        assertEquals(0L, cues[0].startMs)
        assertEquals(520L, cues[0].endMs)
    }

    @Test
    fun `splits on a pause longer than the gap limit`() {
        val cues = CueSegmenter.cues(
            listOf(token("\u2581はい", 0), token("\u2581いいえ", 1_000)),
            0L
        )
        assertEquals(2, cues.size)
        assertEquals("はい", cues[0].text)
        assertEquals("いいえ", cues[1].text)
    }

    @Test
    fun `keeps a short pause inside one sentence`() {
        val cues = CueSegmenter.cues(
            listOf(token("\u2581あの", 0), token("\u2581人", 450)),
            0L
        )
        assertEquals(1, cues.size)
    }

    @Test
    fun `splits when a cue runs too long at a word boundary`() {
        val tokens = (0 until 30).map { index -> token("\u2581あ", index * 300L) }
        val cues = CueSegmenter.cues(tokens, 0L)
        assertTrue(cues.size > 1)
        assertTrue(cues.all { it.endMs - it.startMs <= 6_500L + 300L })
    }

    @Test
    fun `splits after a sentence-final punctuation`() {
        val cues = CueSegmenter.cues(
            listOf(
                token("\u2581そう", 0),
                token("です", 300, 600),
                token("。", 600, 700),
                token("\u2581はい", 900)
            ),
            0L
        )
        assertEquals(2, cues.size)
        assertEquals("そうです。", cues[0].text)
        assertEquals("はい", cues[1].text)
    }

    @Test
    fun `prefers a word boundary over cutting inside a word`() {
        val tokens = (0 until 22).map { index -> token("あ", index * 300L) } +
            (22 until 40).map { index -> token("\u2581あ", index * 300L) }
        val cues = CueSegmenter.cues(tokens, 0L)
        assertEquals("あ".repeat(22), cues[0].text)
        assertEquals("あ".repeat(40), cues.joinToString("") { it.text }.replace(" ", ""))
    }

    @Test
    fun `cuts at the hard cap even without a word boundary`() {
        val tokens = (0 until 60).map { index -> token("あ", index * 100L) }
        val cues = CueSegmenter.cues(tokens, 0L)
        assertTrue(cues.size > 1)
        assertTrue(cues.all { it.endMs - it.startMs <= 13_000L + 100L })
    }

    @Test
    fun `applies the window offset`() {
        val cues = CueSegmenter.cues(listOf(token("\u2581あ", 100), token("い", 220)), 15_000L)
        assertEquals(15_100L, cues[0].startMs)
    }

    @Test
    fun `drops cues shorter than the minimum length`() {
        val cues = CueSegmenter.cues(listOf(token("ん", 0)), 0L)
        assertTrue(cues.isEmpty())
    }

    @Test
    fun `drops cues whose midpoint falls outside the core range`() {
        val cues = CueSegmenter.cues(
            listOf(token("\u2581あの", 1_000), token("\u2581いいえ", 12_000)),
            0L,
            0L..10_000L
        )
        assertEquals(1, cues.size)
        assertEquals("あの", cues[0].text)
    }

    @Test
    fun `append folds a duplicate into the previous cue`() {
        val target = ArrayList<CueText>()
        CueSegmenter.append(target, listOf(CueText(0, 2_000, "あの")))
        CueSegmenter.append(target, listOf(CueText(200, 1_900, "あの")))
        assertEquals(1, target.size)
        assertEquals(0L, target[0].startMs)
        assertEquals(2_000L, target[0].endMs)
    }

    @Test
    fun `append keeps the longer text of an overlapping pair`() {
        val target = ArrayList<CueText>()
        CueSegmenter.append(target, listOf(CueText(0, 2_000, "あ")))
        CueSegmenter.append(target, listOf(CueText(1_000, 2_400, "あの人は")))
        assertEquals(1, target.size)
        assertEquals("あの人は", target[0].text)
        assertEquals(0L, target[0].startMs)
        assertEquals(2_400L, target[0].endMs)
    }

    @Test
    fun `append keeps a cue that merely touches the previous one`() {
        val target = ArrayList<CueText>()
        CueSegmenter.append(target, listOf(CueText(0, 1_000, "あ")))
        CueSegmenter.append(target, listOf(CueText(1_000, 2_000, "い")))
        assertEquals(2, target.size)
    }

    @Test
    fun `detokenize turns the space marker into a space`() {
        assertEquals("ある 日", CueSegmenter.detokenize("\u2581ある\u2581日"))
    }
}
