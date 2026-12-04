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
    fun `splits when a cue runs too long`() {
        val tokens = (0 until 30).map { index -> token("あ", index * 300L) }
        val cues = CueSegmenter.cues(tokens, 0L)
        assertTrue(cues.size > 1)
        assertTrue(cues.all { it.endMs - it.startMs <= 6_500L + 100L })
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
    fun `detokenize turns the space marker into a space`() {
        assertEquals("ある 日", CueSegmenter.detokenize("\u2581ある\u2581日"))
    }
}
