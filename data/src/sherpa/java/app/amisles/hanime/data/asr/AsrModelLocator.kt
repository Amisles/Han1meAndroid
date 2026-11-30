package app.amisles.hanime.data.asr

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 听译模型的位置。
 *
 * 模型（SenseVoice 237MB）不进 APK：放在应用专属外部目录，adb push 即可，无需存储权限。
 * 路径形如 `/sdcard/Android/data/<包名>/files/models/sensevoice/model.int8.onnx`。
 */
@Singleton
class AsrModelLocator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun root(): File = context.getExternalFilesDir(MODEL_DIR) ?: File(context.filesDir, MODEL_DIR)

    fun senseVoiceModel(): File = File(root(), "sensevoice/model.int8.onnx")

    fun senseVoiceTokens(): File = File(root(), "sensevoice/tokens.txt")

    fun sileroVad(): File = File(root(), "silero_vad.onnx")

    fun missing(): List<String> = listOf(senseVoiceModel(), senseVoiceTokens(), sileroVad())
        .filter { !it.isFile || it.length() == 0L }
        .map { it.absolutePath }

    companion object {
        const val MODEL_DIR = "models"
    }
}
