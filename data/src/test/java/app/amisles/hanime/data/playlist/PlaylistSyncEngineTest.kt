package app.amisles.hanime.data.playlist

import app.amisles.hanime.domain.result.DomainError
import app.amisles.hanime.domain.result.AppException
import app.amisles.hanime.domain.model.CloudPlaylist
import app.amisles.hanime.domain.model.CreatedPlaylist
import app.amisles.hanime.domain.model.PlaylistSaveOption
import app.amisles.hanime.domain.model.PlaylistSaveResult
import app.amisles.hanime.domain.model.PlaylistTargets
import app.amisles.hanime.domain.model.VideoSaveOptions
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSyncEngineTest {

    private val store = FakeStore()
    private val remote = FakeRemote()
    private val tokens = FakeTokenStore()
    private var now = 1_000L
    private val engine = PlaylistSyncEngine(store, remote, PlaylistClock { now }, tokens)

    private val options = VideoSaveOptions(
        videoId = "409004",
        csrfToken = "page_token",
        options = listOf(
            PlaylistSaveOption(PlaylistTargets.WATCH_LATER, "稍后观看", true, true),
            PlaylistSaveOption("1055606", "test", false, true),
            PlaylistSaveOption("1055655", "test2", false, false)
        )
    )

    @Test
    fun `cacheOptions stores playlists and memberships and remembers token`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)

        assertEquals(listOf("test", "test2"), store.cachedPlaylists("u1").map { it.title })
        val memberships = store.memberships("u1", "409004").associateBy { it.target }
        assertEquals(3, memberships.size)
        assertTrue(memberships.getValue(PlaylistTargets.WATCH_LATER).saved)
        assertTrue(memberships.getValue("1055606").saved)
        assertFalse(memberships.getValue("1055655").saved)
        assertFalse(memberships.getValue("1055606").dirty)
        assertTrue(engine.hasToken)
    }

    @Test
    fun `cacheOptions keeps locally pending membership`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)
        engine.setSaved("u1", "409004", "1055606", false)

        engine.cacheOptions("u1", options)

        val membership = store.memberships("u1", "409004").first { it.target == "1055606" }
        assertFalse(membership.saved)
        assertTrue(membership.dirty)
    }

    @Test
    fun `setSaved coalesces repeated intents for one target`() = kotlinx.coroutines.runBlocking {
        engine.setSaved("u1", "409004", "1055606", true)
        engine.setSaved("u1", "409004", "1055606", false)

        assertEquals(1, engine.pendingCount("u1"))
        assertFalse(store.outbox.first().entry.desired)
    }

    @Test
    fun `flush pushes pending entries and marks them synced`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)
        engine.setSaved("u1", "409004", "1055606", false)
        engine.setSaved("u1", "409004", PlaylistTargets.WATCH_LATER, false)

        val sent = engine.flush("u1")

        assertEquals(2, sent)
        assertEquals(0, engine.pendingCount("u1"))
        assertEquals(listOf("1055606", PlaylistTargets.WATCH_LATER), remote.calls.map { it.second })
        val memberships = store.memberships("u1", "409004").associateBy { it.target }
        assertFalse(memberships.getValue("1055606").saved)
        assertFalse(memberships.getValue("1055606").dirty)
    }

    @Test
    fun `cacheOptions clears membership that disappeared from the site snapshot`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)

        val withoutTest = options.copy(options = options.options.filterNot { it.target == "1055606" })
        engine.cacheOptions("u1", withoutTest)

        val membership = store.memberships("u1", "409004").first { it.target == "1055606" }
        assertFalse(membership.saved)
        assertFalse(membership.dirty)
    }

    @Test
    fun `cacheOptions keeps pending removal even when the snapshot still lists it`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)
        engine.setSaved("u1", "409004", "1055606", false)

        engine.cacheOptions("u1", options)

        val membership = store.memberships("u1", "409004").first { it.target == "1055606" }
        assertFalse(membership.saved)
        assertTrue(membership.dirty)
        assertEquals(1, engine.pendingCount("u1"))
    }

    @Test
    fun `syncFromWatchPage flushes pending intents after refreshing the snapshot`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)
        engine.setSaved("u1", "409004", "1055606", false)

        engine.syncFromWatchPage("u1", options)

        assertEquals(0, engine.pendingCount("u1"))
        assertEquals(listOf("1055606"), remote.calls.map { it.second })
        assertFalse(remote.calls.single().third)
        assertFalse(store.memberships("u1", "409004").first { it.target == "1055606" }.saved)
    }

    @Test
    fun `flush does nothing without a token`() = kotlinx.coroutines.runBlocking {
        engine.setSaved("u1", "409004", "1055606", true)

        assertEquals(0, engine.flush("u1"))
        assertEquals(1, engine.pendingCount("u1"))
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `flush fetches a page token when none is stored`() = kotlinx.coroutines.runBlocking {
        engine.setSaved("u1", "409004", "1055606", true)
        remote.pageToken = "page_token"

        assertEquals(1, engine.flush("u1"))
        assertEquals("page_token", remote.lastToken)
        assertEquals(0, engine.pendingCount("u1"))
    }

    @Test
    fun `flush keeps entries and backs off when the site rejects`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)
        engine.setSaved("u1", "409004", "1055606", true)
        remote.fail = true

        val sent = engine.flush("u1")

        assertEquals(0, sent)
        assertEquals(1, engine.pendingCount("u1"))
        assertEquals(1, store.outbox.first().entry.attempts)
        assertEquals(1, remote.calls.size)
    }

    @Test
    fun `failed flush does not resend before backoff expires`() = kotlinx.coroutines.runBlocking {
        engine.rememberToken("page_token")
        engine.setSaved("u1", "409004", "1055606", true)
        remote.fail = true

        engine.flush("u1")
        assertEquals(1, remote.calls.size)

        engine.flush("u1")
        assertEquals(1, remote.calls.size)
        assertEquals(1, engine.pendingCount("u1"))

        now += 1_000L
        remote.fail = false
        assertEquals(1, engine.flush("u1"))
        assertEquals(2, remote.calls.size)
        assertEquals(0, engine.pendingCount("u1"))
    }

    @Test
    fun `in-flight success does not overwrite or complete a newer opposite intent`() = kotlinx.coroutines.runBlocking {
        engine.rememberToken("page_token")
        engine.setSaved("u1", "409004", "1055606", true)
        val seenBeforeSecond = mutableListOf<PlaylistMembership>()
        remote.beforeRespond = { callIndex ->
            if (callIndex == 1) {
                engine.setSaved("u1", "409004", "1055606", false)
            } else if (callIndex == 2) {
                seenBeforeSecond += store.memberships("u1", "409004")
            }
        }

        val sent = engine.flush("u1")

        assertEquals(listOf(true, false), remote.calls.map { it.third })
        assertEquals(1, seenBeforeSecond.size)
        assertFalse(seenBeforeSecond.single().saved)
        assertTrue(seenBeforeSecond.single().dirty)
        assertEquals(0, engine.pendingCount("u1"))
        assertEquals(1, sent)
        val finalMembership = store.memberships("u1", "409004").single()
        assertFalse(finalMembership.saved)
        assertFalse(finalMembership.dirty)
    }

    @Test
    fun `in-flight success keeps newer intent in outbox when subsequent push fails`() = kotlinx.coroutines.runBlocking {
        engine.rememberToken("page_token")
        engine.setSaved("u1", "409004", "1055606", true)
        remote.beforeRespond = { callIndex ->
            when (callIndex) {
                1 -> engine.setSaved("u1", "409004", "1055606", false)
                2 -> throw java.io.IOException("second push failed")
            }
        }

        engine.flush("u1")

        assertEquals(1, engine.pendingCount("u1"))
        assertFalse(store.outbox.first().entry.desired)
        val membership = store.memberships("u1", "409004").single()
        assertFalse(membership.saved)
        assertTrue(membership.dirty)
    }

    @Test
    fun `concurrent flushes are serialized without duplicate remote sends`() = kotlinx.coroutines.runBlocking {
        engine.rememberToken("page_token")
        engine.setSaved("u1", "409004", "1055606", true)
        engine.setSaved("u1", "409004", PlaylistTargets.WATCH_LATER, false)
        engine.setSaved("u1", "409004", "1055655", true)
        remote.delayMs = 20

        val totals = coroutineScope {
            (1..4).map {
                async(Dispatchers.Default) { engine.flush("u1") }
            }.awaitAll().sum()
        }

        assertEquals(3, remote.calls.size)
        assertEquals(3, totals)
        assertEquals(1, remote.maxConcurrentCalls)
        assertEquals(0, engine.pendingCount("u1"))
    }

    @Test
    fun `createAndSave registers the new playlist and marks the video saved`() = kotlinx.coroutines.runBlocking {
        engine.cacheOptions("u1", options)

        val created = engine.createAndSave("u1", "409004", "test2", "1223231313")

        assertEquals(CloudPlaylist("1055655", "test2"), created)
        assertTrue(store.cachedPlaylists("u1").any { it.remoteId == "1055655" })
        val membership = store.memberships("u1", "409004").first { it.target == "1055655" }
        assertTrue(membership.saved)
        assertFalse(membership.dirty)

        engine.setSaved("u1", "409004", "1055606", true)
        engine.flush("u1")
        assertEquals("server_token", remote.lastToken)
    }

    @Test
    fun `createAndSave requires a csrf token`() {
        val error = assertThrows(AppException::class.java) {
            kotlinx.coroutines.runBlocking { engine.createAndSave("u1", "409004", "test2", "") }
        }

        assertEquals(DomainError.CSRF_MISSING, error.code)
    }

    @Test
    fun `csrf token is persisted and restored by a fresh engine`() {
        engine.rememberToken("persisted_token")

        val restored = PlaylistSyncEngine(store, remote, PlaylistClock { now }, tokens)

        assertTrue(restored.hasToken)
        assertEquals("persisted_token", tokens.token)
    }

    @Test
    fun `retry delay grows and is capped`() {
        assertEquals(1_000L, PlaylistSyncEngine.retryDelayMillis(1))
        assertEquals(2_000L, PlaylistSyncEngine.retryDelayMillis(2))
        assertEquals(5 * 60_000L, PlaylistSyncEngine.retryDelayMillis(20))
    }

    private class FakeStore : PlaylistLocalStore {

        data class Row(
            val entry: PlaylistOutboxEntry,
            val userId: String,
            val createdAt: Long,
            val nextAttemptAt: Long = 0L
        )

        private val playlists = mutableMapOf<Pair<String, String>, CloudPlaylist>()
        private val memberships = mutableMapOf<Triple<String, String, String>, PlaylistMembership>()
        val outbox = mutableListOf<Row>()
        private var nextId = 1L

        override suspend fun cachedPlaylists(userId: String): List<CloudPlaylist> = synchronized(this) {
            playlists.filterKeys { it.first == userId }.values.toList()
        }

        override suspend fun upsertPlaylists(userId: String, playlists: List<CloudPlaylist>, updatedAt: Long) {
            synchronized(this) {
                playlists.forEach { this.playlists[userId to it.remoteId] = it }
            }
        }

        override suspend fun memberships(userId: String, videoId: String): List<PlaylistMembership> = synchronized(this) {
            memberships.filterKeys { it.first == userId && it.second == videoId }.values.toList()
        }

        override suspend fun putMembership(
            userId: String,
            videoId: String,
            target: String,
            saved: Boolean,
            dirty: Boolean,
            updatedAt: Long
        ) {
            synchronized(this) {
                memberships[Triple(userId, videoId, target)] = PlaylistMembership(videoId, target, saved, dirty)
            }
        }

        override suspend fun saveLocalIntent(
            userId: String,
            videoId: String,
            target: String,
            desired: Boolean,
            updatedAt: Long
        ) {
            synchronized(this) {
                memberships[Triple(userId, videoId, target)] = PlaylistMembership(videoId, target, desired, true)
                val index = outbox.indexOfFirst {
                    it.userId == userId && it.entry.videoId == videoId && it.entry.target == target
                }
                if (index >= 0) {
                    val row = outbox[index]
                    outbox[index] = row.copy(
                        entry = row.entry.copy(desired = desired, attempts = 0),
                        createdAt = updatedAt,
                        nextAttemptAt = 0L
                    )
                } else {
                    outbox += Row(
                        PlaylistOutboxEntry(nextId++, videoId, target, desired, 0),
                        userId,
                        createdAt = updatedAt
                    )
                }
            }
        }

        override suspend fun dueEntries(userId: String, now: Long, limit: Int): List<PlaylistOutboxEntry> =
            synchronized(this) {
                outbox.filter { it.userId == userId && it.nextAttemptAt <= now }
                    .sortedBy { it.createdAt }
                    .take(limit)
                    .map { it.entry }
            }

        override suspend fun completeSynced(
            userId: String,
            videoId: String,
            target: String,
            expectedDesired: Boolean,
            remoteSaved: Boolean,
            updatedAt: Long
        ): Boolean = synchronized(this) {
            val row = outbox.firstOrNull {
                it.userId == userId && it.entry.videoId == videoId && it.entry.target == target
            } ?: return@synchronized false
            if (row.entry.desired != expectedDesired) return@synchronized false
            val key = Triple(userId, videoId, target)
            memberships[key]?.let { memberships[key] = it.copy(saved = remoteSaved, dirty = false) }
            outbox.removeAll { it.entry.id == row.entry.id }
            true
        }

        override suspend fun postpone(entryId: Long, expectedDesired: Boolean, attempts: Int, nextAttemptAt: Long) {
            synchronized(this) {
                val index = outbox.indexOfFirst { it.entry.id == entryId && it.entry.desired == expectedDesired }
                if (index >= 0) {
                    outbox[index] = outbox[index].copy(
                        entry = outbox[index].entry.copy(attempts = attempts),
                        nextAttemptAt = nextAttemptAt
                    )
                }
            }
        }

        override suspend fun pendingCount(userId: String): Int = synchronized(this) {
            outbox.count { it.userId == userId }
        }
    }

    private class FakeTokenStore : PlaylistTokenStore {
        var token: String = ""

        override fun read(): String = token

        override fun write(token: String) {
            this.token = token
        }
    }

    private class FakeRemote : PlaylistRemote {

        val calls = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, Boolean>>())
        @Volatile var fail = false
        @Volatile var token = "server_token"
        @Volatile var pageToken: String = ""
        @Volatile var lastToken: String = ""
        @Volatile var delayMs: Long = 0L
        var beforeRespond: (suspend (Int) -> Unit)? = null
        private val activeCalls = java.util.concurrent.atomic.AtomicInteger(0)
        @Volatile var maxConcurrentCalls: Int = 0

        override suspend fun setSaved(
            videoId: String,
            target: String,
            saved: Boolean,
            csrfToken: String
        ): PlaylistSaveResult {
            val currentActive = activeCalls.incrementAndGet()
            if (currentActive > maxConcurrentCalls) maxConcurrentCalls = currentActive
            try {
                lastToken = csrfToken
                val callIndex = synchronized(calls) {
                    calls += Triple(videoId, target, saved)
                    calls.size
                }
                if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
                beforeRespond?.invoke(callIndex)
                if (fail) throw IOException("save failed")
                return PlaylistSaveResult(saved = saved, csrfToken = token)
            } finally {
                activeCalls.decrementAndGet()
            }
        }

        override suspend fun createPlaylist(
            videoId: String,
            title: String,
            description: String,
            csrfToken: String
        ): CreatedPlaylist {
            lastToken = csrfToken
            return CreatedPlaylist(remoteId = "1055655", title = title, csrfToken = token)
        }

        override suspend fun fetchToken(): String = pageToken
    }
}
