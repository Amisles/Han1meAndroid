package app.amisles.hanime.feature.detail.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay

/** 会话级 A-B 循环：只在当前直链内有效，换片时由 [VideoPlayer] 随 mediaId 重置。 */
internal data class PlayerAbLoop(
    val startMs: Long = UNSET,
    val endMs: Long = UNSET
) {
    val hasStart: Boolean get() = startMs != UNSET

    val hasEnd: Boolean get() = endMs != UNSET

    val active: Boolean get() = hasStart && hasEnd && endMs > startMs

    companion object {
        const val UNSET = -1L

        /** 两点至少隔一秒：贴太近时每次越过 B 都会立刻回到 A，画面表现为卡住一帧。 */
        const val MIN_SPAN_MS = 1_000L
    }
}

// 轮询而非监听：播放器没有「位置变化」回调（进度条自己也是轮询），200ms 对循环足够精确
private const val AB_LOOP_CHECK_INTERVAL_MS = 200L

/** A-B 循环的执行端：越过 B 点就跳回 A 点。暂停时不跳，否则用户拖出区间就回不去。 */
@Composable
internal fun PlayerAbLoopEffect(exoPlayer: ExoPlayer, loop: PlayerAbLoop) {
    if (!loop.active) return
    LaunchedEffect(exoPlayer, loop.startMs, loop.endMs) {
        while (true) {
            delay(AB_LOOP_CHECK_INTERVAL_MS)
            if (!exoPlayer.isPlaying) continue
            if (exoPlayer.currentPosition >= loop.endMs) exoPlayer.seekTo(loop.startMs)
        }
    }
}
