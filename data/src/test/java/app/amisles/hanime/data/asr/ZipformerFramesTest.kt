package app.amisles.hanime.data.asr

import org.junit.Assert.assertEquals
import org.junit.Test

class ZipformerFramesTest {

    @Test
    fun `full window yields the model frame count`() {
        // 256000 采样 = 8000 前导 + 15s 音频 + 8000 尾巴
        assertEquals(799, ZipformerFrames.validFrames(256_000))
    }

    @Test
    fun `short window yields proportionally fewer frames`() {
        val frames = ZipformerFrames.validFrames(48_000)
        assertEquals(true, frames in 100..200)
    }

    @Test
    fun `mask lengths round up`() {
        assertEquals(400, ZipformerFrames.maskLength(799, 2))
        assertEquals(200, ZipformerFrames.maskLength(799, 4))
        assertEquals(100, ZipformerFrames.maskLength(799, 8))
    }

    @Test
    fun `mask step inverts the rounded length`() {
        assertEquals(2, ZipformerFrames.maskStep(799, 400))
        assertEquals(4, ZipformerFrames.maskStep(799, 200))
        assertEquals(8, ZipformerFrames.maskStep(799, 100))
    }
}
