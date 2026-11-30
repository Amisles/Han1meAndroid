package app.amisles.hanime.domain.repository

import app.amisles.hanime.domain.model.SubtitleCue

/**
 * 字幕仓库：按视频保存「原文 + 译文」的时间轴，供播放器叠加层直接读取。
 *
 * 一条视频的字幕整体替换而不是逐条合并：重新听译后的时间轴与旧数据无法对齐，
 * 混在一起只会出现重叠与跳字。
 */
interface SubtitleRepository {

    suspend fun cues(videoId: String): List<SubtitleCue>

    suspend fun hasCues(videoId: String): Boolean

    suspend fun replaceCues(videoId: String, cues: List<SubtitleCue>)

    suspend fun clear(videoId: String)
}
