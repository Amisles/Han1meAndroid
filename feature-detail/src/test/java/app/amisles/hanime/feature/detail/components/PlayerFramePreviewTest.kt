package app.amisles.hanime.feature.detail.components

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerFramePreviewTest {

    @Test
    fun `hls blank and negative positions return null immediately`() = runBlocking {
        val preview = PlayerFramePreview()
        try {
            assertNull(preview.frameAt("https://cdn.example.com/index.m3u8", 1_000L, "https://example.com/"))
            assertNull(preview.frameAt("", 1_000L, "https://example.com/"))
            assertNull(preview.frameAt("https://cdn.example.com/video.mp4", -1L, "https://example.com/"))
        } finally {
            preview.release()
        }
    }

    @Test
    fun `release is non blocking idempotent and late requests return null`() = runBlocking {
        val preview = PlayerFramePreview()
        preview.release()
        preview.release()
        val start = System.nanoTime()
        val result = preview.frameAt("https://cdn.example.com/video.mp4", 2_000L, "https://example.com/")
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        assertNull(result)
        assertTrue(elapsedMs < 500L)
    }
}
