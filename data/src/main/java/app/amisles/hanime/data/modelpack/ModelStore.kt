package app.amisles.hanime.data.modelpack

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 模型在设备上的落点：应用专属外部目录，不需要存储权限，卸载随应用清除。
 *
 * 每个模型一个子目录，按 id 隔离，因此换模型不会互相踩文件。
 */
@Singleton
internal class ModelStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun directory(modelId: String): File =
        File(context.getExternalFilesDir(MODELS_DIR) ?: File(context.filesDir, MODELS_DIR), modelId)

    fun file(modelId: String, spec: ModelFileSpec): File = File(directory(modelId), fileNameOf(spec))

    fun partFile(modelId: String, spec: ModelFileSpec): File =
        File(directory(modelId), fileNameOf(spec) + PART_SUFFIX)

    fun installed(pack: ModelPack): Boolean = pack.files.all { spec ->
        val file = file(pack.model.id, spec)
        file.isFile && file.length() == spec.bytes
    }

    fun delete(pack: ModelPack) {
        directory(pack.model.id).deleteRecursively()
    }

    private fun fileNameOf(spec: ModelFileSpec): String = spec.remotePath.substringAfterLast('/')

    private companion object {
        const val MODELS_DIR = "models"
        const val PART_SUFFIX = ".part"
    }
}
