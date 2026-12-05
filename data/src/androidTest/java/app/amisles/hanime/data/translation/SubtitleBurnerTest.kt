package app.amisles.hanime.data.translation

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.amisles.hanime.data.asr.CueText
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 烧录的真机回归：样本由 ffmpeg 生成（854x480 / 24fps / AAC），
 * 宽度不是 16 的倍数，正好覆盖硬件解码器补齐宽度、按裁剪矩形取图的路径。
 *
 * 样本不随仓库分发，缺样本时跳过而不是判失败：
 * `ffmpeg -f lavfi -i testsrc=size=854x480:rate=24:duration=120 -f lavfi -i anullsrc=r=44100:cl=mono`
 * ` -shortest -c:v libx264 -pix_fmt yuv420p -c:a aac build/burn-test.mp4`，
 * 再 `adb push` 到 `/data/local/tmp/` 后
 * `adb shell run-as app.amisles.hanime cp /data/local/tmp/burn-test.mp4 files/`。
 */
@RunWith(AndroidJUnit4::class)
class SubtitleBurnerTest {

    @Test
    fun burnsSubtitlesAndProducesPlayableVideo() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val input = File(context.filesDir, INPUT_NAME)
        assumeTrue("缺少样本，跳过：" + input.absolutePath, input.isFile && input.length() > 0)
        val output = File(context.cacheDir, OUTPUT_NAME)
        output.delete()

        val cues = listOf(
            CueText(0, 3_000, "第一句字幕"),
            CueText(3_000, 6_000, "第二句字幕 with english")
        )
        val startedAt = System.currentTimeMillis()
        SubtitleBurner().burn(input, output, cues) { }
        println("burn 用时 " + (System.currentTimeMillis() - startedAt) + "ms，产出 " + output.length() + " 字节")

        assertTrue("没有产出文件", output.isFile)
        assertTrue("产出过小：" + output.length(), output.length() > 20_000)

        val extractor = MediaExtractor()
        var video = false
        var audio = false
        var durationUs = 0L
        try {
            extractor.setDataSource(output.absolutePath)
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) video = true
                if (mime.startsWith("audio/")) audio = true
                if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    durationUs = maxOf(durationUs, format.getLong(MediaFormat.KEY_DURATION))
                }
            }
            assertTrue("缺少视频轨", video)
            assertTrue("缺少音频轨", audio)
            assertTrue("时长异常：" + durationUs, durationUs >= 118_000_000L)
        } finally {
            extractor.release()
        }

        assertTrue("解码不到帧", countDecodedFrames(output) > 100)
    }

    private fun countDecodedFrames(file: File): Int {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val index = (0 until extractor.trackCount).first { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(index)
            val format = extractor.getTrackFormat(index)
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            var frames = 0
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                when (val outIndex = decoder.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED, MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIndex >= 0) {
                        frames++
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            return frames
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private companion object {
        const val INPUT_NAME = "burn-test.mp4"
        const val OUTPUT_NAME = "burn-out.mp4"
    }
}
