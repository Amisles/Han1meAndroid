package app.amisles.hanime.data.asr

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable

/** 一段被判为「有人在说话」的音频；[startMs] 相对整条音轨。 */
internal data class SpeechChunk(val startMs: Long, val samples: FloatArray)

/**
 * silero-vad 流式分句：按 512 样本一窗喂入，边喂边取已完成的句子。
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

    fun accept(window: FloatArray) {
        vad.acceptWaveform(window)
    }

    fun flush() {
        vad.flush()
    }

    /** 取走当前已完成的句子；调用方负责在每窗之后立即取，避免堆在 native 侧。 */
    fun takeSegments(): List<SpeechChunk> {
        val result = ArrayList<SpeechChunk>()
        while (!vad.empty()) {
            val segment = vad.front()
            result += SpeechChunk(segment.start * 1000L / SAMPLE_RATE, segment.samples)
            vad.pop()
        }
        return result
    }

    override fun close() {
        runCatching { vad.release() }
    }

    companion object {
        const val WINDOW_SIZE = 512
    }
}
