package app.amisles.hanime.feature.detail.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import app.amisles.hanime.domain.model.SubtitleCue
import kotlinx.coroutines.delay

// 100ms 的轮询精度足够对齐字幕，又不至于每帧都读播放器位置
internal const val SUBTITLE_POSITION_POLL_MS = 100L

/**
 * 译文叠加层：按播放位置取当前句，固定贴在画面下方。
 *
 * 只画译文，不画原文 —— 站点字幕是烧进画面的，同屏再叠一行日文只会更挤；
 * 位置避开放映区底部的控制栏，控件显示与否不影响字幕。
 */
@Composable
internal fun SubtitleOverlay(
    exoPlayer: ExoPlayer,
    cues: List<SubtitleCue>,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    if (!visible || cues.isEmpty()) return
    var positionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
            delay(SUBTITLE_POSITION_POLL_MS)
        }
    }
    val cue = remember(cues, positionMs) { cues.cueAt(positionMs) } ?: return
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Text(
            text = cue.translatedText,
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
