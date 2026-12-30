package app.amisles.hanime.feature.home

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import app.amisles.hanime.domain.model.HanimeBanner
import app.amisles.hanime.domain.model.HanimeVideo
import app.amisles.hanime.domain.model.HomeSection
import app.amisles.hanime.domain.model.WatchHistory
import app.amisles.hanime.domain.model.WatchLaterVideo
import app.amisles.hanime.domain.model.WeeklyReportStats
import app.amisles.hanime.domain.model.isAuthorBlocked
import app.amisles.hanime.domain.model.withoutBlockedAuthors
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.components.Banner
import app.amisles.hanime.core.ui.components.CategoryScroll
import app.amisles.hanime.core.ui.components.Header
import app.amisles.hanime.core.ui.components.KaomojiErrorView
import app.amisles.hanime.core.ui.components.ThumbnailPrefetcher
import app.amisles.hanime.core.ui.util.ErrorKind
import app.amisles.hanime.core.ui.components.VideoCard
import app.amisles.hanime.core.ui.components.VideoGridCard
import app.amisles.hanime.core.ui.components.VideoListItem
import app.amisles.hanime.core.ui.theme.HomeSectionConfig
import app.amisles.hanime.domain.remote.CloudflareChallenge
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.core.ui.theme.LocalHomeSectionConfig
import app.amisles.hanime.core.ui.theme.ResponsiveContent
import app.amisles.hanime.core.ui.theme.WindowWidthSizeClass
import app.amisles.hanime.core.ui.theme.currentWindowSizeInfo
import app.amisles.hanime.core.ui.theme.rememberBlockedAuthors
import app.amisles.hanime.core.ui.model.categories
import app.amisles.hanime.core.ui.model.homeSectionTitleResMap
import app.amisles.hanime.core.ui.theme.LocalUiConfig
import app.amisles.hanime.core.ui.theme.UiConfig
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val PREFETCH_SECTION_COUNT = 2

/** 横滑布局的卡片宽度。 */
private val CAROUSEL_CARD_WIDTH = 200.dp

/** 行内多列布局的项间距、单项水平外边距与缩略图占卡宽比例；换算列宽时须与渲染处一致。 */
private const val LIST_ROW_SPACING_DP = 10f
private const val LIST_ITEM_H_PADDING_DP = 5f
private const val LIST_ROW_THUMB_RATIO = 0.42f

private const val SKELETON_SECTION_COUNT = 3
private const val SKELETON_HERO_SIDE_BLOCKS = 2
private const val SKELETON_CAROUSEL_CARDS = 2
private val SKELETON_SECTION_TITLES = listOf("最新上市", "最新上传", "本日排行")

@Composable
private fun Modifier.homeHeaderHaze(hazeState: HazeState): Modifier {
    val colorScheme = MaterialTheme.colorScheme
    return hazeEffect(hazeState) {
        backgroundColor = colorScheme.surface
        tints = listOf(HazeTint(colorScheme.surface.copy(alpha = 0.72f)))
        blurRadius = 18.dp
        noiseFactor = 0.08f
        fallbackTint = HazeTint(colorScheme.surface.copy(alpha = 0.92f))
    }
}

internal fun skeletonRowCount(itemCount: Int, columns: Int): Int {
    val safeColumns = columns.coerceAtLeast(1)
    return (itemCount + safeColumns - 1) / safeColumns
}

internal fun rowThumbnailWidth(
    cfg: UiConfig,
    widthDp: Int,
    contentMaxWidth: Dp,
    columns: Int,
    isCompactWidth: Boolean
): Dp {
    if (isCompactWidth) return cfg.listThumbnailWidth
    val contentWidth = minOf(widthDp.toFloat(), contentMaxWidth.value)
    val rowWidth = (contentWidth - (columns - 1) * LIST_ROW_SPACING_DP) / columns - 2 * LIST_ITEM_H_PADDING_DP
    return (rowWidth * LIST_ROW_THUMB_RATIO)
        .coerceAtMost(cfg.listThumbnailWidth.value)
        .coerceAtLeast(56f).dp
}

private enum class HomeItemType {
    SKELETON,
    ERROR,
    REFRESH_ERROR,
    BANNER,
    SECTION,
    SECTION_HEADER,
    SECTION_VIDEO,
    SECTION_ROW,
    SECTION_CAROUSEL,
    SPACER
}

@Composable
fun HomeScreen(
    onVideoClick: (String) -> Unit = {},
    onSearchClick: (String) -> Unit = {},
    onGenreSearch: (String) -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onAuthorClick: (String) -> Unit = {},
    onViewMore: (HomeSection) -> Unit = {},
    onProfileClick: (() -> Unit)? = null,
    onComicClick: (() -> Unit)? = null,
    onVideoLongClick: (HanimeVideo) -> Unit = {},
    onOpenWatchStats: () -> Unit = {},
    onOpenSiteSettings: () -> Unit = {}
) {
    val viewModel: HomeViewModel = hiltViewModel()
    val sections by viewModel.sections.collectAsStateWithLifecycle()
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val watchLater by viewModel.watchLater.collectAsStateWithLifecycle()
    val weeklyReport by viewModel.weeklyReport.collectAsStateWithLifecycle()
    val weeklyReportVisible by viewModel.weeklyReportVisible.collectAsStateWithLifecycle()
    val banner by viewModel.banner.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val errorKind by viewModel.errorKind.collectAsStateWithLifecycle()
    val challengeHost by viewModel.challengeHost.collectAsStateWithLifecycle()
    val appPrefs = LocalAppPreferences.current
    val siteUrl by appPrefs.baseUrlFlow.collectAsStateWithLifecycle()
    var firstRunNoticeAcknowledged by rememberSaveable {
        mutableStateOf(appPrefs.hints.firstRunNoticeAcknowledged)
    }
    if (!firstRunNoticeAcknowledged) {
        FirstRunNoticeDialog(
            onAcknowledge = {
                appPrefs.hints.acknowledgeFirstRunNotice()
                firstRunNoticeAcknowledged = true
            }
        )
    }
    // 换站后回到首页必须重拉：LaunchedEffect 在页面重新进入组合时同样会重跑，是否真的换站由 VM 判定
    LaunchedEffect(siteUrl) { viewModel.refreshIfSiteChanged(siteUrl) }
    // 人机校验通过后自动重拉：否则用户要手动下拉一次才知道已经能用了
    val solvedTick by CloudflareChallenge.solvedTick.collectAsStateWithLifecycle()
    LaunchedEffect(solvedTick) {
        if (solvedTick > 0) viewModel.loadHomeData()
    }

    // 屏蔽规则只作用于发现流：继续观看与稍后观看是本机已存内容，照旧显示
    val blockedAuthors = rememberBlockedAuthors()
    val visibleSections = remember(sections, blockedAuthors) {
        if (blockedAuthors.isEmpty()) {
            sections
        } else {
            sections.mapNotNull { section ->
                val kept = section.videos.withoutBlockedAuthors(blockedAuthors)
                if (kept.isEmpty()) null else section.copy(videos = kept)
            }
        }
    }
    val visibleBanner = remember(banner, blockedAuthors) {
        banner?.takeIf { !isAuthorBlocked(it.author, blockedAuthors) }
    }

    HomeScreenContent(
        sections = visibleSections,
        continueWatching = continueWatching,
        watchLater = watchLater,
        weeklyReport = weeklyReport,
        weeklyReportVisible = weeklyReportVisible,
        banner = visibleBanner,
        isLoading = isLoading,
        isRefreshing = isRefreshing,
        error = error,
        errorKind = errorKind,
        challengeHost = challengeHost,
        siteUrl = siteUrl,
        onRefresh = { viewModel.loadHomeData() },
        onVideoClick = onVideoClick,
        onSearchClick = onSearchClick,
        onGenreSearch = onGenreSearch,
        onNavigateToSearch = onNavigateToSearch,
        onAuthorClick = onAuthorClick,
        onViewMore = onViewMore,
        onProfileClick = onProfileClick,
        onComicClick = onComicClick,
        onVideoLongClick = onVideoLongClick,
        onMarkContinueWatched = { id -> viewModel.markContinueItemWatched(id) },
        onRemoveContinueItem = { id -> viewModel.removeContinueItem(id) },
        onConsumeWatchLater = { item -> viewModel.consumeWatchLater(item) },
        onRemoveWatchLater = { id -> viewModel.removeWatchLater(id) },
        onDismissWeeklyReport = { viewModel.dismissWeeklyReport() },
        onOpenWatchStats = onOpenWatchStats,
        onOpenSiteSettings = onOpenSiteSettings
    )
}

@Composable
private fun FirstRunNoticeDialog(onAcknowledge: () -> Unit) {
    var remainingSeconds by rememberSaveable { mutableStateOf(10) }
    LaunchedEffect(Unit) {
        while (remainingSeconds > 0) {
            delay(1_000L)
            remainingSeconds -= 1
        }
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.first_run_notice_title),
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = stringResource(R.string.first_run_notice_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(
                onClick = onAcknowledge,
                enabled = remainingSeconds == 0
            ) {
                Text(
                    if (remainingSeconds > 0) {
                        stringResource(R.string.first_run_notice_acknowledge_countdown, remainingSeconds)
                    } else {
                        stringResource(R.string.first_run_notice_acknowledge)
                    }
                )
            }
        }
    )
}

@Composable
fun HomeScreenContent(
    sections: List<HomeSection>,
    continueWatching: List<WatchHistory> = emptyList(),
    watchLater: List<WatchLaterVideo> = emptyList(),
    weeklyReport: WeeklyReportStats? = null,
    weeklyReportVisible: Boolean = false,
    banner: HanimeBanner?,
    isLoading: Boolean,
    isRefreshing: Boolean = false,
    error: String? = null,
    errorKind: ErrorKind? = null,
    challengeHost: String? = null,
    siteUrl: String? = null,
    onRefresh: () -> Unit = {},
    onVideoClick: (String) -> Unit = {},
    onSearchClick: (String) -> Unit = {},
    onGenreSearch: (String) -> Unit = {},
    onNavigateToSearch: () -> Unit = {},
    onAuthorClick: (String) -> Unit = {},
    onViewMore: (HomeSection) -> Unit = {},
    onProfileClick: (() -> Unit)? = null,
    onComicClick: (() -> Unit)? = null,
    onVideoLongClick: (HanimeVideo) -> Unit = {},
    onMarkContinueWatched: (String) -> Unit = {},
    onRemoveContinueItem: (String) -> Unit = {},
    onConsumeWatchLater: (WatchLaterVideo) -> Unit = {},
    onRemoveWatchLater: (String) -> Unit = {},
    onDismissWeeklyReport: () -> Unit = {},
    onOpenWatchStats: () -> Unit = {},
    onOpenSiteSettings: () -> Unit = {}
) {
    val listState = rememberLazyStaggeredGridState()
    val hazeState = remember { HazeState() }
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }
    val scope = rememberCoroutineScope()
    val pullState = rememberPullToRefreshState()
    val sizeInfo = currentWindowSizeInfo()
    val cfg = LocalUiConfig.current
    val homeConfig = LocalHomeSectionConfig.current
    var selectedCategory by remember { mutableStateOf(categories[0].label) }

    val isCompactWidth = sizeInfo.widthClass == WindowWidthSizeClass.Compact
    val twoColumnSections = remember(sizeInfo) { homeTwoColumnSections(sizeInfo) }
    val suggestSiteChange = errorKind != null && errorKind != ErrorKind.UNKNOWN
    val columns = remember(sizeInfo, cfg, twoColumnSections) {
        homeSectionColumns(cfg, sizeInfo, twoColumnSections).coerceAtLeast(1)
    }
    val hasSideContent = continueWatching.isNotEmpty() || watchLater.isNotEmpty()
    val heroLayout = remember(sizeInfo, hasSideContent) {
        homeHeroLayout(sizeInfo.widthDp, sizeInfo.heightDp, sizeInfo.contentMaxWidth, hasSideContent)
    }
    val twoColumnHero = heroLayout.twoColumn && banner != null
    val feedPlan = remember(
        sections, homeConfig, sizeInfo.widthClass, columns, twoColumnSections,
        error != null, sections.isNotEmpty(),
        twoColumnHero, banner != null, continueWatching.isNotEmpty(), watchLater.isNotEmpty(),
        weeklyReportVisible, weeklyReport != null
    ) {
        planHomeFeed(
            HomeFeedInput(
                sections = sections,
                homeConfig = homeConfig,
                widthClass = sizeInfo.widthClass,
                columns = columns,
                twoColumnSections = twoColumnSections,
                showRefreshError = error != null && sections.isNotEmpty(),
                twoColumnHero = twoColumnHero,
                hasBanner = banner != null,
                hasContinueWatching = continueWatching.isNotEmpty(),
                hasWatchLater = watchLater.isNotEmpty(),
                showWeeklyReport = weeklyReportVisible && weeklyReport != null
            )
        )
    }
    val plans = feedPlan.plans
    val sectionEntries = feedPlan.entries
    // 多列时缩略图须按列宽等比缩小：固定 150dp 会把文字区压到几 dp。比例取 0.42，
    // 与手机单列下缩略图占卡宽的比例（150 / 340）一致
    val rowThumbnailWidth = remember(cfg.listThumbnailWidth, columns, sizeInfo, isCompactWidth) {
        rowThumbnailWidth(cfg, sizeInfo.widthDp, sizeInfo.contentMaxWidth, columns, isCompactWidth)
    }
    val sectionTitleToIndex = feedPlan.sectionTitleToIndex
    val layoutSignature = listOf(sizeInfo.widthDp, sizeInfo.heightDp, columns, twoColumnSections, twoColumnHero)
    val anchorState = rememberHomeFeedAnchorState(listState)
    DisposableEffect(layoutSignature) {
        onDispose { anchorState.capture(feedPlan) }
    }
    LaunchedEffect(layoutSignature) {
        anchorState.restore(feedPlan)
    }

    val context = LocalContext.current
    LaunchedEffect(plans, sectionTitleToIndex, listState, context) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (scrolling) return@collect
                val lastVisible = listState.layoutInfo.visibleItemsInfo
                    .maxOfOrNull { it.index } ?: return@collect
                val belowUrls = plans.asSequence()
                    .filter { (sectionTitleToIndex[it.section.title] ?: Int.MAX_VALUE) > lastVisible }
                    .take(PREFETCH_SECTION_COUNT)
                    .flatMap { it.videos }
                    .map { it.thumbnailUrl }
                    .toList()
                ThumbnailPrefetcher.prefetch(context, belowUrls)
            }
    }

    PullToRefreshBox(
        // 只响应刷新态：首屏加载由内容区的骨架屏表达，两者不再共用一个标志位
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = pullState,
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        ResponsiveContent {
            Box(modifier = Modifier.fillMaxSize()) {
                // 状态栏内边距已由外层 PullToRefreshBox 提供，这里不再叠加，否则顶部留白翻倍
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(if (twoColumnSections) 2 else 1),
                    state = listState,
                    contentPadding = PaddingValues(top = headerHeight),
                    horizontalArrangement = Arrangement.spacedBy(HOME_SECTION_GAP),
                    modifier = Modifier
                        .fillMaxWidth()
                        .hazeSource(hazeState)
                ) {
        if (isLoading) {
            item(key = "home-loading", contentType = HomeItemType.SKELETON, span = StaggeredGridItemSpan.FullLine) {
                HomeSkeletonScreen()
            }
        } else if (error != null && sections.isEmpty()) {
            item(key = "home-error", contentType = HomeItemType.ERROR, span = StaggeredGridItemSpan.FullLine) {
                KaomojiErrorView(
                    message = error,
                    onRetry = onRefresh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = (sizeInfo.heightDp * 0.6f).dp),
                    actionLabel = challengeHost?.let { stringResource(R.string.error_action_verify) },
                    onAction = challengeHost?.let { host -> { CloudflareChallenge.request(host) } },
                    secondaryActionLabel = if (suggestSiteChange) {
                        stringResource(R.string.error_action_change_site)
                    } else {
                        null
                    },
                    onSecondaryAction = if (suggestSiteChange) onOpenSiteSettings else null
                )
            }
        } else {
            if (error != null && sections.isNotEmpty()) {
                item(key = "home-refresh-error", contentType = HomeItemType.REFRESH_ERROR, span = StaggeredGridItemSpan.FullLine) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { onRefresh() }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = error.orEmpty(),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(R.string.common_retry),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }

            val heroBanner = banner
            if (twoColumnHero) {
                item(key = "home-hero", contentType = HomeItemType.BANNER, span = StaggeredGridItemSpan.FullLine) {
                    HomeHeroRow(
                        banner = heroBanner,
                        layout = heroLayout,
                        continueWatching = continueWatching,
                        watchLater = watchLater,
                        onPlayClick = { onVideoClick(heroBanner.videoUrl) },
                        onSearchClick = onSearchClick,
                        onContinueClick = { history -> onVideoClick(history.videoUrl) },
                        onMarkWatched = { history -> onMarkContinueWatched(history.id) },
                        onRemoveContinue = { history -> onRemoveContinueItem(history.id) },
                        onWatchLaterClick = { item ->
                            onConsumeWatchLater(item)
                            onVideoClick(item.videoUrl)
                        },
                        onRemoveWatchLater = { item -> onRemoveWatchLater(item.id) }
                    )
                }
            } else {
                banner?.let {
                    item(key = "home-banner", contentType = HomeItemType.BANNER, span = StaggeredGridItemSpan.FullLine) {
                        Banner(
                            bannerData = it,
                            onPlayClick = { onVideoClick(it.videoUrl) },
                            onSearchClick = onSearchClick,
                            onTagClick = onSearchClick,
                            height = heroLayout.height.takeIf { height -> height.value > 0f }
                        )
                    }
                }

                if (continueWatching.isNotEmpty()) {
                    item(key = "home-continue-watching", contentType = HomeItemType.BANNER, span = StaggeredGridItemSpan.FullLine) {
                        ContinueWatchingSection(
                            items = continueWatching,
                            onItemClick = { history -> onVideoClick(history.videoUrl) },
                            onMarkWatched = { history -> onMarkContinueWatched(history.id) },
                            onRemove = { history -> onRemoveContinueItem(history.id) },
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                }

                if (watchLater.isNotEmpty()) {
                    item(key = "home-watch-later", contentType = HomeItemType.BANNER, span = StaggeredGridItemSpan.FullLine) {
                        WatchLaterSection(
                            items = watchLater,
                            onItemClick = { item ->
                                onConsumeWatchLater(item)
                                onVideoClick(item.videoUrl)
                            },
                            onRemove = { item -> onRemoveWatchLater(item.id) },
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                    }
                }
            }

            if (weeklyReportVisible && weeklyReport != null) {
                item(key = "home-weekly-report", contentType = HomeItemType.BANNER, span = StaggeredGridItemSpan.FullLine) {
                    WeeklyReportCard(
                        stats = weeklyReport,
                        onDismiss = onDismissWeeklyReport,
                        onOpenStats = onOpenWatchStats,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }

            sectionEntries.forEach { entry ->
                when (entry.kind) {
                    SectionEntryKind.BLOCK -> item(key = entry.key, contentType = HomeItemType.SECTION) {
                        SectionBlock(
                            plan = entry.plan,
                            columns = columns,
                            rowThumbnailWidth = rowThumbnailWidth,
                            onVideoClick = onVideoClick,
                            onAuthorClick = onAuthorClick,
                            onVideoLongClick = onVideoLongClick,
                            onViewMore = onViewMore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (twoColumnSections) HOME_SIDE_PADDING else 0.dp)
                        )
                    }

                    SectionEntryKind.HEADER -> item(key = entry.key, contentType = HomeItemType.SECTION_HEADER) {
                        SectionHeaderRow(plan = entry.plan, onViewMore = onViewMore)
                    }

                    SectionEntryKind.VIDEO -> item(key = entry.key, contentType = HomeItemType.SECTION_VIDEO) {
                        entry.videos.firstOrNull()?.let { video ->
                            VideoListItem(
                                video = video,
                                onClick = { onVideoClick(video.videoUrl) },
                                onAuthorClick = onAuthorClick,
                                onLongClick = { onVideoLongClick(video) },
                                modifier = Modifier.padding(
                                    start = 10.dp,
                                    end = 10.dp,
                                    top = 3.dp,
                                    bottom = if (entry.bottomGap) 9.dp else 3.dp
                                )
                            )
                        }
                    }

                    SectionEntryKind.ROW -> item(key = entry.key, contentType = HomeItemType.SECTION_ROW) {
                        SectionVideoRow(
                            plan = entry.plan,
                            videos = entry.videos,
                            columns = columns,
                            rowThumbnailWidth = rowThumbnailWidth,
                            bottomGap = entry.bottomGap,
                            onVideoClick = onVideoClick,
                            onAuthorClick = onAuthorClick,
                            onVideoLongClick = onVideoLongClick
                        )
                    }

                    SectionEntryKind.CAROUSEL -> item(key = entry.key, contentType = HomeItemType.SECTION_CAROUSEL) {
                        SectionCarouselRow(
                            plan = entry.plan,
                            bottomGap = entry.bottomGap,
                            onVideoClick = onVideoClick,
                            onAuthorClick = onAuthorClick,
                            onVideoLongClick = onVideoLongClick
                        )
                    }
                }
            }

            item(key = "home-bottom-spacer", contentType = HomeItemType.SPACER, span = StaggeredGridItemSpan.FullLine) {
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
        }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .onGloballyPositioned { headerHeight = with(density) { it.size.height.toDp() } }
                ) {
                    Header(
                        siteUrl = siteUrl,
                        onSearchNavigate = onNavigateToSearch,
                        onProfileClick = onProfileClick,
                        onComicClick = onComicClick,
                        modifier = Modifier.homeHeaderHaze(hazeState)
                    )
                    if (cfg.homeShowCategoryBar) {
                        CategoryScroll(
                            selectedCategory = selectedCategory,
                            onCategorySelected = { category ->
                                selectedCategory = category
                                val targetIndex = sectionTitleToIndex[category]
                                if (targetIndex != null) {
                                    scope.launch {
                                        val offset = with(density) { (headerHeight + 8.dp).toPx() }
                                        listState.animateScrollToItem(targetIndex, scrollOffset = -offset.roundToInt())
                                    }
                                } else {
                                    onGenreSearch(category)
                                }
                            },
                            modifier = Modifier.homeHeaderHaze(hazeState)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroRow(
    banner: HanimeBanner,
    layout: HomeHeroLayout,
    continueWatching: List<WatchHistory>,
    watchLater: List<WatchLaterVideo>,
    onPlayClick: () -> Unit,
    onSearchClick: (String) -> Unit,
    onContinueClick: (WatchHistory) -> Unit,
    onMarkWatched: (WatchHistory) -> Unit,
    onRemoveContinue: (WatchHistory) -> Unit,
    onWatchLaterClick: (WatchLaterVideo) -> Unit,
    onRemoveWatchLater: (WatchLaterVideo) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HOME_SIDE_PADDING),
        horizontalArrangement = Arrangement.spacedBy(HERO_GAP)
    ) {
        Box(modifier = Modifier.width(layout.bannerWidth)) {
            Banner(
                bannerData = banner,
                onPlayClick = onPlayClick,
                onSearchClick = onSearchClick,
                onTagClick = onSearchClick,
                height = layout.height
            )
        }
        Column(modifier = Modifier.width(layout.sideWidth)) {
            if (continueWatching.isNotEmpty()) {
                ContinueWatchingSection(
                    items = continueWatching,
                    onItemClick = onContinueClick,
                    onMarkWatched = onMarkWatched,
                    onRemove = onRemoveContinue
                )
            }
            if (watchLater.isNotEmpty()) {
                WatchLaterSection(
                    items = watchLater,
                    onItemClick = onWatchLaterClick,
                    onRemove = onRemoveWatchLater
                )
            }
        }
    }
}

@Composable
private fun SectionBlock(
    plan: SectionPlan,
    columns: Int,
    rowThumbnailWidth: Dp,
    onVideoClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onVideoLongClick: (HanimeVideo) -> Unit,
    onViewMore: (HomeSection) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        SectionHeaderRow(plan = plan, onViewMore = onViewMore)

        when (plan.mode) {
            SectionRenderMode.LIST_COLUMN -> plan.videos.forEach { video ->
                VideoListItem(
                    video = video,
                    onClick = { onVideoClick(video.videoUrl) },
                    onAuthorClick = onAuthorClick,
                    onLongClick = { onVideoLongClick(video) },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }

            SectionRenderMode.LIST_ROWS, SectionRenderMode.GRID_ROWS -> plan.rowVideos.forEach { row ->
                SectionVideoRow(
                    plan = plan,
                    videos = row,
                    columns = columns,
                    rowThumbnailWidth = rowThumbnailWidth,
                    bottomGap = false,
                    onVideoClick = onVideoClick,
                    onAuthorClick = onAuthorClick,
                    onVideoLongClick = onVideoLongClick
                )
            }

            SectionRenderMode.CAROUSEL -> SectionCarouselRow(
                plan = plan,
                bottomGap = false,
                onVideoClick = onVideoClick,
                onAuthorClick = onAuthorClick,
                onVideoLongClick = onVideoLongClick
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun SectionHeaderRow(plan: SectionPlan, onViewMore: (HomeSection) -> Unit) {
    val section = plan.section
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = homeSectionTitleResMap[section.title]?.let { stringResource(it) } ?: section.title,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { onViewMore(section) }
        ) {
            Text(
                text = stringResource(R.string.common_view_more),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SectionVideoRow(
    plan: SectionPlan,
    videos: List<HanimeVideo>,
    columns: Int,
    rowThumbnailWidth: Dp,
    bottomGap: Boolean,
    onVideoClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onVideoLongClick: (HanimeVideo) -> Unit
) {
    val grid = plan.mode == SectionRenderMode.GRID_ROWS
    Row(
        horizontalArrangement = Arrangement.spacedBy(
            if (grid) 10.dp else LIST_ROW_SPACING_DP.dp
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (grid) 10.dp else 0.dp,
                end = if (grid) 10.dp else 0.dp,
                bottom = if (bottomGap) 6.dp else 0.dp
            )
    ) {
        videos.forEach { video ->
            if (grid) {
                VideoGridCard(
                    video = video,
                    onClick = { onVideoClick(video.videoUrl) },
                    onAuthorClick = onAuthorClick,
                    onLongClick = { onVideoLongClick(video) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                VideoListItem(
                    video = video,
                    onClick = { onVideoClick(video.videoUrl) },
                    onAuthorClick = onAuthorClick,
                    onLongClick = { onVideoLongClick(video) },
                    thumbnailWidth = rowThumbnailWidth,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = LIST_ITEM_H_PADDING_DP.dp, vertical = 3.dp)
                )
            }
        }
        repeat(columns - videos.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SectionCarouselRow(
    plan: SectionPlan,
    bottomGap: Boolean,
    onVideoClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onVideoLongClick: (HanimeVideo) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(bottom = if (bottomGap) 6.dp else 0.dp)
    ) {
        items(plan.videos, key = { it.videoUrl }) { video ->
            VideoCard(
                video = video,
                onClick = { onVideoClick(video.videoUrl) },
                onAuthorClick = onAuthorClick,
                onLongClick = { onVideoLongClick(video) },
                targetWidth = CAROUSEL_CARD_WIDTH,
                modifier = Modifier.width(CAROUSEL_CARD_WIDTH)
            )
        }
    }
}

/** 首页骨架屏：加载时模拟首页布局的占位。 */
@Composable
private fun HomeSkeletonScreen() {
    // 闪烁动画：alpha 在 0.3f ~ 0.6f 循环，时长 1000ms
    val transition = rememberInfiniteTransition(label = "skeleton-shimmer")
    val shimmerAlpha = transition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton-alpha"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
    ) {
        val cfg = LocalUiConfig.current
        val homeConfig = LocalHomeSectionConfig.current
        val sizeInfo = currentWindowSizeInfo()
        val twoColumnSections = remember(sizeInfo) { homeTwoColumnSections(sizeInfo) }
        val heroLayout = remember(sizeInfo, twoColumnSections) {
            homeHeroLayout(sizeInfo.widthDp, sizeInfo.heightDp, sizeInfo.contentMaxWidth, hasSideContent = twoColumnSections)
        }
        // Banner 骨架占位：宽屏与内容态同样分两栏，避免加载完成时整块换形
        if (heroLayout.twoColumn) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HOME_SIDE_PADDING),
                horizontalArrangement = Arrangement.spacedBy(HERO_GAP)
            ) {
                SkeletonHeroBox(
                    shimmerAlpha = shimmerAlpha,
                    modifier = Modifier
                        .width(heroLayout.bannerWidth)
                        .height(heroLayout.height)
                )
                Column(
                    modifier = Modifier.width(heroLayout.sideWidth),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    repeat(SKELETON_HERO_SIDE_BLOCKS) {
                        SkeletonHeroBox(
                            shimmerAlpha = shimmerAlpha,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(heroLayout.height / SKELETON_HERO_SIDE_BLOCKS)
                        )
                    }
                }
            }
        } else {
            SkeletonHeroBox(
                shimmerAlpha = shimmerAlpha,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (heroLayout.height.value > 0f) heroLayout.height else cfg.bannerHeight)
            )
        }
        val columns = remember(sizeInfo, cfg, twoColumnSections) {
            homeSectionColumns(cfg, sizeInfo, twoColumnSections).coerceAtLeast(1)
        }
        val modes = remember(homeConfig, sizeInfo.widthClass, twoColumnSections) {
            (SKELETON_SECTION_TITLES + homeConfig.order).distinct()
                .map { renderMode(homeConfig.layoutFor(it), sizeInfo.widthClass, twoColumnSections) }
        }
        val skeletonModes = List(SKELETON_SECTION_COUNT) { index ->
            modes.getOrElse(index) { SectionRenderMode.LIST_COLUMN }
        }
        val skeletonRows = if (twoColumnSections) skeletonModes.chunked(2) else skeletonModes.map { listOf(it) }
        skeletonRows.forEach { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (twoColumnSections) HOME_SIDE_PADDING else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(HOME_SECTION_GAP)
            ) {
                pair.forEach { mode ->
                    SkeletonSection(
                        mode = mode,
                        columns = columns,
                        itemCount = homeConfig.visibleCount,
                        shimmerAlpha = shimmerAlpha,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (twoColumnSections && pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun SkeletonHeroBox(shimmerAlpha: State<Float>, modifier: Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .graphicsLayer { alpha = shimmerAlpha.value }
    )
}

@Composable
private fun SkeletonSection(
    mode: SectionRenderMode,
    columns: Int,
    itemCount: Int,
    shimmerAlpha: State<Float>,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .padding(horizontal = 15.dp, vertical = 8.dp)
                .size(width = 120.dp, height = 18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surface)
                .graphicsLayer { alpha = shimmerAlpha.value }
        )
        when (mode) {
            SectionRenderMode.LIST_COLUMN -> repeat(itemCount) {
                SkeletonVideoRow(shimmerAlpha = shimmerAlpha)
            }
            SectionRenderMode.LIST_ROWS -> repeat(skeletonRowCount(itemCount, columns)) {
                SkeletonCompactRow(shimmerAlpha = shimmerAlpha, columns = columns)
            }
            SectionRenderMode.GRID_ROWS -> repeat(skeletonRowCount(itemCount, columns)) {
                SkeletonGridRow(shimmerAlpha = shimmerAlpha, columns = columns)
            }
            SectionRenderMode.CAROUSEL -> SkeletonCarousel(shimmerAlpha = shimmerAlpha)
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

/** 骨架视频列表行：整宽紧凑行，左缩略图按 listThumbnailWidth / thumbnailAspectRatio 取值 + 右两行文字占位，与内容区 VideoListItem 布局一致。 */
@Composable
private fun SkeletonVideoRow(shimmerAlpha: State<Float>) {
    val cfg = LocalUiConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 缩略图占位
        Box(
            modifier = Modifier
                .width(cfg.listThumbnailWidth)
                .aspectRatio(cfg.thumbnailAspectRatio)
                .clip(RoundedCornerShape(cfg.listThumbnailCornerRadius))
                .background(MaterialTheme.colorScheme.surface)
                .graphicsLayer { alpha = shimmerAlpha.value }
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
        ) {
            // 标题占位（两行）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .graphicsLayer { alpha = shimmerAlpha.value }
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .width(100.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .graphicsLayer { alpha = shimmerAlpha.value }
            )
        }
    }
}

@Composable
private fun SkeletonCompactRow(shimmerAlpha: State<Float>, columns: Int) {
    val cfg = LocalUiConfig.current
    val sizeInfo = currentWindowSizeInfo()
    val thumbnailWidth = rowThumbnailWidth(
        cfg = cfg,
        widthDp = sizeInfo.widthDp,
        contentMaxWidth = sizeInfo.contentMaxWidth,
        columns = columns,
        isCompactWidth = false
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = LIST_ITEM_H_PADDING_DP.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(LIST_ROW_SPACING_DP.dp)
    ) {
        repeat(columns) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .width(thumbnailWidth)
                        .aspectRatio(cfg.thumbnailAspectRatio)
                        .clip(RoundedCornerShape(cfg.listThumbnailCornerRadius))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
            }
        }
    }
}

@Composable
private fun SkeletonGridRow(shimmerAlpha: State<Float>, columns: Int) {
    val cfg = LocalUiConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(columns) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(cfg.thumbnailAspectRatio)
                        .clip(RoundedCornerShape(cfg.cardCornerRadius))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
            }
        }
    }
}

@Composable
private fun SkeletonCarousel(shimmerAlpha: State<Float>) {
    val cfg = LocalUiConfig.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(SKELETON_CAROUSEL_CARDS) {
            Column(modifier = Modifier.width(CAROUSEL_CARD_WIDTH)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(cfg.thumbnailAspectRatio)
                        .clip(RoundedCornerShape(cfg.cardCornerRadius))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .graphicsLayer { alpha = shimmerAlpha.value }
                )
            }
        }
    }
}
