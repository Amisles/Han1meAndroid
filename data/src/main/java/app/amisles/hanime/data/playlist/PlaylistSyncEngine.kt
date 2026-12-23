package app.amisles.hanime.data.playlist

import app.amisles.hanime.domain.model.CloudPlaylist
import app.amisles.hanime.domain.model.VideoSaveOptions
import app.amisles.hanime.domain.result.AppException
import app.amisles.hanime.domain.result.DomainError
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

fun interface PlaylistClock {
    fun now(): Long
}

@Singleton
class PlaylistSyncEngine @Inject constructor(
    private val store: PlaylistLocalStore,
    private val remote: PlaylistRemote,
    private val clock: PlaylistClock,
    private val tokens: PlaylistTokenStore
) {

    private val flushMutex = Mutex()

    val hasToken: Boolean get() = tokens.read().isNotBlank()

    fun rememberToken(token: String) {
        if (token.isBlank() || token == tokens.read()) return
        tokens.write(token)
    }

    suspend fun cacheOptions(userId: String, options: VideoSaveOptions) {
        rememberToken(options.csrfToken)
        if (userId.isBlank() || options.videoId.isBlank() || options.options.isEmpty()) return
        store.upsertPlaylists(
            userId = userId,
            playlists = options.favoriteOptions.map { CloudPlaylist(it.target, it.title) },
            updatedAt = clock.now()
        )
        val known = store.memberships(userId, options.videoId).associateBy { it.target }
        val present = options.options.map { it.target }.toSet()
        known.values
            .filter { it.saved && !it.dirty && it.target !in present }
            .forEach {
                store.putMembership(
                    userId = userId,
                    videoId = options.videoId,
                    target = it.target,
                    saved = false,
                    dirty = false,
                    updatedAt = clock.now()
                )
            }
        options.options.forEach { option ->
            if (known[option.target]?.dirty == true) return@forEach
            store.putMembership(
                userId = userId,
                videoId = options.videoId,
                target = option.target,
                saved = option.selected,
                dirty = false,
                updatedAt = clock.now()
            )
        }
    }

    suspend fun syncFromWatchPage(userId: String, options: VideoSaveOptions) {
        cacheOptions(userId, options)
        if (userId.isNotBlank()) flush(userId)
    }

    suspend fun setSaved(userId: String, videoId: String, target: String, saved: Boolean) {
        if (userId.isBlank() || videoId.isBlank() || target.isBlank()) return
        store.saveLocalIntent(userId, videoId, target, saved, clock.now())
    }

    suspend fun createAndSave(
        userId: String,
        videoId: String,
        title: String,
        description: String
    ): CloudPlaylist {
        val token = requiredToken()
        val created = remote.createPlaylist(videoId, title, description, token)
        rememberToken(created.csrfToken)
        val playlist = CloudPlaylist(remoteId = created.remoteId, title = created.title)
        store.upsertPlaylists(userId, listOf(playlist), clock.now())
        store.putMembership(
            userId = userId,
            videoId = videoId,
            target = created.remoteId,
            saved = true,
            dirty = false,
            updatedAt = clock.now()
        )
        return playlist
    }

    suspend fun flush(userId: String, limit: Int = DEFAULT_BATCH): Int {
        if (userId.isBlank()) return 0
        return flushMutex.withLock {
            // 站点只在页面里下发 CSRF Token：本地没有时必须现取一次，否则队列永远发不出去
            if (!hasToken) rememberToken(runCatching { remote.fetchToken() }.getOrDefault(""))
            var sent = 0
            while (true) {
                val token = tokens.read().takeIf { it.isNotBlank() } ?: break
                val due = store.dueEntries(userId, clock.now(), limit)
                if (due.isEmpty()) break
                var progressed = false
                for (entry in due) {
                    runCatching { remote.setSaved(entry.videoId, entry.target, entry.desired, token) }
                        .onSuccess { result ->
                            rememberToken(result.csrfToken)
                            progressed = true
                            if (store.completeSynced(
                                    userId,
                                    entry.videoId,
                                    entry.target,
                                    entry.desired,
                                    result.saved,
                                    clock.now()
                                )
                            ) {
                                sent++
                            }
                        }
                        .onFailure {
                            val attempts = entry.attempts + 1
                            store.postpone(
                                entry.id,
                                entry.desired,
                                attempts,
                                clock.now() + retryDelayMillis(attempts)
                            )
                        }
                }
                if (!progressed) break
            }
            sent
        }
    }

    suspend fun pendingCount(userId: String): Int =
        if (userId.isBlank()) 0 else store.pendingCount(userId)

    private fun requiredToken(): String =
        tokens.read().takeIf { it.isNotBlank() } ?: throw AppException(DomainError.CSRF_MISSING)

    companion object {
        private const val DEFAULT_BATCH = 16
        private const val MAX_RETRY_DELAY_MILLIS = 5 * 60_000L

        fun retryDelayMillis(attempts: Int): Long {
            val shift = (attempts - 1).coerceIn(0, 10)
            return (1_000L shl shift).coerceAtMost(MAX_RETRY_DELAY_MILLIS)
        }
    }
}