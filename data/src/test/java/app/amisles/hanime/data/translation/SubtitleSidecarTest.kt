package app.amisles.hanime.data.translation

import app.amisles.hanime.data.asr.CueText
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleSidecarTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `names the sidecar after the video in the same directory`() {
        val video = File(tempFolder.root, "标题_720p_12345.mp4")

        assertEquals(
            File(tempFolder.root, "标题_720p_12345.zh.srt"),
            SubtitleSidecar.fileFor(video)
        )
    }

    @Test
    fun `writes numbered blocks with srt timestamps`() {
        val target = File(tempFolder.root, "a.zh.srt")

        SubtitleSidecar.write(
            target,
            listOf(
                CueText(1_000L, 3_500L, "第一句"),
                CueText(3_600_000L, 3_602_250L, "第二句")
            )
        )

        assertEquals(
            """
            1
            00:00:01,000 --> 00:00:03,500
            第一句

            2
            01:00:00,000 --> 01:00:02,250
            第二句

            """.trimIndent() + "\n",
            target.readText()
        )
    }

    @Test
    fun `skips blank cues and keeps indexes contiguous`() {
        val target = File(tempFolder.root, "a.zh.srt")

        SubtitleSidecar.write(
            target,
            listOf(
                CueText(0L, 1_000L, "  "),
                CueText(1_000L, 2_000L, "有内容"),
                CueText(2_000L, 3_000L, "")
            )
        )

        val text = target.readText()
        assertTrue(text.startsWith("1\n00:00:01,000 --> 00:00:02,000\n有内容"))
        assertEquals(1, Regex("^\\d+$", RegexOption.MULTILINE).findAll(text).count())
    }

    @Test
    fun `clamps an overlapping cue to the previous end`() {
        val target = File(tempFolder.root, "a.zh.srt")

        SubtitleSidecar.write(
            target,
            listOf(
                CueText(1_000L, 5_000L, "前一句"),
                CueText(4_000L, 6_000L, "后一句")
            )
        )

        assertTrue(target.readText().contains("00:00:05,000 --> 00:00:06,000\n后一句"))
    }

    @Test
    fun `drops a cue fully covered by the previous one`() {
        val target = File(tempFolder.root, "a.zh.srt")

        SubtitleSidecar.write(
            target,
            listOf(
                CueText(1_000L, 5_000L, "前一句"),
                CueText(2_000L, 4_000L, "被吞掉")
            )
        )

        assertFalse(target.readText().contains("被吞掉"))
    }

    @Test
    fun `replaces an existing subtitle file`() {
        val target = File(tempFolder.root, "a.zh.srt")
        target.writeText("旧内容")

        SubtitleSidecar.write(target, listOf(CueText(0L, 1_000L, "新内容")))

        assertEquals("1\n00:00:00,000 --> 00:00:01,000\n新内容\n\n", target.readText())
        assertEquals(1, tempFolder.root.listFiles()!!.count { it.name.startsWith("a.zh.srt") })
    }

    @Test
    fun `finds a non-empty sidecar only`() {
        val video = File(tempFolder.root, "a.mp4")

        assertNull(SubtitleSidecar.findFor(video))

        val sidecar = SubtitleSidecar.fileFor(video)
        sidecar.writeText("")
        assertNull(SubtitleSidecar.findFor(video))

        sidecar.writeText("1\n00:00:00,000 --> 00:00:01,000\n内容\n\n")
        assertEquals(sidecar, SubtitleSidecar.findFor(video))
    }
}
