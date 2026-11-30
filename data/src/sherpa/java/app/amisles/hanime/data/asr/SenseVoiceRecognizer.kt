package app.amisles.hanime.data.asr

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import java.io.Closeable

internal data class RecognizedText(val text: String, val lang: String)

/**
 * SenseVoiceSmall 离线识别。
 *
 * 非自回归、单次前向，一段两三秒的台词在手机上约几百毫秒；语言交给模型自己判断
 * （题材里中日英混排很常见），逆文本规整把数字与日期还原成正常写法。
 */
internal class SenseVoiceRecognizer(modelPath: String, tokensPath: String) : Closeable {

    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = modelPath,
                    language = "auto",
                    useInverseTextNormalization = true
                ),
                tokens = tokensPath,
                numThreads = 2,
                debug = false
            ),
            decodingMethod = "greedy_search"
        )
    )

    fun recognize(samples: FloatArray): RecognizedText {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            RecognizedText(result.text.trim(), result.lang)
        } finally {
            runCatching { stream.release() }
        }
    }

    override fun close() {
        runCatching { recognizer.release() }
    }
}
