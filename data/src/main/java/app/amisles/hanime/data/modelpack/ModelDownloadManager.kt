package app.amisles.hanime.data.modelpack

import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.domain.model.LocalModelStatus
import app.amisles.hanime.domain.model.ModelInstallState
import app.amisles.hanime.domain.repository.ModelRepository
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 模型下载：按清单逐文件拉取，边下边校验。
 *
 * 断点续传靠 Range，分片写在 `.part`；取消只停任务不删分片，下次接着下。
 * 校验失败的分片才会被删掉——网络中断保留下来的分片多半是完整的。
 */
@Singleton
internal class ModelDownloadManager @Inject constructor(
    private val store: ModelStore
) : ModelRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val transient = ConcurrentHashMap<String, ModelInstallState>()

    private val _models = MutableStateFlow(snapshot())
    override val models: StateFlow<List<LocalModelStatus>> = _models.asStateFlow()

    private val lock = Any()
    private val jobs = HashMap<String, Job>()
    private val calls = HashMap<String, Call>()

    override fun download(modelId: String) {
        val pack = ModelCatalog.byId(modelId) ?: return
        synchronized(lock) {
            if (jobs[modelId]?.isActive == true) return
            if (store.installed(pack)) {
                transient.remove(modelId)
                publish()
                return
            }
            jobs[modelId] = scope.launch { run(pack) }
        }
    }

    override fun cancel(modelId: String) {
        val job = synchronized(lock) {
            val running = jobs.remove(modelId) ?: return
            calls.remove(modelId)?.cancel()
            running
        }
        job.cancel()
        transient[modelId] = if (store.installed(ModelCatalog.byId(modelId) ?: return)) {
            ModelInstallState.Installed
        } else {
            ModelInstallState.NotInstalled
        }
        publish()
    }

    override fun delete(modelId: String) {
        val pack = ModelCatalog.byId(modelId) ?: return
        cancel(modelId)
        scope.launch {
            withContext(Dispatchers.IO) { store.delete(pack) }
            publish()
        }
    }

    private suspend fun run(pack: ModelPack) {
        val modelId = pack.model.id
        val totalBytes = pack.files.sumOf { it.bytes }
        var doneBytes = 0L
        try {
            for (spec in pack.files) {
                val target = store.file(modelId, spec)
                if (target.isFile && target.length() == spec.bytes) {
                    doneBytes += spec.bytes
                    publishDownloading(modelId, doneBytes, totalBytes)
                    continue
                }
                downloadFile(pack, spec) { written ->
                    publishDownloading(modelId, doneBytes + written, totalBytes)
                }
                doneBytes += spec.bytes
                publishDownloading(modelId, doneBytes, totalBytes)
            }
            transient[modelId] = ModelInstallState.Installed
            publish()
            AppLogger.i(TAG, "模型就绪：" + modelId)
        } catch (e: CancellationException) {
            transient[modelId] =
                if (store.installed(pack)) ModelInstallState.Installed else ModelInstallState.NotInstalled
            publish()
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "模型下载失败：" + modelId + " " + (e.message ?: e.javaClass.simpleName))
            transient[modelId] = ModelInstallState.Failed
            publish()
        } finally {
            synchronized(lock) {
                jobs.remove(modelId)
                calls.remove(modelId)
            }
        }
    }

    private suspend fun downloadFile(
        pack: ModelPack,
        spec: ModelFileSpec,
        onProgress: (Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val modelId = pack.model.id
        val target = store.file(modelId, spec)
        val part = store.partFile(modelId, spec)
        target.parentFile?.mkdirs()
        var resumeFrom = if (part.isFile) part.length() else 0L
        if (resumeFrom > spec.bytes) {
            part.delete()
            resumeFrom = 0L
        }
        val request = Request.Builder().url(pack.url(spec))
        if (resumeFrom > 0L) request.header("Range", "bytes=" + resumeFrom + "-")
        val call = client.newCall(request.build())
        synchronized(lock) { calls[modelId] = call }
        call.execute().use { response ->
            if (!response.isSuccessful) throw IOException(spec.remotePath + " HTTP " + response.code)
            val append = resumeFrom > 0L && response.code == HTTP_PARTIAL
            var written = if (append) resumeFrom else 0L
            var reported = written
            response.body.byteStream().buffered().use { input ->
                FileOutputStream(part, append).buffered().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (written - reported >= PROGRESS_STEP_BYTES) {
                            reported = written
                            onProgress(written)
                        }
                    }
                }
            }
            if (written != spec.bytes) {
                throw IOException(spec.remotePath + " 大小不符：" + written + "/" + spec.bytes)
            }
            onProgress(written)
        }
        if (sha256(part) != spec.sha256.lowercase()) {
            part.delete()
            throw IOException(spec.remotePath + " 校验失败")
        }
        if (!part.renameTo(target)) throw IOException(spec.remotePath + " 落盘失败")
    }

    private fun publishDownloading(modelId: String, downloadedBytes: Long, totalBytes: Long) {
        transient[modelId] = ModelInstallState.Downloading(downloadedBytes, totalBytes)
        publish()
    }

    private fun publish() {
        _models.value = snapshot()
    }

    private fun snapshot(): List<LocalModelStatus> = ModelCatalog.packs.map { pack ->
        val state = transient[pack.model.id]
            ?: if (store.installed(pack)) ModelInstallState.Installed else ModelInstallState.NotInstalled
        LocalModelStatus(pack.model, state)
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

    private companion object {
        const val TAG = "ModelDownload"

        const val CONNECT_TIMEOUT_SECONDS = 15L

        /** 读超时按「多久没收到数据」计：单个文件近 200MB，套用接口那几秒超时会在弱网下反复中断。 */
        const val READ_TIMEOUT_SECONDS = 60L

        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_STEP_BYTES = 1L * 1024 * 1024
        const val HTTP_PARTIAL = 206

        val HEX = "0123456789abcdef".toCharArray()
    }
}
