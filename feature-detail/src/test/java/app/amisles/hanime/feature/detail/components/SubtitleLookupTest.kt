package app.amisles.hanime.feature.detail.components

import app.amisles.hanime.domain.model.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleLookupTest {

    private fun cue(start: Long, end: Long, text: String = "s$start") = SubtitleCue(
        videoId = "v",
        startMs = start,
        endMs = end,
        sourceText = text,
        translatedText = text
    )

    private val cues = listOf(cue(0, 1_000), cue(2_000, 3_000), cue(3_500, 5_000))

    @Test
    fun `returns cue covering the position`() {
        assertEquals("s0", cues.cueAt(500)?.translatedText)
        assertEquals("s2000", cues.cueAt(2_900)?.translatedText)
    }

    @Test
    fun `returns null in gaps and after the last cue`() {
        assertNull(cues.cueAt(1_500))
        assertNull(cues.cueAt(5_000))
        assertNull(emptyList<SubtitleCue>().cueAt(0))
    }

    @Test
    fun `boundaries belong to the new cue`() {
        assertEquals("s2000", cues.cueAt(2_000)?.translatedText)
        assertNull(cues.cueAt(1_000))
    }
}
