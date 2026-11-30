package app.amisles.hanime.data.asr

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import app.amisles.hanime.domain.model.AsrAudioSource
import java.nio.ByteOrder

internal const val SAMPLE_RATE = 16_000

/**
 * 从渐进式媒体（本地 mp4 或站点直链）里解出音轨，按 16kHz 单声道分块回调。
 *
 * 分块而不是一次性攒完：一集 24 分钟在 48kHz 下是 2.7 亿字节的浮点，整段留着必然 OOM；
 * 边解边喂 VAD 还能让首段字幕更早出来。
 *
 * HLS 清单解不了：MediaExtractor 不支持 m3u8，流媒体要等播放器侧的音频旁路接上。
 */
internal class AudioTrackPcmExtractor {

    fun extract(
        source: AsrAudioSource,
        headers: Map<String, String>,
        maxMilliseconds: Long,
        onChunk: (FloatArray) -> Unit
    ): Long {
        val extractor = MediaExtractor()
        try {
            when (source) {
                is AsrAudioSource.LocalFile -> extractor.setDataSource(source.path)
                is AsrAudioSource.RemoteUrl -> extractor.setDataSource(source.url, headers)
            }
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

            var sourceRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val resampler = StreamingResampler(sourceRate) { chunk -> onChunk(chunk) }
            var producedSamples = 0L
            var sourceFrames = 0L
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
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
                            resampler.setSourceRate(sourceRate)
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outIndex >= 0) {
                            val buffer = codec.getOutputBuffer(outIndex)
                            if (buffer != null && info.size > 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                sourceFrames += resampler.feed(buffer, encoding, channels)
                                producedSamples = resampler.producedSamples
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (info.presentationTimeUs / 1000L >= maxMilliseconds) outputDone = true
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
            check(sourceFrames > 0) { "没有解出音频采样" }
            return producedSamples * 1000L / SAMPLE_RATE
        } finally {
            runCatching { extractor.release() }
        }
    }

    private companion object {
        private const val TIMEOUT_US = 10_000L
        private const val DECODE_TIMEOUT_MS = 30 * 60_000L
    }
}

/**
 * 流式重采样：把解码出的 PCM 逐块降到 16kHz 单声道。
 *
 * 跨块用上一块最后一个样本做插值左端点，相位缺点直接累到下一块，避免每块都从零相位重新对齐
 * 而在段与段之间产生周期性的咔哒声。
 */
private class StreamingResampler(
    sourceRate: Int,
    private val sink: (FloatArray) -> Unit
) {
    private var rate = sourceRate
    private var step = sourceRate.toDouble() / SAMPLE_RATE
    private var carry = 0f
    private var phase = 0.0
    private var started = false
    var producedSamples: Long = 0L
        private set

    fun setSourceRate(newRate: Int) {
        if (newRate == rate || newRate <= 0) return
        rate = newRate
        step = newRate.toDouble() / SAMPLE_RATE
        phase = 0.0
        started = false
    }

    fun feed(buffer: java.nio.ByteBuffer, encoding: Int, channels: Int): Long {
        buffer.order(ByteOrder.nativeOrder())
        val mono = ArrayList<Float>(buffer.remaining() / channels)
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floats = buffer.asFloatBuffer()
            while (floats.remaining() >= channels) {
                var sum = 0f
                repeat(channels) { sum += floats.get() }
                mono += sum / channels
            }
        } else {
            val shorts = buffer.asShortBuffer()
            while (shorts.remaining() >= channels) {
                var sum = 0f
                repeat(channels) { sum += shorts.get() / 32768f }
                mono += sum / channels
            }
        }
        if (mono.isEmpty()) return 0L
        val frames = mono.size.toLong()
        if (!started) {
            carry = mono[0]
            started = true
        }
        val size = mono.size
        val output = ArrayList<Float>((size / step).toInt() + 2)
        while (phase < size) {
            val index = phase.toInt()
            val fraction = (phase - index).toFloat()
            val left = if (index == 0) carry else mono[index - 1]
            val right = mono[index]
            output += left + (right - left) * fraction
            phase += step
        }
        phase -= size
        carry = mono[size - 1]
        if (output.isNotEmpty()) {
            producedSamples += output.size
            sink(output.toFloatArray())
        }
        return frames
    }
}
