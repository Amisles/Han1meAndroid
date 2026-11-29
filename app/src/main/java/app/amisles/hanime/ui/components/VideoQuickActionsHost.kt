package app.amisles.hanime.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.amisles.hanime.core.ui.util.AppSnackbar
import app.amisles.hanime.core.ui.util.AuthorBlockRequests
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.components.PlaylistSaveSheet
import app.amisles.hanime.core.ui.components.VideoActionSheet
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.feature.detail.PlaylistSaveViewModel
import app.amisles.hanime.feature.detail.components.DetailDownloadDialog
import app.amisles.hanime.domain.model.HanimeVideo
import app.amisles.hanime.domain.model.normalizeAuthorName
import app.amisles.hanime.feature.detail.util.shareVideo
import app.amisles.hanime.ui.viewmodel.QuickDownloadEvent
import app.amisles.hanime.ui.viewmodel.VideoQuickActionsViewModel

/**
 * 视频长按快捷动作的宿主：收藏切换、分享、画质选择下载与一次事件提示。
 * 放在 :app 层以同时触达 :feature-* 的界面回调与 :feature-detail 的下载弹窗组件。
 */
@Composable
fun VideoQuickActionsHost(
    sheetVideo: HanimeVideo?,
    onDismiss: () -> Unit,
    onSearchRelated: (String) -> Unit,
    viewModel: VideoQuickActionsViewModel
) {
    val context = LocalContext.current
    val resources by rememberUpdatedState(LocalResources.current)
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val watchLaterIds by viewModel.watchLaterIds.collectAsStateWithLifecycle()
    val appPrefs = LocalAppPreferences.current
    val isLogin by appPrefs.activeLoginStateFlow.collectAsStateWithLifecycle()
    val blockedAuthors by appPrefs.blockedAuthorsFlow.collectAsStateWithLifecycle()
    val pendingBlockAuthor by AuthorBlockRequests.pendingAuthor.collectAsStateWithLifecycle()
    val playlistVm: PlaylistSaveViewModel = hiltViewModel()
    val playlistState by playlistVm.state.collectAsStateWithLifecycle()
    val cloudWatchLater by playlistVm.watchLater.collectAsStateWithLifecycle()

    LaunchedEffect(sheetVideo, isLogin) {
        val video = sheetVideo ?: return@LaunchedEffect
        if (isLogin) playlistVm.bind(extractId(video))
    }

    LaunchedEffect(sheetVideo) {
        sheetVideo?.let { viewModel.ensureFavoritesLoaded(listOf(extractId(it))) }
    }
    LaunchedEffect(sheetVideo) {
        sheetVideo?.let { viewModel.ensureWatchLaterLoaded(listOf(extractId(it))) }
    }
    val target by viewModel.target.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            val text = when (message) {
                is Int -> resources.getString(message)
                is String -> message
                else -> ""
            }
            if (text.isNotEmpty()) {
                AppSnackbar.show(text)
            }
        }
    }
    LaunchedEffect(Unit) {
        viewModel.downloadEvents.collect { event ->
            val res = when (event) {
                is QuickDownloadEvent.Started -> R.string.detail_download_added
                QuickDownloadEvent.AlreadyActive -> R.string.detail_download_in_progress
                QuickDownloadEvent.AlreadyCompleted -> R.string.detail_download_completed
                QuickDownloadEvent.InvalidUrl -> R.string.detail_download_invalid_url
                QuickDownloadEvent.Failed -> R.string.common_load_failed
            }
            AppSnackbar.show(resources.getString(res))
        }
    }

    sheetVideo?.let { video ->
        VideoActionSheet(
            video = video,
            isFavorite = if (isLogin) playlistState.items.any { it.selected } else favoriteIds.contains(extractId(video)),
            onFavorite = {
                if (isLogin) {
                    onDismiss()
                    playlistVm.open()
                } else {
                    viewModel.toggleFavorite(video)
                }
            },
            onDownload = { onDismiss(); viewModel.openDownloadSheet(video) },
            onShare = { shareVideo(context, video.title, video.videoUrl) },
            onSearchRelated = { onSearchRelated(video.author.ifBlank { video.title }) },
            onDismiss = onDismiss,
            isBlockedAuthor = video.author.isNotBlank() && (
                blockedAuthors.any { normalizeAuthorName(it) == normalizeAuthorName(video.author) } ||
                    pendingBlockAuthor?.let {
                        normalizeAuthorName(it) == normalizeAuthorName(video.author)
                    } == true
                ),
            onBlockAuthor = video.author
                .takeIf { it.isNotBlank() }
                ?.let { author ->
                    {
                        val key = normalizeAuthorName(author)
                        val pending = pendingBlockAuthor?.let { normalizeAuthorName(it) == key } == true
                        when {
                            pending -> AuthorBlockRequests.cancelPending()
                            blockedAuthors.any { normalizeAuthorName(it) == key } -> {
                                appPrefs.unblockAuthor(author)
                                AppSnackbar.show(
                                    resources.getString(R.string.blocked_authors_removed, author),
                                    resources.getString(R.string.common_undo)
                                ) { appPrefs.blockAuthor(author) }
                            }
                            else -> AuthorBlockRequests.request(author)
                        }
                    }
                },
            onWatchLater = {
                if (isLogin) playlistVm.toggleWatchLater() else viewModel.toggleWatchLater(video)
            },
            isWatchLater = if (isLogin) cloudWatchLater else watchLaterIds.contains(extractId(video))
        )
    }

    PlaylistSaveSheet(
        state = playlistState,
        onToggle = playlistVm::toggle,
        onCreate = playlistVm::create,
        onRetry = playlistVm::retrySync,
        onDismiss = playlistVm::dismiss
    )

    target?.let { t ->
        DetailDownloadDialog(
            isLoadingQualities = t.isLoading,
            downloadQualities = t.qualities,
            onQualitySelected = { quality ->
                viewModel.startQuickDownload(quality)
                onDismiss()
                viewModel.dismissDownloadSheet()
            },
            onDismiss = { onDismiss(); viewModel.dismissDownloadSheet() }
        )
    }
}

private fun extractId(video: HanimeVideo): String =
    app.amisles.hanime.domain.model.extractVideoId(video.videoUrl)
