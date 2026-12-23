package app.amisles.hanime.data.playlist

import androidx.room.withTransaction
import app.amisles.hanime.data.local.database.CloudPlaylistDao
import app.amisles.hanime.data.local.database.FavoriteDatabase
import app.amisles.hanime.data.local.database.PlaylistMembershipDao
import app.amisles.hanime.data.local.database.PlaylistOutboxDao
import app.amisles.hanime.data.local.entity.CloudPlaylistEntity
import app.amisles.hanime.data.local.entity.PlaylistMembershipEntity
import app.amisles.hanime.data.local.entity.PlaylistOutboxEntity
import app.amisles.hanime.domain.model.CloudPlaylist
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomPlaylistLocalStore @Inject constructor(
    private val db: FavoriteDatabase,
    private val playlistDao: CloudPlaylistDao,
    private val membershipDao: PlaylistMembershipDao,
    private val outboxDao: PlaylistOutboxDao
) : PlaylistLocalStore {

    override suspend fun cachedPlaylists(userId: String): List<CloudPlaylist> =
        playlistDao.load(userId).map { CloudPlaylist(remoteId = it.remoteId, title = it.title) }

    override suspend fun upsertPlaylists(userId: String, playlists: List<CloudPlaylist>, updatedAt: Long) {
        if (playlists.isEmpty()) return
        playlistDao.upsertAll(
            playlists.map {
                CloudPlaylistEntity(
                    remoteId = it.remoteId,
                    title = it.title,
                    userId = userId,
                    updatedAt = updatedAt
                )
            }
        )
    }

    override suspend fun memberships(userId: String, videoId: String): List<PlaylistMembership> =
        membershipDao.load(userId, videoId).map {
            PlaylistMembership(
                videoId = it.videoId,
                target = it.target,
                saved = it.saved,
                dirty = it.dirty
            )
        }

    override suspend fun putMembership(
        userId: String,
        videoId: String,
        target: String,
        saved: Boolean,
        dirty: Boolean,
        updatedAt: Long
    ) {
        membershipDao.upsert(
            PlaylistMembershipEntity(
                userId = userId,
                videoId = videoId,
                target = target,
                saved = saved,
                updatedAt = updatedAt,
                dirty = dirty
            )
        )
    }

    override suspend fun saveLocalIntent(
        userId: String,
        videoId: String,
        target: String,
        desired: Boolean,
        updatedAt: Long
    ) {
        db.withTransaction {
            membershipDao.upsert(
                PlaylistMembershipEntity(
                    userId = userId,
                    videoId = videoId,
                    target = target,
                    saved = desired,
                    updatedAt = updatedAt,
                    dirty = true
                )
            )
            val updated = outboxDao.updateIntent(userId, videoId, target, desired, updatedAt)
            if (updated == 0) {
                outboxDao.insertIgnore(
                    PlaylistOutboxEntity(
                        userId = userId,
                        videoId = videoId,
                        target = target,
                        desired = desired,
                        createdAt = updatedAt
                    )
                )
            }
        }
    }

    override suspend fun dueEntries(userId: String, now: Long, limit: Int): List<PlaylistOutboxEntry> =
        outboxDao.due(userId, now, limit).map {
            PlaylistOutboxEntry(
                id = it.id,
                videoId = it.videoId,
                target = it.target,
                desired = it.desired,
                attempts = it.attempts
            )
        }

    override suspend fun completeSynced(
        userId: String,
        videoId: String,
        target: String,
        expectedDesired: Boolean,
        remoteSaved: Boolean,
        updatedAt: Long
    ): Boolean = db.withTransaction {
        val current = outboxDao.find(userId, videoId, target) ?: return@withTransaction false
        if (current.desired != expectedDesired) return@withTransaction false
        membershipDao.markSynced(userId, videoId, target, remoteSaved, updatedAt)
        outboxDao.removeById(current.id)
        true
    }

    override suspend fun postpone(entryId: Long, expectedDesired: Boolean, attempts: Int, nextAttemptAt: Long) {
        outboxDao.postpone(entryId, expectedDesired, attempts, nextAttemptAt)
    }

    override suspend fun pendingCount(userId: String): Int = outboxDao.pendingCount(userId)
}
