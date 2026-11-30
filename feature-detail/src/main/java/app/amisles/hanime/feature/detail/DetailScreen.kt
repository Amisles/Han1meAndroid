package app.amisles.hanime.feature.detail

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import app.amisles.hanime.core.common.AppFeatures
import app.amisles.hanime.core.common.util.AppLogger
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.components.PlaylistSaveSheet
import app.amisles.hanime.core.ui.components.KaomojiErrorView
import app.amisles.hanime.core.ui.components.LocalPrivacyMode
import app.amisles.hanime.core.ui.components.LoginUnsupportedDialog
import app.amisles.hanime.core.ui.components.ThumbnailPrefetcher
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.core.ui.theme.LocalUiConfig
import app.amisles.hanime.core.ui.theme.ResponsiveContent
import app.amisles.hanime.core.ui.theme.currentWindowSizeInfo
import app.amisles.hanime.core.ui.theme.rememberBlockedAuthors
import app.amisles.hanime.core.ui.util.AppSnackbar
import app.amisles.hanime.core.ui.util.AuthorBlockRequests
import app.amisles.hanime.domain.preferences.RelatedLayoutMode
import app.amisles.hanime.domain.model.StartDownloadResult
import app.amisles.hanime.feature.detail.components.DetailDownloadDialog
import app.amisles.hanime.feature.detail.components.DetailSkeletonScreen
import app.amisles.hanime.feature.detail.components.DetailTabBar
import app.amisles.hanime.feature.detail.components.DetailVideoPlayer
import app.amisles.hanime.feature.detail.components.formatTime
import app.amisles.hanime.feature.detail.components.TabletDetailSkeleton
import app.amisles.hanime.feature.detail.components.UpNextCard
import app.amisles.hanime.feature.detail.components.VideoUnavailableHint
import app.amisles.hanime.domain.model.HanimeVideo
import app.amisles.hanime.domain.model.SubtitleCue
import app.amisles.hanime.domain.model.normalizeAuthorName
import app.amisles.hanime.domain.model.withoutBlockedAuthors
import app.amisles.hanime.feature.detail.util.pickInitialSourceUrl
import app.amisles.hanime.feature.detail.util.shareVideo
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.amisles.hanime.feature.detail.comment.CommentContext
import app.amisles.hanime.feature.detail.comment.CommentEvent
import app.amisles.hanime.feature.detail.comment.CommentViewModel


@Composable
fun DetailScreen(
    videoUrl: String? = null,
    onBackClick: () -> Unit = {},
    onNavigateHome: () -> Unit = {},
    onVideoClick: (String) -> Unit = {},
    // 自动连播的下一集：与手动点卡不同，它不该在返回栈里留下上一集
    onAutoPlayNext: (String) -> Unit = onVideoClick,
    onTagClick: (String) -> Unit = {},
    onAuthorClick: (String) -> Unit = {},
    onAuthorPageClick: (String) -> Unit = {},
    onNavigateToLogin: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onVideoLongClick: (HanimeVideo) -> Unit = {}
) {
    val appPrefs = LocalAppPreferences.current
    val viewModel: DetailViewModel = hiltViewModel()
    // 评论域独立 VM。用 key 区分，避免与其它页面的 CommentViewModel 冲突。
    val commentVm: CommentViewModel = hiltViewModel(key = "comment")
    val videoDetail by viewModel.videoDetail.collectAsStateWithLifecycle()
    val blockedAuthors = rememberBlockedAuthors()
    // 相关推荐在详情页出现两处（简介页列表、全屏右侧面板），统一在这里过滤后下发
    val visibleRelatedVideos = remember(videoDetail?.relatedVideos, blockedAuthors) {
        videoDetail?.relatedVideos.orEmpty().withoutBlockedAuthors(blockedAuthors)
    }
    // 作者的屏蔽按钮是开关：已生效时点击取消屏蔽，倒计时中点一下即撤回
    val pendingBlockAuthor by AuthorBlockRequests.pendingAuthor.collectAsStateWithLifecycle()
    val detailAuthor = videoDetail?.author.orEmpty()
    val detailAuthorKey = remember(detailAuthor) { normalizeAuthorName(detailAuthor) }
    val isAuthorBlocked = remember(blockedAuthors, detailAuthorKey) {
        detailAuthorKey.isNotEmpty() && blockedAuthors.any { normalizeAuthorName(it) == detailAuthorKey }
    }
    val isAuthorBlockPending = remember(pendingBlockAuthor, detailAuthorKey) {
        detailAuthorKey.isNotEmpty() &&
            pendingBlockAuthor?.let { normalizeAuthorName(it) == detailAuthorKey } == true
    }
    val error by viewModel.error.collectAsStateWithLifecycle()
    // 评论域的调用上下文：csrfToken 与 videoId 都来自视频域，按需构造后传给评论 VM。
    val commentCtx: () -> CommentContext = {
        CommentContext(
            videoId = viewModel.videoId,
            csrfToken = videoDetail?.csrfToken.orEmpty(),
            commentCount = videoDetail?.commentCount ?: 0
        )
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val privacyMode = LocalPrivacyMode.current
    val privateMediaTitle = stringResource(R.string.privacy_media_title)
    val downloadQualities by viewModel.downloadQualities.collectAsStateWithLifecycle()
    val isLoadingQualities by viewModel.isLoadingQualities.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val isWatchLater by viewModel.isWatchLater.collectAsStateWithLifecycle()
    val playlistVm: PlaylistSaveViewModel = hiltViewModel()
    val playlistState by playlistVm.state.collectAsStateWithLifecycle()
    val cloudSavedTargets by playlistVm.savedTargets.collectAsStateWithLifecycle()
    val cloudWatchLater by playlistVm.watchLater.collectAsStateWithLifecycle()
    val subtitleSwitching by viewModel.subtitleSwitching.collectAsStateWithLifecycle()
    val sourceReloadToken by viewModel.sourceReloadToken.collectAsStateWithLifecycle()
    val isSubscribed by viewModel.isSubscribed.collectAsStateWithLifecycle()
    val isSubscribing by viewModel.isSubscribing.collectAsStateWithLifecycle()
    val subscribeError by viewModel.subscribeError.collectAsStateWithLifecycle()
    val commentState by commentVm.uiState.collectAsStateWithLifecycle()

    // 视频域切换视频时通知评论域复位：两个 VM 独立，同步走这条单向通道。
    // videoSwitched 是 StateFlow，带当前值，晚订阅也不会丢（此前的 SharedFlow replay=0
    // 会让首次进入的事件必然丢失）。初始值与「尚未加载视频」都表现为空串，直接跳过。
    LaunchedEffect(viewModel, commentVm) {
        viewModel.videoSwitched.collect { videoId ->
            if (videoId.isNotEmpty()) {
                commentVm.selectVideo(videoId)
            }
        }
    }
    // 进入详情页即预取第一页评论，不必等用户切到评论页；放在主信息到齐之后，避免与详情页请求并发。
    // 再静默一段让主内容组合与播放器 prepare 先起跑：这一刻的帧预算最紧张，评论请求晚一步发出
    // 不影响评论页的即时性（用户先切到评论 tab 时由 selectTab 直接触发加载，两侧都有重入守卫）
    LaunchedEffect(videoDetail != null, viewModel.videoId) {
        val videoId = viewModel.videoId
        if (videoDetail == null || videoId.isEmpty()) return@LaunchedEffect
        delay(1_200L)
        commentVm.selectVideo(videoId)
        commentVm.loadComments()
    }
    LaunchedEffect(videoDetail?.relatedVideos) {
        val urls = videoDetail?.relatedVideos.orEmpty().map { it.thumbnailUrl }
        ThumbnailPrefetcher.prefetch(context, urls)
    }
    val switchedVideoId by viewModel.videoSwitched.collectAsStateWithLifecycle()
    val isLogin by appPrefs.activeLoginStateFlow.collectAsStateWithLifecycle()
    val isLoginSupported by appPrefs.loginSupportedFlow.collectAsStateWithLifecycle()
    val favoriteActive = if (isLogin) cloudSavedTargets.isNotEmpty() else isFavorite
    val watchLaterActive = if (isLogin) cloudWatchLater else isWatchLater

    LaunchedEffect(videoDetail?.saveOptions) {
        videoDetail?.saveOptions?.takeIf { it.videoId.isNotBlank() }?.let { playlistVm.onWatchPageLoaded(it) }
    }
    val autoPlayNext by appPrefs.autoPlayNextFlow.collectAsStateWithLifecycle()
    val autoPlayRelated by appPrefs.autoPlayRelatedFlow.collectAsStateWithLifecycle()
    val realtimeTranslationAvailable by viewModel.realtimeTranslationAvailable.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    var showNotificationRationale by remember { mutableStateOf(false) }
    LaunchedEffect(videoDetail?.title) {
        if (videoDetail == null) return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return@LaunchedEffect
        }
        if (appPrefs.hints.notificationPromptShown) return@LaunchedEffect
        appPrefs.hints.markNotificationPromptShown()
        delay(1200)
        showNotificationRationale = true
    }

    var showDownloadDialog by remember { mutableStateOf(false) }
    var isPlayerFullscreen by remember { mutableStateOf(false) }
    var showDescription by remember { mutableStateOf(false) }
    var upNext by remember { mutableStateOf<NextEpisode?>(null) }
    var upNextCountdown by remember { mutableIntStateOf(0) }
    // 0 = 简介（除评论外的全部信息），1 = 评论
    var selectedTab by remember { mutableIntStateOf(0) }
    // 简介与评论必须各持一个列表状态：共用一个会让两页共用同一滚动位置，翻其中一页时另一页跟着位移
    val introListState = rememberLazyListState()
    val commentsListState = rememberLazyListState()
    val activeListState = if (selectedTab == 0) introListState else commentsListState
    var showLoginUnsupportedDialog by remember { mutableStateOf(false) }

    // 推荐区布局：竖版卡片（里番 / 泡面番）恒为网格，其余类型用户显式选择优先、未选择时列表
    val savedRelatedLayout by appPrefs.relatedLayoutModeFlow.collectAsStateWithLifecycle()
    val hasPortraitRelated = videoDetail?.relatedVideos?.any { it.isPortraitCover } == true
    val relatedGrid = RelatedLayoutMode.usesGrid(savedRelatedLayout, hasPortraitRelated)

    // 评论登录入口拦截：不支持登录时弹窗提示，否则跳转登录页
    val tryNavigateToLogin: () -> Unit = {
        if (isLoginSupported) {
            onNavigateToLogin()
        } else {
            showLoginUnsupportedDialog = true
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // 续播点（毫秒）：进入时由历史记录计算，传给 VideoPlayer 在首帧就绪后跳转
    var initialSeekMs by remember { mutableLongStateOf(0L) }

    var resumeSeekMs by remember { mutableLongStateOf(0L) }
    var resumeHintShownFor by rememberSaveable { mutableStateOf("") }

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    // 续播点在播放器构建期间并行读取，避免「先 await 播放器、再 await 数据库」串行两次 IO，
    // 把首帧起播往后推。读取结果是 State，VideoPlayer 在首帧就绪时再消费。
    //
    // 换片（推荐列表直接换视频）时必须先清零：同一个页面不重建 VM，旧值留着会让新视频跳到上一部的进度。
    var savedSeekMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(switchedVideoId) {
        savedSeekMs = 0L
        val id = viewModel.videoId
        if (id.isNotEmpty()) savedSeekMs = viewModel.getSavedPlaybackPosition(id)
    }

    LaunchedEffect(Unit) {
        val deps = ExoPlayerFactory.prepareVideoPlayerDeps(context)
        // Referer 由本层从配置派生后传入，ExoPlayerFactory 不读配置（保持为无依赖的工具 object）
        val referer = appPrefs.antiHotlinkReferer
        val player = ExoPlayerFactory.buildVideoPlayer(context, deps, referer).apply {
            // 读 StateFlow 缓存值，避免在首帧路径上再触发一次加密存储解密
            setPlaybackSpeed(appPrefs.playbackSpeedFlow.value)
        }
        // 连播切集时本页面会在构建期间离开组合：此时 exoPlayer 的 DisposableEffect 已随组合
        // 一同销毁，之后再赋值的播放器不会被任何人释放（含 CacheDataSource 持有的 SimpleCache
        // 引用、解码器与网络连接）。故先确认组合仍然有效，否则就地释放。
        if (!currentCoroutineContext().isActive) {
            player.release()
            return@LaunchedEffect
        }
        exoPlayer = player
    }

    LaunchedEffect(videoDetail?.defaultSourceUrl, exoPlayer) {
        val detail = videoDetail
        val player = exoPlayer
        val url = detail?.defaultSourceUrl
        if (player != null && !url.isNullOrEmpty()) {
            val preferredUrl = pickInitialSourceUrl(
                detail,
                appPrefs.preferredQualityFlow.value
            )
            // 有效续播点（>5s）由 VideoPlayer 在首帧就绪后执行跳转。
            // 这里只做赋值，不再 await 数据库：起播不必等待历史记录查询完成。
            initialSeekMs = savedSeekMs
            // 元数据供媒体通知 / 锁屏展示；VideoPlayer 换源与重试会复用同一套元数据
            val preferredMime = detail.videoSources
                .firstOrNull { it.url == preferredUrl }?.normalizedMimeType.orEmpty()
            val mediaItemBuilder = MediaItem.Builder()
                .setUri(preferredUrl)
            if (preferredMime.isNotEmpty()) mediaItemBuilder.setMimeType(preferredMime)
            player.setMediaItem(
                mediaItemBuilder
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(if (privacyMode) privateMediaTitle else detail.title)
                            .setArtist(if (privacyMode) "" else detail.author)
                            .apply {
                                if (!privacyMode && detail.posterUrl.isNotBlank()) {
                                    setArtworkUri(detail.posterUrl.toUri())
                                }
                            }
                            .build()
                    )
                    .build()
            )
            player.prepare()
        }
    }

    // 推荐列表换片：不出页面、不退出全屏，播放器留在原地直接换到新视频，详情页内容静默跟随。
    // 用户退出全屏时看到的就是新视频的详情页，返回栈也仍停在同一个详情页上。
    val openRelatedInPlace: (String) -> Unit = { url ->
        exoPlayer?.let { player ->
            val position = player.currentPosition
            if (position > 0) viewModel.savePlaybackProgress(position, player.duration)
        }
        viewModel.loadVideoDetail(url)
    }

    // 播放结束处理：保存进度；若开启连播则给出可撤销的下一集预告
    fun handlePlaybackEnded() {
        val player = exoPlayer ?: return
        val pos = player.currentPosition
        if (pos > 0) {
            viewModel.savePlaybackProgress(pos, player.duration)
        }
        // 复用已收集的 StateFlow 值，避免同步读加密存储
        if (autoPlayNext) {
            val next = nextEpisodeOf(
                playlist = videoDetail?.playlist,
                relatedVideos = visibleRelatedVideos,
                currentVideoId = viewModel.videoId,
                currentVideoUrl = videoUrl.orEmpty(),
                allowRelated = autoPlayRelated
            )
            if (next != null) {
                upNextCountdown = UP_NEXT_COUNTDOWN_SECONDS
                upNext = next
            }
        }
    }

    LaunchedEffect(upNext) {
        val target = upNext ?: return@LaunchedEffect
        upNextCountdown = UP_NEXT_COUNTDOWN_SECONDS
        while (upNextCountdown > 0) {
            delay(1_000L)
            upNextCountdown--
        }
        onAutoPlayNext(target.video.videoUrl)
        upNext = null
    }

    // 进度记忆：每 5 秒检查一次，仅当「页面至少 STARTED 且播放位置确实前进」时落库，离场时保存最终进度。
    // 两个判据各管一半：位置不推进跳过暂停 / 缓冲，页面不在 STARTED 跳过切后台 / 熄屏。
    // 此处刻意用 LocalLifecycleOwner：离开本页即停落库正是期望行为；VideoPlayer 用 Activity 的 owner
    // 是为避免画中画被应用内导航误触发，两者需求相反，勿照搬。
    val lifecycleOwner = LocalLifecycleOwner.current
    val activePlayer = exoPlayer
    DisposableEffect(activePlayer, lifecycleOwner) {
        val player = activePlayer
        if (player == null) {
            // 播放器尚未就绪：无需订阅进度落库。此分支同时保证 DisposableEffect 一定有返回值。
            onDispose { }
        } else {
            val job = scope.launch {
                var lastSavedPosition = -1L
                while (true) {
                    delay(5000)
                    val position = player.currentPosition
                    val visible = lifecycleOwner.lifecycle.currentState
                        .isAtLeast(Lifecycle.State.STARTED)
                    if (visible && position > 0 && position != lastSavedPosition) {
                        viewModel.savePlaybackProgress(position, player.duration)
                        lastSavedPosition = position
                    }
                }
            }
            onDispose {
                job.cancel()
                val position = player.currentPosition
                val duration = player.duration
                if (position > 0) {
                    // 离场最终进度不能发在组合自身作用域：rememberCoroutineScope 随组合销毁取消，
                    // 任何等帧 / 挂起都到不了落库那一步（原实现因此从未真正保存过）。改走 VM 的
                    // saveFinalPlaybackProgress —— viewModelScope + NonCancellable，详见其注释。
                    viewModel.saveFinalPlaybackProgress(position, duration)
                }
                // 必须同步释放：之前用 mainHandler.post 延后一帧，一旦宿主 Activity 在
                // posted runnable 执行前销毁，或 release() 自身抛异常，播放器就永久泄漏
                // （连同解码器、Cache 数据源与在途网络连接）。ExoPlayer.release() 本身要求
                // 在其应用线程（此处为主线程）同步完成，开销也远小于一次页面转场。
                releasePlayerSafely(player)
            }
        }
    }

    BackHandler(enabled = isPlayerFullscreen) {
        isPlayerFullscreen = false
    }

    LaunchedEffect(videoUrl) {
        if (videoUrl != null && videoUrl.isNotEmpty()) {
            selectedTab = 0
            viewModel.loadVideoDetail(videoUrl)
        }
    }

    LaunchedEffect(resumeSeekMs) {
        val position = resumeSeekMs
        if (position <= 0L || resumeHintShownFor == viewModel.videoId) return@LaunchedEffect
        resumeHintShownFor = viewModel.videoId
        val result = snackbarHostState.showSnackbar(
            message = context.getString(R.string.detail_resume_hint, formatTime(position)),
            actionLabel = context.getString(R.string.detail_resume_restart),
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed) {
            exoPlayer?.seekTo(0L)
        }
    }

    // 换片失败时旧内容还在台面上：错误页只在「没有任何内容」时出现，这里补一条提示，
    // 否则用户点了一条推荐后看起来什么都没发生
    val switchFailure = error
    LaunchedEffect(switchFailure, videoDetail) {
        if (switchFailure != null && videoDetail != null) {
            snackbarHostState.showSnackbar(message = switchFailure, duration = SnackbarDuration.Short)
        }
    }

    // 评论域的一次性提示（目前只有点赞失败）：由 Channel 送达，展示完即丢弃，不留状态
    LaunchedEffect(commentVm) {
        commentVm.events.collect { event ->
            when (event) {
                is CommentEvent.LikeFailed ->
                    snackbarHostState.showSnackbar(message = event.message, duration = SnackbarDuration.Short)
            }
        }
    }

    // 订阅出错时弹出本地化提示
    val subscribeErrorText = when (subscribeError) {
        SubscribeError.NOT_LOGGED_IN -> stringResource(R.string.detail_subscribe_login_required)
        SubscribeError.CSRF_MISSING -> stringResource(R.string.detail_csrf_missing)
        SubscribeError.ARTIST_ID_MISSING -> stringResource(R.string.detail_subscribe_artist_missing)
        SubscribeError.FAILED -> stringResource(R.string.detail_subscribe_failed)
        null -> ""
    }
    LaunchedEffect(subscribeError) {
        subscribeError?.let {
            snackbarHostState.showSnackbar(message = subscribeErrorText, duration = SnackbarDuration.Short)
            viewModel.clearSubscribeError()
        }
    }

    // 平板且非全屏、已加载内容时采用左右分栏（左播放器 / 右其余组件）
    val sizeInfo = currentWindowSizeInfo()
    val uiCfg = LocalUiConfig.current
    val relatedColumns = remember(sizeInfo, uiCfg) {
        sizeInfo.gridColumns(uiCfg).coerceAtLeast(2)
    }
    // 启用条件：平板 + 非全屏 + 非「错误且未加载」致命态（回落到手机错误页）
    val useTabletUI = sizeInfo.isTablet && !isPlayerFullscreen
            && !(error != null && videoDetail == null)

    // 评论 tab 的懒加载判断
    val selectTab: (Int) -> Unit = { tab ->
        selectedTab = tab
        if (tab == 1 && !commentState.loaded && !commentState.isLoading) {
            commentVm.loadComments()
        }
    }

    // 「其余组件」的状态与回调包：手机单列与平板右栏两套内容列表共用
    val restState = DetailRestState(
        selectedTab = selectedTab,
        showDescription = showDescription,
        isFavorite = favoriteActive,
        isSubscribed = isSubscribed,
        isWatchLater = watchLaterActive,
        isSubscribing = isSubscribing,
        comment = commentState,
        isLogin = isLogin,
        isAuthorBlocked = isAuthorBlocked,
        isAuthorBlockPending = isAuthorBlockPending,
        relatedGrid = relatedGrid,
        relatedColumns = relatedColumns,
        relatedVideos = visibleRelatedVideos
    )
    val restActions = DetailRestActions(
        onTabSelected = selectTab,
        onToggleDescription = { showDescription = !showDescription },
        onDownloadClick = {
            showDownloadDialog = true
            viewModel.loadDownloadQualities()
        },
        onToggleFavorite = {
            if (isLogin) {
                viewModel.videoId.takeIf { it.isNotBlank() }?.let { playlistVm.bind(it) }
                playlistVm.open()
            } else {
                viewModel.toggleFavorite()
            }
        },
        onToggleWatchLater = {
            if (isLogin) {
                viewModel.videoId.takeIf { it.isNotBlank() }?.let { playlistVm.bind(it) }
                playlistVm.toggleWatchLater()
            } else {
                viewModel.toggleWatchLater()
            }
        },
        onShareClick = { shareVideo(context, videoDetail?.title.orEmpty(), videoUrl.orEmpty()) },
        onToggleSubscribe = { viewModel.toggleSubscribe() },
        onTagClick = onTagClick,
        onAuthorClick = onAuthorClick,
        onAuthorPageClick = onAuthorPageClick,
        onToggleBlockAuthor = {
            when {
                isAuthorBlockPending -> AuthorBlockRequests.cancelPending()
                isAuthorBlocked -> {
                    appPrefs.unblockAuthor(detailAuthor)
                    AppSnackbar.show(
                        resources.getString(R.string.blocked_authors_removed, detailAuthor),
                        resources.getString(R.string.common_undo)
                    ) { appPrefs.blockAuthor(detailAuthor) }
                }
                detailAuthor.isNotBlank() -> AuthorBlockRequests.request(detailAuthor)
            }
        },
        onVideoClick = onVideoClick,
        onVideoLongClick = onVideoLongClick,
        onLoadComments = { force -> commentVm.loadComments(force = force) },
        onLoadMoreComments = { commentVm.loadMoreComments() },
        onLoadReplies = { commentVm.loadReplies(it) },
        onToggleReplies = { commentVm.toggleReplies(it) },
        onPostComment = { text ->
                commentVm.postComment(text, commentCtx()) { newCount ->
                    // 评论数变化回到视频域，保持 VideoDetail.commentCount 准确
                    viewModel.onCommentCountUpdated(newCount)
                }
            },
        onClearPostCommentError = { commentVm.clearPostCommentError() },
        onToggleCommentLike = { commentVm.toggleCommentLike(it, commentCtx()) },
        onStartReply = { commentId, replyToUsername -> commentVm.startReply(commentId, replyToUsername) },
        onSubmitReply = { text -> commentVm.submitReply(text, commentCtx()) },
        onCancelReply = { commentVm.cancelReply() },
        onClearReplyError = { commentVm.clearReplyError() },
        onNavigateToLogin = tryNavigateToLogin
    )

    // 听译调试入口：正式功能上线前只在这个开关后面出现
    val asrDebugAction: (() -> Unit)? = if (AppFeatures.ASR_DEBUG_ENABLED) {
        { viewModel.startAsrDebug() }
    } else {
        null
    }
    val subtitleCues by viewModel.subtitleCues.collectAsStateWithLifecycle()
    val subtitlesVisible by viewModel.subtitlesVisible.collectAsStateWithLifecycle()
    val subtitleActions = SubtitleActions(
        cues = subtitleCues,
        visible = subtitlesVisible,
        onToggle = if (subtitleCues.isEmpty()) null else ({ viewModel.toggleSubtitles() }),
        onTranslate = if (AppFeatures.ASR_DEBUG_ENABLED) ({ viewModel.translateEpisode() }) else null
    )

    if (useTabletUI) {
        // 首帧到首次数据之间（detail 为空且还没有错误）一律走骨架，避免「暂无视频」在加载期闪出来
        if (videoDetail == null && error == null) {
            // 平板加载骨架
            TabletDetailSkeleton()
        } else {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .testTag("detail_screen")
            ) {
                // 左侧：视频播放器（垂直居中）
                Box(
                    modifier = Modifier
                        .weight(3f)
                        .fillMaxHeight()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val detail = videoDetail
                    val player = exoPlayer
                    if (detail == null || detail.defaultSourceUrl.isEmpty()) {
                        VideoUnavailableHint(
                            hasError = error != null,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (player == null) {
                        // 播放器仍在后台构建：保持黑底占位，不能走「无法播放」分支否则会误报
                        Box(modifier = Modifier.fillMaxSize())
                    } else {
                        DetailVideoPlayer(
                            exoPlayer = player,
                            detail = detail,
                            initialPositionMs = initialSeekMs,
                            onInitialSeekApplied = { resumeSeekMs = it },
                            isFullscreen = false,
                            onFullscreenToggle = { full -> isPlayerFullscreen = full },
                            onPlaybackEnded = { handlePlaybackEnded() },
                            autoPlayNext = autoPlayNext,
                            // 平板常态横持，自动全屏会误触发，此处仅保留按钮手动进入全屏
                            autoFullscreenEnabled = false,
                            onSourceError = { viewModel.refreshVideoSources() },
                            onBackClick = onBackClick,
                            onNavigateHome = onNavigateHome,
                            onRelatedVideoClick = openRelatedInPlace,
                            mediaId = switchedVideoId,
                            realtimeTranslationAvailable = realtimeTranslationAvailable,
                            subtitleLang = detail.subtitleLang,
                            subtitleSwitching = subtitleSwitching,
                            onSubtitleLangChange = { viewModel.switchSubtitleLang(it) },
                            sourceReloadToken = sourceReloadToken,
                            onAsrDebug = asrDebugAction,
                            subtitleCues = subtitleActions.cues,
                            subtitlesVisible = subtitleActions.visible,
                            onToggleSubtitles = subtitleActions.onToggle,
                            onTranslateSubtitles = subtitleActions.onTranslate,
                            modifier = Modifier
                        )
                    }
                }

                // 右侧：其余组件（可滚动）
                LazyColumn(
                    state = activeListState,
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight()
                ) {
                    videoDetail?.let { detailRestItems(it, restState, restActions) }
                }
            }
        }
    } else {
        ResponsiveContent(fullBleed = isPlayerFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (!isPlayerFullscreen) Modifier.statusBarsPadding() else Modifier)
                    .then(if (isPlayerFullscreen) Modifier.background(Color.Black) else Modifier)
                    .testTag("detail_screen")
            ) {
                val currentDetail = videoDetail
                // 首帧到首次数据之间（detail 为空且还没有错误）只渲染骨架：
                // 此时渲染播放器占位会显示「暂无视频」，与实际加载状态不符
                if (!isPlayerFullscreen && currentDetail == null) {
                    if (error == null) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) {
                            DetailSkeletonScreen()
                        }
                    } else {
                        Box(modifier = Modifier.weight(1f)) {
                            KaomojiErrorView(
                                message = error,
                                onRetry = { videoUrl?.let { viewModel.loadVideoDetail(it) } }
                            )
                        }
                    }
                } else {
                    // 播放器固定在页面顶部：滚动只发生在下方内容区，播放器不会随内容移出屏幕
                    Box(
                        modifier = if (isPlayerFullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
                    ) {
                        val detail = currentDetail
                        val player = exoPlayer
                        if (detail == null || detail.defaultSourceUrl.isEmpty()) {
                            if (!isPlayerFullscreen) {
                                VideoUnavailableHint(
                                    hasError = error != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(Color.Black)
                                )
                            }
                        } else if (player == null) {
                            if (!isPlayerFullscreen) {
                                // 播放器仍在后台构建：黑底占位与正式播放器同高，避免布局跳动
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .background(Color.Black)
                                )
                            }
                        } else {
                            val fullscreenScale by animateFloatAsState(
                                targetValue = if (isPlayerFullscreen) 1f else 0.97f,
                                animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                                label = "fullscreen_scale"
                            )
                            DetailVideoPlayer(
                                exoPlayer = player,
                                detail = detail,
                                initialPositionMs = initialSeekMs,
                                onInitialSeekApplied = { resumeSeekMs = it },
                                isFullscreen = isPlayerFullscreen,
                                onFullscreenToggle = { full -> isPlayerFullscreen = full },
                                onPlaybackEnded = { handlePlaybackEnded() },
                                autoPlayNext = autoPlayNext,
                                onSourceError = { viewModel.refreshVideoSources() },
                                onBackClick = onBackClick,
                                onNavigateHome = onNavigateHome,
                                onRelatedVideoClick = openRelatedInPlace,
                                mediaId = switchedVideoId,
                                realtimeTranslationAvailable = realtimeTranslationAvailable,
                                subtitleLang = detail.subtitleLang,
                                subtitleSwitching = subtitleSwitching,
                                onSubtitleLangChange = { viewModel.switchSubtitleLang(it) },
                                sourceReloadToken = sourceReloadToken,
                                onAsrDebug = asrDebugAction,
                                subtitleCues = subtitleActions.cues,
                                subtitlesVisible = subtitleActions.visible,
                                onToggleSubtitles = subtitleActions.onToggle,
                                onTranslateSubtitles = subtitleActions.onTranslate,
                                showNavButtons = !isPlayerFullscreen,
                                modifier = (if (isPlayerFullscreen) Modifier.fillMaxSize() else Modifier)
                                    .graphicsLayer {
                                        scaleX = fullscreenScale
                                        scaleY = fullscreenScale
                                    }
                            )
                        }
                    }

                    // 已有内容时不退回骨架屏：换片期间撤掉播放器会把 ExoPlayer 一起释放（全屏随之中断）
                    if (!isPlayerFullscreen && currentDetail != null) {
                        // 「简介 / 评论」按钮同样固定，只有下方内容区滚动
                        DetailTabBar(
                            selectedTab = selectedTab,
                            onTabSelected = selectTab
                        )
                        LazyColumn(
                            state = activeListState,
                            modifier = Modifier.weight(1f)
                        ) {
                            detailRestContentItems(currentDetail, restState, restActions)
                        }
                    }
                }
            }
        }
    }

    PlaylistSaveSheet(
        state = playlistState,
        onToggle = playlistVm::toggle,
        onCreate = playlistVm::create,
        onRetry = playlistVm::retrySync,
        onDismiss = playlistVm::dismiss
    )

    // 避免在点击回调里同步等待磁盘操作而阻塞主线程。
    LaunchedEffect(Unit) {
        viewModel.downloadStartResults.collect { result ->
            scope.launch {
                snackbarHostState.showSnackbar(
                    // 区分「已加入 / 已在下载 / 已下载 / 地址无效」
                    message = context.getString(downloadResultMessage(result)),
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    // 本地库写入失败（磁盘满 / DB 损坏）：星标随后会被复核复位，补一条提示避免「点了没反应」
    LaunchedEffect(Unit) {
        viewModel.messages.collect { messageRes ->
            scope.launch {
                snackbarHostState.showSnackbar(
                    message = context.getString(messageRes),
                    duration = SnackbarDuration.Short
                )
            }
        }
    }

    if (showDownloadDialog) {
        DetailDownloadDialog(
            isLoadingQualities = isLoadingQualities,
            downloadQualities = downloadQualities,
            onQualitySelected = { quality ->
                viewModel.startDownload(quality)
                showDownloadDialog = false
            },
            onDismiss = { showDownloadDialog = false }
        )
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            upNext?.let { next ->
                UpNextCard(
                    title = next.video.title,
                    thumbnailUrl = next.video.thumbnailUrl,
                    countdownSeconds = upNextCountdown,
                    fromPlaylist = next.source == NextEpisodeSource.PLAYLIST,
                    onPlayNow = {
                        upNext = null
                        onAutoPlayNext(next.video.videoUrl)
                    },
                    onCancel = { upNext = null },
                    onDisable = {
                        appPrefs.setAutoPlayNext(false)
                        upNext = null
                    },
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = if (isPlayerFullscreen) 80.dp else 8.dp)
                )
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp)
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    shape = RoundedCornerShape(8.dp)
                )
            }
        }
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = { showNotificationRationale = false },
            title = { Text(stringResource(R.string.permission_notification_title)) },
            text = { Text(stringResource(R.string.permission_notification_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showNotificationRationale = false
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) {
                    Text(stringResource(R.string.permission_notification_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotificationRationale = false }) {
                    Text(stringResource(R.string.permission_notification_later))
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showLoginUnsupportedDialog) {
        LoginUnsupportedDialog(
            onGoToSettings = {
                showLoginUnsupportedDialog = false
                onNavigateToSettings()
            },
            onDismiss = { showLoginUnsupportedDialog = false }
        )
    }
}

private const val UP_NEXT_COUNTDOWN_SECONDS = 5

private fun downloadResultMessage(result: StartDownloadResult): Int = when (result) {
    is StartDownloadResult.Started -> R.string.detail_download_added
    StartDownloadResult.InvalidUrl -> R.string.detail_download_invalid_url
    StartDownloadResult.AlreadyActive -> R.string.detail_download_in_progress
    StartDownloadResult.AlreadyCompleted -> R.string.detail_download_completed
}


/**
 * 安全释放播放器：先清除视频 Surface 再 release，任何异常只记录不外抛。
 *
 * 不带上报错直接 release 时，Media3 在某些状态下（如 prepare 过程中被释放）会从回调链上抛出；
 * 这里的清理动作发生在页面销毁的 onDispose 中，异常逃逸只会炸掉组合器，且让后续播放器也得不到释放。
 */
internal fun releasePlayerSafely(player: ExoPlayer) {
    runCatching {
        player.clearVideoSurface()
        player.release()
    }.onFailure { e ->
        AppLogger.logError("DetailScreen", "释放播放器失败: " + e.message, e)
    }
}

/** 详情页下发给播放器的字幕状态与动作；无缓存时 [onToggle] 为 null，菜单里只留「翻译本片」。 */
private data class SubtitleActions(
    val cues: List<SubtitleCue>,
    val visible: Boolean,
    val onToggle: (() -> Unit)?,
    val onTranslate: (() -> Unit)?
)
