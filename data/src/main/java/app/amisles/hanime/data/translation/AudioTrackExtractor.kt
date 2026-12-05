package app.amisles.hanime.data.translation

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

/** 音轨处理失败的原因，上层据此区分「没有音轨」与「解不出来」。 */
internal class AudioFailure(val reason: Reason, message: String = reason.name) : Exception(message) {
    enum class Reason { NO_AUDIO, DECODE_FAILED }
}

/**
 * 从本地视频里解出音轨，按 16 kHz 单声道分块回调。
 *
 * 分块而不是攒齐：一集 24 分钟的 48 kHz 立体声展开成 float 要几百 MB，整段留着必然 OOM；
 * 边解边识别还能让第一句字幕更早出来。
 */
internal class AudioTrackExtractor {

    fun extract(input: File, onChunk: (FloatArray) -> Unit): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw AudioFailure(AudioFailure.Reason.NO_AUDIO)

            extractor.selectTrack(trackIndex)
            val inputFormat = extractor.getTrackFormat(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw AudioFailure(AudioFailure.Reason.DECODE_FAILED, "音轨缺少 MIME")
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sourceRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val resampler = StreamingResampler(onChunk)
            resampler.setSourceRate(sourceRate)
            var producedSamples = 0L
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val deadline = System.currentTimeMillis() + DECODE_TIMEOUT_MS

            try {
                while (!outputDone) {
                    if (System.currentTimeMillis() > deadline) {
                        throw AudioFailure(AudioFailure.Reason.DECODE_FAILED, "音轨解码超时")
                    }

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
                                resampler.feed(buffer, encoding, channels)
                                producedSamples = resampler.producedSamples
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
            if (producedSamples <= 0L) {
                throw AudioFailure(AudioFailure.Reason.DECODE_FAILED, "没有解出音频采样")
            }
            return producedSamples * 1000L / SAMPLE_RATE
        } finally {
            runCatching { extractor.release() }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        private const val TIMEOUT_US = 10_000L
        private const val DECODE_TIMEOUT_MS = 30 * 60_000L
    }
}

/**
 * 流式重采样：把解码出的 PCM 逐块降到 16 kHz 单声道。
 *
 * 跨块沿用上一块最后一个样本做插值左端点、相位缺点累到下一块，避免每块都从零相位重新对齐
 * 而在段与段之间产生周期性的咔哒声。
 */
private class StreamingResampler(private val sink: (FloatArray) -> Unit) {

    private var rate = 0
    private var step = 1.0
    private var carry = 0f
    private var phase = 0.0
    private var started = false
    private var mono = FloatArray(0)
    private var output = FloatArray(0)
    var producedSamples: Long = 0L
        private set

    fun setSourceRate(newRate: Int) {
        if (newRate == rate || newRate <= 0) return
        rate = newRate
        step = newRate.toDouble() / AudioTrackExtractor.SAMPLE_RATE
        phase = 0.0
        started = false
    }

    fun feed(buffer: java.nio.ByteBuffer, encoding: Int, channels: Int) {
        buffer.order(ByteOrder.nativeOrder())
        val frames = buffer.remaining() / (if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2) / channels
        if (frames <= 0) return
        ensureMono(frames)
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floats = buffer.asFloatBuffer()
            for (frame in 0 until frames) {
                var sum = 0f
                repeat(channels) { sum += floats.get() }
                mono[frame] = sum / channels
            }
        } else {
            val shorts = buffer.asShortBuffer()
            for (frame in 0 until frames) {
                var sum = 0f
                repeat(channels) { sum += shorts.get() / 32768f }
                mono[frame] = sum / channels
            }
        }

        val capacity = (frames / step).toInt() + 2
        ensureOutput(capacity)
        var written = 0
        if (!started) {
            carry = mono[0]
            started = true
        }
        while (phase < frames) {
            val index = phase.toInt()
            val fraction = (phase - index).toFloat()
            val left = if (index == 0) carry else mono[index - 1]
            val right = mono[index]
            output[written++] = left + (right - left) * fraction
            phase += step
        }
        phase -= frames
        carry = mono[frames - 1]
        if (written > 0) {
            producedSamples += written
            sink(if (written == output.size) output else output.copyOf(written))
        }
    }

    private fun ensureMono(size: Int) {
        if (mono.size < size) mono = FloatArray(size)
    }

    private fun ensureOutput(size: Int) {
        if (output.size < size) output = FloatArray(size)
    }
}
