package app.amisles.hanime.feature.detail

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.core.ui.theme.currentWindowSizeInfo
import app.amisles.hanime.feature.detail.components.VideoPlayer
import app.amisles.hanime.feature.detail.components.formatTime
import java.io.File
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * 本地视频播放页：播放已下载到本机的文件，不依赖任何外部播放器应用。
 *
 * 播放器布局复用详情页的 [VideoPlayer]（控件、手势、倍速菜单、画中画等），故横屏自动全屏与
 * 点按钮全屏两项行为与详情页一致——本页只需持有 `isFullscreen` 状态并转成回调。
 *
 * 与详情页的差异：播放器占满整屏并垂直居中；无连播（连播开关仍读写全局偏好，与详情页同源）；
 * 平板不启用「横屏自动全屏」（横持属常态握持会误触发），但全屏按钮照常可用。
 *
 * 页面为沉浸式：不预留底部导航栏与系统栏内边距，播放器相对整屏居中，返回按钮以叠加方式绘制。
 * 文件不存在时（被清理或删除）不起播，直接给出占位提示。
 */
@Composable
fun LocalPlayerScreen(
    filePath: String?,
    onBackClick: () -> Unit = {},
    onNavigateHome: () -> Unit = {}
) {
    val appPrefs = LocalAppPreferences.current
    val context = LocalContext.current
    val viewModel: LocalPlaybackViewModel = hiltViewModel()
    val playbackState by viewModel.state.collectAsStateWithLifecycle()
    val autoPlayNext by appPrefs.autoPlayNextFlow.collectAsStateWithLifecycle()
    val loopPlayback by appPrefs.loopPlaybackFlow.collectAsStateWithLifecycle()
    val longPressBoostSpeed by appPrefs.longPressBoostSpeedFlow.collectAsStateWithLifecycle()
    val doubleTapSeek by appPrefs.doubleTapSeekFlow.collectAsStateWithLifecycle()
    val sizeInfo = currentWindowSizeInfo()
    var isPlayerFullscreen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(filePath) { filePath?.let { viewModel.bind(it) } }

    // 与详情页同理：不能在组合期同步构建播放器，否则整段构建压在页面首帧上
    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    LaunchedEffect(Unit) {
        val player = ExoPlayerFactory.buildLocalVideoPlayer(context, appPrefs.antiHotlinkReferer).apply {
            // 沿用详情页持久化的倍速偏好；读 StateFlow 缓存值，避免同步解密
            setPlaybackSpeed(appPrefs.playbackSpeedFlow.value)
        }
        // 构建期间页面可能已离开组合（快速返回）：此时无人持有该播放器，就地释放
        if (!currentCoroutineContext().isActive) {
            player.release()
            return@LaunchedEffect
        }
        exoPlayer = player
    }

    val playable = remember(filePath, playbackState.playable) {
        playbackState.playable && !filePath.isNullOrEmpty() && File(filePath).exists()
    }

    // 装载本地文件。必须等续播点读到再 prepare：VideoPlayer 只在 READY 时应用续播，
    // 先就绪会让首次跳转被跳过，表现为「离线播放从不续播」。
    LaunchedEffect(filePath, playable, exoPlayer, playbackState.ready, playbackState.subtitlePath) {
        val path = filePath
        val player = exoPlayer
        if (!playbackState.ready || player == null || !playable || path.isNullOrEmpty()) return@LaunchedEffect
        val subtitlePath = playbackState.subtitlePath
        player.setMediaItem(localMediaItem(path, subtitlePath))
        if (subtitlePath.isNotEmpty()) {
            // 侧挂字幕是唯一文本轨，不显式声明语种与「允许未定语种」时默认轨道选择器不会自动选中
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setPreferredTextLanguage(Locale.CHINESE.language)
                .setSelectUndeterminedTextLanguage(true)
                .build()
        }
        player.prepare()
        player.play()
    }

    LaunchedEffect(exoPlayer, playbackState.ready) {
        val player = exoPlayer ?: return@LaunchedEffect
        while (isActive) {
            delay(5_000L)
            if (player.isPlaying) viewModel.saveProgress(player.currentPosition, player.duration)
        }
    }

    LaunchedEffect(playbackState.ready, playbackState.resumePositionMs) {
        if (!playbackState.ready || playbackState.resumePositionMs <= 5_000L) return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = context.getString(
                R.string.detail_resume_hint,
                formatTime(playbackState.resumePositionMs)
            ),
            actionLabel = context.getString(R.string.detail_resume_restart),
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            exoPlayer?.seekTo(0L)
        }
    }

    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        if (player == null) {
            // 播放器尚未就绪：无可释放。此分支同时保证 DisposableEffect 一定有返回值。
            onDispose { }
        } else {
            // 同步释放：延后一帧的 post 在宿主提前销毁时会丢失，导致播放器与解码器泄漏
            onDispose {
                viewModel.saveFinalProgress(player.currentPosition, player.duration)
                releasePlayerSafely(player)
            }
        }
    }

    // 全屏时返回键先退出全屏，而不是直接退出本页（与详情页同一处理）
    BackHandler(enabled = isPlayerFullscreen) { isPlayerFullscreen = false }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!playable) {
            // 文件不存在或路径不在下载目录：给出明确原因，而不是笼统的「加载失败」
            Text(
                text = stringResource(R.string.download_file_not_exist),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            val player = exoPlayer
            // 播放器仍在后台构建时留空：外层已是黑底，不显示错误提示以免误报
            if (player != null) {
                VideoPlayer(
                    exoPlayer = player,
                    initialSourceUrl = filePath.orEmpty(),
                    initialPositionMs = playbackState.resumePositionMs,
                    isFullscreen = isPlayerFullscreen,
                    onFullscreenToggle = { full -> isPlayerFullscreen = full },
                    onPlaybackSpeedChanged = { appPrefs.setPlaybackSpeed(it) },
                    onQualityChanged = { appPrefs.setPreferredQuality(it) },
                    onPlaybackEnded = { viewModel.markWatched() },
                    autoPlayNext = autoPlayNext,
                    onAutoPlayNextChanged = { appPrefs.setAutoPlayNext(it) },
                    isLoopPlayback = loopPlayback,
                    onLoopPlaybackChanged = { appPrefs.setLoopPlayback(it) },
                    onDisablePrivacyMode = { appPrefs.setPrivacyMode(false) },
                    autoFullscreenEnabled = !sizeInfo.isTablet,
                    longPressBoostSpeed = longPressBoostSpeed,
                    doubleTapSeekEnabled = doubleTapSeek,
                    mediaTitle = playbackState.title.ifBlank {
                        File(filePath.orEmpty()).nameWithoutExtension
                    },
                    mediaId = filePath.orEmpty(),
                    onBackClick = onBackClick,
                    onNavigateHome = onNavigateHome,
                    showNavButtons = !isPlayerFullscreen,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun localMediaItem(videoPath: String, subtitlePath: String): MediaItem {
    val builder = MediaItem.Builder().setUri(Uri.fromFile(File(videoPath)))
    if (subtitlePath.isNotEmpty()) {
        builder.setSubtitleConfigurations(
            listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(File(subtitlePath)))
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(Locale.CHINESE.language)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            )
        )
    }
    return builder.build()
}
