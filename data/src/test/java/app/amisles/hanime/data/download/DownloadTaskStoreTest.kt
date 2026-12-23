package app.amisles.hanime.data.download

import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadTask
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTaskStoreTest {

    @Test
    fun `adoptCeiling never rewinds counter and concurrent ids stay unique`() {
        val store = DownloadTaskStore()
        store.adoptCeiling(10)
        assertEquals(11, store.nextId())
        store.adoptCeiling(5)
        assertEquals(12, store.nextId())

        val issued = Collections.synchronizedSet(mutableSetOf<Int>())
        val start = CountDownLatch(1)
        val threads = (1..8).map {
            thread {
                start.await()
                repeat(200) { issued += store.nextId() }
            }
        }
        store.adoptCeiling(50)
        start.countDown()
        threads.forEach { it.join(2_000) }

        assertEquals(1_600, issued.size)
        assertTrue(issued.all { it > 12 })
    }

    @Test
    fun `mergeReloadSnapshot preserves concurrent insert update and delete without resurrecting`() {
        val store = DownloadTaskStore()
        store.tasksById[1] = task(1, title = "old-1")
        store.tasksById[2] = task(2, title = "to-delete")
        store.tasksById[3] = task(3, title = "to-update")
        store.tasksById[4] = task(4, title = "removed-by-import")

        val before = store.tasksById.toMap()

        store.tasksById.remove(2)
        store.tasksById[3] = task(3, title = "local-new-3")
        store.tasksById[9] = task(9, title = "concurrent-new")

        val fromDb = listOf(
            task(1, title = "imported-1"),
            task(2, title = "stale-2-from-db"),
            task(3, title = "stale-3-from-db")
        )
        store.mergeReloadSnapshot(before, fromDb)

        assertEquals(setOf(1, 3, 9), store.tasksById.keys)
        assertEquals("imported-1", store.tasksById[1]?.title)
        assertEquals("local-new-3", store.tasksById[3]?.title)
        assertEquals("concurrent-new", store.tasksById[9]?.title)
        assertEquals(store.tasksById.values.sortedByDescending { it.id }, store.tasks.value)
    }

    @Test
    fun `import barrier blocks callers until endImportSuspend or failure release`() = runBlocking {
        val store = DownloadTaskStore()
        store.beginImportSuspend()
        var passed = false

        val waiter = Thread {
            runBlocking {
                store.awaitImportBarrier()
                passed = true
            }
        }
        waiter.start()
        delay(80)
        assertFalse(passed)

        store.endImportSuspend()
        waiter.join(1_000)
        assertTrue(passed)
    }

    private fun task(id: Int, title: String): DownloadTask = DownloadTask(
        id = id,
        title = title,
        quality = "1080p",
        url = "https://cdn.example.com/video.mp4",
        filePath = "/tmp/$id.mp4",
        status = DownloadStatus.PAUSED
    )
}
