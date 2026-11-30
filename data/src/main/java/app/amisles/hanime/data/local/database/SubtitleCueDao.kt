package app.amisles.hanime.data.local.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import app.amisles.hanime.data.local.entity.SubtitleCueEntity

@Dao
interface SubtitleCueDao {

    @Query("SELECT * FROM subtitle_cues WHERE videoId = :videoId ORDER BY startMs ASC")
    suspend fun getByVideo(videoId: String): List<SubtitleCueEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM subtitle_cues WHERE videoId = :videoId)")
    suspend fun exists(videoId: String): Boolean

    @Query("DELETE FROM subtitle_cues WHERE videoId = :videoId")
    suspend fun deleteByVideo(videoId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SubtitleCueEntity>)
}
