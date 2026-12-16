package app.amisles.hanime.data.backup

import app.amisles.hanime.domain.model.DownloadTask
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupDownloadValidatorTest {

    private val downloadDir = canonical("/storage/emulated/0/Download/Hanime")

    private fun canonical(path: String): String = File(path).canonicalPath

    private fun task(path: String, url: String = "https://cdn.example.com/v.mp4") =
        DownloadTask(id = 1, title = "t", quality = "1080p", url = url, filePath = path)

    @Test
    fun acceptsTaskInsideDownloadDir() {
        val path = canonical("$downloadDir/a_1.mp4")
        assertNull(downloadImportViolation(listOf(task(path)), listOf(downloadDir)))
    }

    @Test
    fun rejectsPathOutsideDownloadDir() {
        val path = canonical("/storage/emulated/0/DCIM/a.mp4")
        assertNotNull(downloadImportViolation(listOf(task(path)), listOf(downloadDir)))
    }

    @Test
    fun rejectsDotDotTraversal() {
        val path = canonical("$downloadDir/../../shared_prefs/a.mp4")
        assertNotNull(downloadImportViolation(listOf(task(path)), listOf(downloadDir)))
    }

    @Test
    fun rejectsSiblingDirectorySharingPrefix() {
        val path = canonical("/storage/emulated/0/Download/Hanime2/a.mp4")
        assertNotNull(downloadImportViolation(listOf(task(path)), listOf(downloadDir)))
    }

    @Test
    fun rejectsNonMp4File() {
        val path = canonical("$downloadDir/hanime_app_prefs.xml")
        assertNotNull(downloadImportViolation(listOf(task(path)), listOf(downloadDir)))
    }

    @Test
    fun acceptsBlankUrlAndHttpsUrl() {
        val path = canonical("$downloadDir/a_1.mp4")
        assertNull(downloadImportViolation(listOf(task(path, url = "")), listOf(downloadDir)))
        assertNull(
            downloadImportViolation(
                listOf(task(path, url = "https://cdn.example.com/x.mp4?sig=abc")),
                listOf(downloadDir)
            )
        )
    }

    @Test
    fun rejectsNonHttpsUrl() {
        val path = canonical("$downloadDir/a_1.mp4")
        assertNotNull(
            downloadImportViolation(listOf(task(path, url = "http://cdn.example.com/x.mp4")), listOf(downloadDir))
        )
        assertNotNull(
            downloadImportViolation(listOf(task(path, url = "file:///etc/passwd")), listOf(downloadDir))
        )
    }

    @Test
    fun reportsFirstInvalidEntryIndex() {
        val ok = task(canonical("$downloadDir/a.mp4"))
        val bad = task(canonical("/storage/emulated/0/DCIM/b.mp4"))
        val detail = downloadImportViolation(listOf(ok, bad), listOf(downloadDir))
        assertTrue(detail!!.contains("第 2 条"))
    }

    @Test
    fun storagePathMustStayWithinPickerRoots() {
        val roots = listOf(canonical("/storage/emulated/0"))
        assertTrue(isAllowedStoragePath("", roots))
        assertTrue(isAllowedStoragePath(canonical("/storage/emulated/0/Download/MyVideos"), roots))
        assertFalse(isAllowedStoragePath(canonical("/storage/emulated/0/../etc"), roots))
        assertFalse(isAllowedStoragePath(canonical("/data/data/app.amisles.hanime/shared_prefs"), roots))
    }
}
