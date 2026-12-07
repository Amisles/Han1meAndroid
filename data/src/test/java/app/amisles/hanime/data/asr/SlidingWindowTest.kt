package app.amisles.hanime.data.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class SlidingWindowTest {

    @Test
    fun `core range of a window covers only its own hop`() {
        val middle = SlidingWindow.core(first = false, last = false)
        assertEquals(SlidingWindow.TRIM_MS, middle.first)
        assertEquals(SlidingWindow.TRIM_MS + SlidingWindow.HOP_MS - 1, middle.last)
        assertEquals(SlidingWindow.HOP_MS, middle.last - middle.first + 1)
    }

    @Test
    fun `first window claims the head up to the next core`() {
        val first = SlidingWindow.core(first = true, last = false)
        val middle = SlidingWindow.core(first = false, last = false)
        assertEquals(0L, first.first)
        assertEquals(middle.first + SlidingWindow.HOP_MS - 1, first.last)
    }

    @Test
    fun `last window extends to the end`() {
        val last = SlidingWindow.core(first = false, last = true)
        assertEquals(SlidingWindow.TRIM_MS, last.first)
        assertEquals(Long.MAX_VALUE, last.last)
    }

    @Test
    fun `windows overlap by twice the trim`() {
        assertEquals(240_000, SlidingWindow.WINDOW_SAMPLES)
        assertEquals(24_000, SlidingWindow.TRIM_SAMPLES)
        assertEquals(192_000, SlidingWindow.HOP_SAMPLES)
        assertEquals(48_000, SlidingWindow.RETAINED_SAMPLES)
        assertEquals(
            SlidingWindow.WINDOW_SAMPLES,
            SlidingWindow.HOP_SAMPLES + SlidingWindow.RETAINED_SAMPLES
        )
    }

    @Test
    fun `window plus its lead and tail padding fills the model input`() {
        assertEquals(256_000, SlidingWindow.WINDOW_SAMPLES + 2 * 8_000)
    }
}
