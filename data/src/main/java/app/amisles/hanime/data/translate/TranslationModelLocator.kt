package app.amisles.hanime.data.translate

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 翻译模型（JimakuMT-ja-zh-70m 的 ONNX 导出）在设备上的位置。
 *
 * 与听译模型共用应用专属外部目录，由设置页下载或 adb push 落入，不需要存储权限。
 */
@Singleton
class TranslationModelLocator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun root(): File = File(context.getExternalFilesDir(MODEL_DIR) ?: File(context.filesDir, MODEL_DIR), "jimakumt")

    fun encoder(): File = File(root(), "encoder_model_int8.onnx")

    fun decoder(): File = File(root(), "decoder_model_int8.onnx")

    fun pieces(): File = File(root(), "spm_pieces.json")

    fun file(name: String): File = File(root(), name)

    fun files(): List<File> = listOf(encoder(), decoder(), pieces())

    fun missing(): List<String> = files()
        .filter { !it.isFile || it.length() == 0L }
        .map { it.absolutePath }

    private companion object {
        const val MODEL_DIR = "models"
    }
}
