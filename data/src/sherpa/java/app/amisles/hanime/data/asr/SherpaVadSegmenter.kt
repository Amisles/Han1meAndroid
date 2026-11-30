package app.amisles.hanime.data.asr

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable

/** 一段被判为「有人在说话」的音频；[startMs] 相对整条音轨。 */
internal data class SpeechChunk(val startMs: Long, val samples: FloatArray)

/**
 * silero-vad 分句。
 *
 * 段尾静音取 350ms：动画对白密度高，再长会把两句并成一句；最短语音 250ms 用来滤掉
 * BGM 里的气口与踩点。单段上限 8s，超长独白强制切开，避免字幕一行挂太久。
 */
internal class SherpaVadSegmenter(modelPath: String) : Closeable {

    private val vad = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = modelPath,
                threshold = 0.5f,
                minSilenceDuration = 0.35f,
                minSpeechDuration = 0.25f,
                windowSize = WINDOW_SIZE,
                maxSpeechDuration = 8f
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
            provider = "cpu",
            debug = false
        )
    )

    fun split(samples: FloatArray): List<SpeechChunk> {
        val result = ArrayList<SpeechChunk>()
        var offset = 0
        while (offset + WINDOW_SIZE <= samples.size) {
            vad.acceptWaveform(samples.copyOfRange(offset, offset + WINDOW_SIZE))
            offset += WINDOW_SIZE
            drain(result)
        }
        // 尾巴不足一个窗口时补零：silero 只接受整窗输入，直接喂半窗会被静默丢弃
        if (offset < samples.size) {
            val tail = FloatArray(WINDOW_SIZE)
            samples.copyInto(tail, 0, offset, samples.size)
            vad.acceptWaveform(tail)
            drain(result)
        }
        vad.flush()
        drain(result)
        return result
    }

    private fun drain(into: MutableList<SpeechChunk>) {
        while (!vad.empty()) {
            val segment = vad.front()
            into += SpeechChunk(segment.start * 1000L / SAMPLE_RATE, segment.samples)
            vad.pop()
        }
    }

    override fun close() {
        runCatching { vad.release() }
    }

    private companion object {
        const val WINDOW_SIZE = 512
    }
}
