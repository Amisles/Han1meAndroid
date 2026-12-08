package app.amisles.hanime.feature.download

import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadTask
import app.amisles.hanime.domain.model.TranslationStatus
import app.amisles.hanime.domain.model.VideoTranslationJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadListProjectionTest {

    @Test
    fun `groups collect every status exactly once`() {
        val groups = groupDownloadTasks(
            listOf(
                task(1, DownloadStatus.DOWNLOADING),
                task(2, DownloadStatus.PENDING),
                task(3, DownloadStatus.PAUSED),
                task(4, DownloadStatus.FAILED),
                task(5, DownloadStatus.COMPLETED)
            )
        )
        assertEquals(listOf(1, 2), groups.downloading.map { it.id })
        assertEquals(listOf(3), groups.paused.map { it.id })
        assertEquals(listOf(4), groups.failed.map { it.id })
        assertEquals(listOf(5), groups.completed.map { it.id })
    }

    @Test
    fun `filter search and sort produce a flat list`() {
        val tasks = listOf(
            task(1, DownloadStatus.COMPLETED, "Alpha", total = 100),
            task(2, DownloadStatus.DOWNLOADING, "Beta", total = 300),
            task(3, DownloadStatus.COMPLETED, "Gamma", total = 200)
        )
        val projection = projection(tasks, DownloadFilter.COMPLETED, DownloadSort.SIZE, "")
        assertFalse(projection.grouped)
        assertEquals(listOf(3, 1), projection.visibleTasks.map { it.id })

        val searched = projection(tasks, DownloadFilter.ALL, DownloadSort.NAME, "a")
        assertEquals(listOf(1, 2, 3), searched.visibleTasks.map { it.id })
        assertEquals(setOf(1, 3), projection.selectableIds())
    }

    @Test
    fun `default query keeps grouped order`() {
        val projection = projection(
            listOf(task(2, DownloadStatus.COMPLETED), task(1, DownloadStatus.DOWNLOADING)),
            DownloadFilter.ALL,
            DownloadSort.ADDED,
            " "
        )
        assertTrue(projection.grouped)
        assertEquals(listOf(2, 1), projection.visibleTasks.map { it.id })
    }

    @Test
    fun `highlight index follows grouped headers`() {
        val projection = projection(
            listOf(
                task(1, DownloadStatus.DOWNLOADING),
                task(2, DownloadStatus.FAILED),
                task(3, DownloadStatus.COMPLETED)
            ),
            DownloadFilter.ALL,
            DownloadSort.ADDED,
            ""
        )
        assertEquals(2, projection.highlightIndex(1, leadingItems = 1))
        assertEquals(4, projection.highlightIndex(2, leadingItems = 1))
        assertEquals(6, projection.highlightIndex(3, leadingItems = 1))
    }

    @Test
    fun `translation states separate in-progress from finished`() {
        val tasks = listOf(
            task(1, DownloadStatus.COMPLETED),
            task(2, DownloadStatus.COMPLETED),
            task(3, DownloadStatus.COMPLETED)
        )
        val jobs = mapOf(
            "v1" to VideoTranslationJob(
                videoId = "v1",
                title = "Task 1",
                status = TranslationStatus.RUNNING
            ),
            "v2" to VideoTranslationJob(
                videoId = "v2",
                title = "Task 2",
                status = TranslationStatus.COMPLETED
            )
        )
        val states = downloadTranslationStates(
            tasks = tasks,
            jobs = jobs,
            translatedPaths = setOf(tasks[1].filePath, tasks[2].filePath)
        )

        assertEquals(DownloadTranslationState.TRANSLATING, states[tasks[0].filePath])
        assertEquals(DownloadTranslationState.TRANSLATED, states[tasks[1].filePath])
        assertEquals(DownloadTranslationState.TRANSLATED, states[tasks[2].filePath])
        assertEquals(
            listOf(1),
            projection(tasks, DownloadFilter.TRANSLATING, DownloadSort.ADDED, "", states)
                .visibleTasks.map { it.id }
        )
        assertEquals(
            listOf(3, 2),
            projection(tasks, DownloadFilter.TRANSLATED, DownloadSort.ADDED, "", states)
                .visibleTasks.map { it.id }
        )
    }

    @Test
    fun `translated filter survives a restart without any job`() {
        val tasks = listOf(task(1, DownloadStatus.COMPLETED), task(2, DownloadStatus.COMPLETED))
        val states = downloadTranslationStates(
            tasks = tasks,
            jobs = emptyMap(),
            translatedPaths = setOf(tasks[0].filePath)
        )

        assertEquals(
            listOf(1),
            projection(tasks, DownloadFilter.TRANSLATED, DownloadSort.ADDED, "", states)
                .visibleTasks.map { it.id }
        )
    }

    private fun projection(
        tasks: List<DownloadTask>,
        filter: DownloadFilter,
        sort: DownloadSort,
        query: String,
        translationStates: Map<String, DownloadTranslationState> = emptyMap()
    ): DownloadListProjection {
        val groups = groupDownloadTasks(tasks)
        val ids = orderDownloadTaskIds(
            downloadOrderKeys(tasks, sort, translationStates),
            filter,
            sort,
            query
        )
        return DownloadListProjection(
            groups = groups,
            visibleTasks = ids.mapNotNull { groups.byId[it] },
            grouped = filter == DownloadFilter.ALL && sort == DownloadSort.ADDED && query.isBlank()
        )
    }

    private fun task(
        id: Int,
        status: DownloadStatus,
        title: String = "Task $id",
        total: Long = 0
    ) = DownloadTask(
        id = id,
        title = title,
        quality = "1080p",
        url = "u$id",
        status = status,
        totalBytes = total,
        filePath = "/downloads/p$id.mp4",
        videoId = "v$id"
    )
}
