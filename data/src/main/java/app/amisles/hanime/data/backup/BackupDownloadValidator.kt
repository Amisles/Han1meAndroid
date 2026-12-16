package app.amisles.hanime.data.backup

import android.content.Context
import android.os.Environment
import app.amisles.hanime.data.download.resolveDefaultDownloadDir
import app.amisles.hanime.domain.model.DownloadTask
import app.amisles.hanime.domain.repository.DownloadSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 备份导入时的下载字段校验。
 *
 * 备份包是外部输入：下载任务的保存路径会直接进入删除与续传链路，下载目录设置决定后续落盘位置。
 * 只放行落在下载目录（默认目录、旧版默认目录、当前与备份内的自定义目录）与设置页目录选择器
 * 可选根之内的路径，以及空串或 https 的下载地址，其余一律视为非法条目。
 */
@Singleton
class BackupDownloadValidator @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: DownloadSettings
) {

    private val appContext = context.applicationContext ?: context

    /** 空串表示使用默认目录。 */
    fun isAllowedStoragePath(raw: String): Boolean = isAllowedStoragePath(raw, pickerRoots())

    /** 校验整批下载任务，返回第一条非法条目的说明；全部合法时返回 null。 */
    fun violation(downloads: List<DownloadTask>, backupStoragePath: String?): String? =
        downloadImportViolation(downloads, fileRoots(backupStoragePath))

    private fun fileRoots(backupStoragePath: String?): List<String> {
        val externalFiles = appContext.getExternalFilesDir(null)
        val roots = buildList {
            add(resolveDefaultDownloadDir(externalFiles))
            // 改为公共 Download/Hanime 之前的旧默认目录，历史备份里的成品路径落在这里，仍需放行
            add(externalFiles?.let { File(it, "Downloads") } ?: File(appContext.filesDir, "Downloads"))
            settings.downloadStoragePath.takeIf { it.isNotBlank() }?.let { add(File(it)) }
            backupStoragePath?.takeIf { it.isNotBlank() && isAllowedStoragePath(it) }?.let { add(File(it)) }
        }
        return roots.mapNotNull { canonicalPath(it) }.distinct()
    }

    private fun pickerRoots(): List<String> = listOfNotNull(
        externalStorageRoot(),
        appContext.getExternalFilesDir(null),
        appContext.filesDir
    ).mapNotNull { canonicalPath(it) }

    @Suppress("DEPRECATION")
    private fun externalStorageRoot(): File? =
        runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
}

internal fun isAllowedStoragePath(raw: String, canonicalRoots: List<String>): Boolean {
    val clean = raw.trim()
    if (clean.isEmpty()) return true
    val target = canonicalPath(File(clean)) ?: return false
    return canonicalRoots.any { isWithin(target, it) }
}

internal fun downloadImportViolation(downloads: List<DownloadTask>, canonicalRoots: List<String>): String? {
    downloads.forEachIndexed { index, task ->
        val canonical = if (task.filePath.endsWith(MP4_SUFFIX, ignoreCase = true)) {
            canonicalPath(File(task.filePath))
        } else {
            null
        }
        if (canonical == null || canonicalRoots.none { isWithin(canonical, it) }) {
            return "第 ${index + 1} 条下载任务的保存路径不在下载目录内"
        }
        if (task.url.isNotBlank() && task.url.toHttpUrlOrNull()?.scheme != HTTPS) {
            return "第 ${index + 1} 条下载任务的下载地址不是 https"
        }
    }
    return null
}

private fun canonicalPath(file: File): String? = runCatching { file.canonicalPath }.getOrNull()

private fun isWithin(target: String, root: String): Boolean =
    target == root || target.startsWith(root + File.separator)

private const val MP4_SUFFIX = ".mp4"
private const val HTTPS = "https"
