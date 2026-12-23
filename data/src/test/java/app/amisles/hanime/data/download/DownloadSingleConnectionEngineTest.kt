package app.amisles.hanime.data.download

import app.amisles.hanime.core.common.util.NetworkClass
import app.amisles.hanime.domain.model.DownloadErrorCode
import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadTask
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import okhttp3.Call
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DownloadSingleConnectionEngineTest {

    private var server: HttpServer? = null

    @After
    fun tearDown() {
        server?.stop(0)
    }

    @Test
    fun `http 403 is thrown as HttpStatusException classified HTTP_REJECTED`() {
        val code = serveStatus(403)
        val error = runDownloadExpectFailure(code)
        assertEquals(403, (error as HttpStatusException).code)
        assertEquals(DownloadErrorCode.HTTP_REJECTED, classifyError(error))
    }

    @Test
    fun `http 503 is thrown as HttpStatusException classified HTTP_SERVER`() {
        val code = serveStatus(503)
        val error = runDownloadExpectFailure(code)
        assertEquals(503, (error as HttpStatusException).code)
        assertEquals(DownloadErrorCode.HTTP_SERVER, classifyError(error))
    }

    private fun serveStatus(statusCode: Int): Int {
        val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        httpServer.createContext("/video.mp4") { exchange ->
            exchange.sendResponseHeaders(statusCode, -1)
            exchange.close()
        }
        httpServer.start()
        server = httpServer
        return httpServer.address.port
    }

    private fun runDownloadExpectFailure(port: Int): Throwable {
        val updates = CopyOnWriteArrayList<String>()
        val host = fakeHost(updates)
        val file = java.io.File.createTempFile("dl-test", ".mp4")
        file.deleteOnExit()
        return try {
            runBlocking {
                host.downloadFileSingle(1, "http://127.0.0.1:$port/video.mp4", file.absolutePath, 0L)
            }
            fail("Expected download failure to throw instead of returning normally")
            throw IllegalStateException("unreachable")
        } catch (e: HttpStatusException) {
            assertTrue(updates.isEmpty())
            e
        }
    }

    private fun fakeHost(updates: MutableList<String>): DownloadTransferHost {
        val task = DownloadTask(
            id = 1,
            title = "t",
            quality = "720p",
            url = "http://127.0.0.1/video.mp4",
            filePath = "unused",
            status = DownloadStatus.DOWNLOADING,
            totalBytes = 10_000L
        )
        return object : DownloadTransferHost {
            override val client: OkHttpClient = OkHttpClient()
            override val connectionPermits = Semaphore(4)
            override val referer: String = "https://example.com/"
            override val singleConnectionFiles: MutableSet<String> = mutableSetOf()
            override fun currentNetworkClass(): NetworkClass = NetworkClass.WIFI
            override fun knownTotalBytes(taskId: Int): Long = task.totalBytes
            override fun effectiveParallelismCap(): Int = 1
            override fun markChunkedFile(taskId: Int) {}
            override fun clearChunkedMark(taskId: Int) {}
            override fun updateTask(taskId: Int, updater: (DownloadTask) -> DownloadTask) {
                updates += taskId.toString()
            }
            override fun trackCall(taskId: Int, call: Call) {}
            override fun untrackCall(taskId: Int, call: Call) {}
            override fun isTaskCancelled(taskId: Int): Boolean = false
        }
    }
}
