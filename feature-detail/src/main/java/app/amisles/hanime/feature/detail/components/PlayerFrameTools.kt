package app.amisles.hanime.feature.detail.components

import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.roundToLong

// 站点未在清单里给出帧率时的折算值：宁可少走一点，也不要一次跨过两帧
private const val FALLBACK_FRAME_RATE = 30f

internal fun videoFrameDurationMs(player: Player): Long {
    val format = player.currentTracks.groups
        .firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        ?.let { group -> if (group.length > 0) group.getTrackFormat(0) else null }
    val rate = format?.frameRate ?: 0f
    val fps = if (rate in 1f..240f) rate else FALLBACK_FRAME_RATE
    return (1000f / fps).roundToLong().coerceAtLeast(1L)
}

/** 逐帧步进：播放中先暂停，否则画面立刻越过刚停下的那一帧。 */
internal fun stepFrame(player: Player, forward: Boolean) {
    if (player.isPlaying) player.pause()
    val frameMs = videoFrameDurationMs(player)
    val duration = player.duration
    val upperBound = if (duration > 0L) duration - 1L else Long.MAX_VALUE
    val target = player.currentPosition + if (forward) frameMs else -frameMs
    player.seekTo(target.coerceIn(0L, upperBound))
}
