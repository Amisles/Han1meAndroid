package app.amisles.hanime.data.asr

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import app.amisles.hanime.domain.model.AsrAudioSource
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal data class ExtractedPcm(
    val samples: FloatArray,
    val sourceSampleRate: Int,
    val sourceChannels: Int,
    val truncated: Boolean
) {
    val durationMs: Long get() = samples.size * 1000L / SAMPLE_RATE
}

internal const val SAMPLE_RATE = 16_000

/**
 * 从渐进式媒体（本地 mp4 或站点直链）里解出音轨。
 *
 * HLS 清单解不了：MediaExtractor 不支持 m3u8，流媒体只能等播放器侧的音频旁路接上，
 * 这里直接给出可读的失败原因，而不是让调用方等一次超时。
 */
internal class AudioTrackPcmExtractor {

    fun extract(
        source: AsrAudioSource,
        maxMilliseconds: Long,
        headers: Map<String, String>
    ): ExtractedPcm = withExtractor(source, headers) { extractor ->
        if (source is AsrAudioSource.RemoteUrl && source.url.contains(".m3u8", ignoreCase = true)) {
            error("HLS 流媒体暂不支持，请先下载该视频再从详情页重试")
        }
        val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: error("这段视频没有音轨")

        extractor.selectTrack(trackIndex)
        val inputFormat = extractor.getTrackFormat(trackIndex)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("音轨缺少 MIME")
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(inputFormat, null, null, 0)
        codec.start()

        val builder = FloatSamplesBuilder()
        val info = MediaCodec.BufferInfo()
        var sourceRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var inputDone = false
        var outputDone = false
        var truncated = false
        var frames = 0
        val deadline = System.currentTimeMillis() + DECODE_TIMEOUT_MS

        try {
            while (!outputDone) {
                if (System.currentTimeMillis() > deadline) error("解码超时")

                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex) ?: continue
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val output = codec.outputFormat
                        sourceRate = output.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = output.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            frames += builder.append(buffer, encoding, channels)
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.presentationTimeUs / 1000L >= maxMilliseconds) {
                            truncated = true
                            outputDone = true
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }

        check(frames > 0 && sourceRate > 0) { "没有解出音频采样" }
        val mono = builder.toArray()
        ExtractedPcm(
            samples = resampleTo16k(mono, sourceRate),
            sourceSampleRate = sourceRate,
            sourceChannels = channels,
            truncated = truncated
        )
    }

    private fun <T> withExtractor(
        source: AsrAudioSource,
        headers: Map<String, String>,
        block: (MediaExtractor) -> T
    ): T {
        val extractor = MediaExtractor()
        try {
            when (source) {
                is AsrAudioSource.LocalFile -> extractor.setDataSource(source.path)
                is AsrAudioSource.RemoteUrl -> extractor.setDataSource(source.url, headers)
            }
            return block(extractor)
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun resampleTo16k(input: FloatArray, fromRate: Int): FloatArray {
        if (fromRate == SAMPLE_RATE || input.isEmpty()) return input
        val ratio = fromRate.toDouble() / SAMPLE_RATE
        val outSize = (input.size / ratio).roundToInt().coerceAtLeast(1)
        val out = FloatArray(outSize)
        for (i in 0 until outSize) {
            val position = i * ratio
            val left = position.toInt().coerceIn(0, input.lastIndex)
            val right = (left + 1).coerceAtMost(input.lastIndex)
            val fraction = (position - left).toFloat()
            out[i] = input[left] + (input[right] - input[left]) * fraction
        }
        return out
    }

    companion object {
        private const val TIMEOUT_US = 10_000L
        private const val DECODE_TIMEOUT_MS = 5 * 60_000L
    }
}

private class FloatSamplesBuilder(initialCapacity: Int = SAMPLE_RATE * 30) {
    private var data = FloatArray(initialCapacity)
    private var size = 0

    fun append(buffer: java.nio.ByteBuffer, encoding: Int, channels: Int): Int {
        buffer.order(ByteOrder.nativeOrder())
        var frames = 0
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floats = buffer.asFloatBuffer()
            while (floats.remaining() >= channels) {
                var sum = 0f
                repeat(channels) { sum += floats.get() }
                add(sum / channels)
                frames++
            }
        } else {
            val shorts = buffer.asShortBuffer()
            while (shorts.remaining() >= channels) {
                var sum = 0f
                repeat(channels) { sum += shorts.get() / 32768f }
                add(sum / channels)
                frames++
            }
        }
        return frames
    }

    private fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    fun toArray(): FloatArray = data.copyOf(size)
}
