package app.amisles.hanime.data.repository

import app.amisles.hanime.data.local.database.SubtitleCueDao
import app.amisles.hanime.data.local.entity.toDomain
import app.amisles.hanime.data.local.entity.toEntity
import app.amisles.hanime.domain.model.SubtitleCue
import app.amisles.hanime.domain.repository.SubtitleRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SubtitleRepositoryImpl @Inject constructor(
    private val dao: SubtitleCueDao
) : SubtitleRepository {

    override suspend fun cues(videoId: String): List<SubtitleCue> =
        dao.getByVideo(videoId).map { it.toDomain() }

    override suspend fun hasCues(videoId: String): Boolean = dao.exists(videoId)

    override suspend fun replaceCues(videoId: String, cues: List<SubtitleCue>) {
        dao.deleteByVideo(videoId)
        if (cues.isNotEmpty()) dao.insertAll(cues.map { it.toEntity() })
    }

    override suspend fun clear(videoId: String) {
        dao.deleteByVideo(videoId)
    }
}
