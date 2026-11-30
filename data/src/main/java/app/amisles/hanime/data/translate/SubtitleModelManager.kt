package app.amisles.hanime.data.translate

import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.domain.model.SubtitleModelState
import app.amisles.hanime.domain.repository.SubtitleModelRepository
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 从 ModelScope 拉取字幕翻译模型的三个运行时文件，按仓库里的 manifest.json 校验字节数与 SHA-256。
 *
 * 断点续传靠 Range：分片写在 `*.part`，取消只停任务不删分片，下次接着下；
 * 校验失败的分片才删掉重来——网络中断保留下来的分片多半是完整的。
 */
@Singleton
class SubtitleModelManager @Inject constructor(
    private val models: TranslationModelLocator
) : SubtitleModelRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val _state = MutableStateFlow(installedState())
    override val state: StateFlow<SubtitleModelState> = _state.asStateFlow()

    @Volatile
    private var job: Job? = null

    @Volatile
    private var activeCall: Call? = null

    override fun download() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = SubtitleModelState.Downloading(0L, 0L)
            try {
                val files = manifest()
                val totalBytes = files.sumOf { it.bytes }
                var doneBytes = 0L
                for (file in files) {
                    downloadFile(file) { writtenBytes ->
                        _state.value = SubtitleModelState.Downloading(doneBytes + writtenBytes, totalBytes)
                    }
                    doneBytes += file.bytes
                }
                _state.value = SubtitleModelState.Ready
                AppLogger.i(TAG, "字幕模型就绪：" + models.root().absolutePath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isActive) return@launch
                AppLogger.w(TAG, "字幕模型下载失败：" + (e.message ?: e.javaClass.simpleName))
                _state.value = SubtitleModelState.Failed
            } finally {
                activeCall = null
            }
        }
    }

    override fun cancel() {
        val running = job ?: return
        job = null
        running.cancel()
        activeCall?.cancel()
        activeCall = null
        _state.value = installedState()
    }

    override fun delete() {
        cancel()
        scope.launch {
            withContext(Dispatchers.IO) {
                models.files().forEach { target ->
                    File(target.parentFile, target.name + TEMP_SUFFIX).delete()
                    target.delete()
                }
            }
            _state.value = installedState()
        }
    }

    private suspend fun manifest(): List<ManifestFile> = withContext(Dispatchers.IO) {
        val call = client.newCall(Request.Builder().url(MANIFEST_URL).get().build())
        activeCall = call
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException("清单 HTTP " + response.code)
            val array = JSONObject(response.body.string()).getJSONArray("files")
            List(array.length()) { index ->
                val entry = array.getJSONObject(index)
                val path = entry.getString("path")
                ManifestFile(
                    path = path,
                    name = path.substringAfterLast('/'),
                    bytes = entry.getLong("bytes"),
                    sha256 = entry.getString("sha256").lowercase()
                )
            }
        }
    }

    private suspend fun downloadFile(file: ManifestFile, onProgress: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val target = models.file(file.name)
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, target.name + TEMP_SUFFIX)
            if (target.isFile && target.length() == file.bytes) {
                onProgress(file.bytes)
                return@withContext
            }
            var resumeFrom = if (part.isFile) part.length() else 0L
            if (resumeFrom > file.bytes) {
                part.delete()
                resumeFrom = 0L
            }
            val builder = Request.Builder().url(BASE_URL + file.path.replace("/", "%2F"))
            if (resumeFrom > 0L) builder.header("Range", "bytes=" + resumeFrom + "-")
            val call = client.newCall(builder.build())
            activeCall = call
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException(file.name + " HTTP " + response.code)
                val append = resumeFrom > 0L && response.code == HTTP_PARTIAL
                var writtenBytes = if (append) resumeFrom else 0L
                var reportedBytes = writtenBytes
                response.body.byteStream().buffered().use { input ->
                    FileOutputStream(part, append).buffered().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            writtenBytes += read
                            if (writtenBytes - reportedBytes >= PROGRESS_BYTES) {
                                reportedBytes = writtenBytes
                                onProgress(writtenBytes)
                            }
                        }
                    }
                }
                if (writtenBytes != file.bytes) {
                    throw IOException(file.name + " 大小不符：" + writtenBytes + "/" + file.bytes)
                }
                onProgress(writtenBytes)
            }
            if (sha256(part) != file.sha256) {
                part.delete()
                throw IOException(file.name + " 校验失败")
            }
            if (!part.renameTo(target)) throw IOException(file.name + " 落盘失败")
        }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val bytes = digest.digest()
        val hex = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            hex.append(HEX[byte.toInt().shr(4) and 0x0F]).append(HEX[byte.toInt() and 0x0F])
        }
        return hex.toString()
    }

    private fun installedState(): SubtitleModelState =
        if (models.missing().isEmpty()) SubtitleModelState.Ready else SubtitleModelState.NotDownloaded

    private class ManifestFile(
        val path: String,
        val name: String,
        val bytes: Long,
        val sha256: String
    )

    private companion object {
        const val BASE_URL =
            "https://www.modelscope.cn/api/v1/models/Amisles/JimakuMT-ja-zh-70m/repo?Revision=master&FilePath="
        const val MANIFEST_URL = BASE_URL + "manifest.json"
        const val TEMP_SUFFIX = ".part"

        const val CONNECT_TIMEOUT_SECONDS = 15L

        /** 读超时按「多久没收到数据」计：单个分片近 50MB，套用接口那几秒超时会在弱网下反复中断。 */
        const val READ_TIMEOUT_SECONDS = 60L

        const val BUFFER_SIZE = 64 * 1024

        /** 每 1MB 报一次进度：整份 108MB 约 108 次刷新，界面跟手又不至于每块都重组。 */
        const val PROGRESS_BYTES = 1L * 1024 * 1024

        const val HTTP_PARTIAL = 206

        const val TAG = "SubtitleModel"

        val HEX = "0123456789abcdef".toCharArray()
    }
}
