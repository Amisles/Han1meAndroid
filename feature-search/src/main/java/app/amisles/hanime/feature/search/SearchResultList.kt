package app.amisles.hanime.feature.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.components.VideoGridCard
import app.amisles.hanime.core.ui.components.VideoListItem
import app.amisles.hanime.core.ui.theme.LocalUiConfig
import app.amisles.hanime.domain.model.HanimeVideo

@Composable
internal fun SearchResultList(
    videos: List<HanimeVideo>,
    isGridMode: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: Boolean,
    hasMore: Boolean,
    totalPages: Int,
    gridState: LazyGridState,
    listState: LazyListState,
    onVideoClick: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onVideoLongClick: (HanimeVideo) -> Unit,
    onLoadMore: () -> Unit,
    hiddenVideos: List<HanimeVideo> = emptyList(),
    hiddenExpanded: Boolean = false,
    onToggleHidden: () -> Unit = {}
) {
    if (isGridMode) {
        // 网格列数按「实测可用宽度」算而非只看宽度档位，横屏手机 / 分屏 / 折叠屏都能正确响应
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val cfg = LocalUiConfig.current
            val columns = remember(maxWidth, cfg) { cfg.gridColumnsFor(maxWidth) }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(columns),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 15.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 80.dp)
            ) {
                if (hiddenVideos.isNotEmpty()) {
                    item(key = "search_blocked_banner", span = { GridItemSpan(maxLineSpan) }) {
                        SearchBlockedBanner(
                            count = hiddenVideos.size,
                            expanded = hiddenExpanded,
                            onToggle = onToggleHidden
                        )
                    }
                    if (hiddenExpanded) {
                        item(key = "search_blocked_section", span = { GridItemSpan(maxLineSpan) }) {
                            SearchBlockedSectionLabel()
                        }
                        items(items = hiddenVideos, key = { "blocked_" + it.id }) { video ->
                            VideoGridCard(
                                video = video,
                                onClick = { onVideoClick(video.videoUrl) },
                                onAuthorClick = onAuthorClick,
                                onLongClick = { onVideoLongClick(video) }
                            )
                        }
                    }
                }

                items(items = videos, key = { it.id }) { video ->
                    VideoGridCard(
                        video = video,
                        onClick = { onVideoClick(video.videoUrl) },
                        onAuthorClick = onAuthorClick,
                        onLongClick = { onVideoLongClick(video) }
                    )
                }

                // 网格页脚需横跨整行，故显式指定 span
                if (isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SearchLoadMoreIndicator()
                    }
                } else if (loadMoreError) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SearchLoadMoreRetry(onRetry = { onLoadMore() })
                    }
                } else if (!hasMore && videos.isNotEmpty() && totalPages > 1) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        SearchNoMoreHint()
                    }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 80.dp)
        ) {
            if (hiddenVideos.isNotEmpty()) {
                item(key = "search_blocked_banner") {
                    SearchBlockedBanner(
                        count = hiddenVideos.size,
                        expanded = hiddenExpanded,
                        onToggle = onToggleHidden
                    )
                }
                if (hiddenExpanded) {
                    item(key = "search_blocked_section") {
                        SearchBlockedSectionLabel()
                    }
                    items(items = hiddenVideos, key = { "blocked_" + it.id }) { video ->
                        VideoListItem(
                            video = video,
                            onClick = { onVideoClick(video.videoUrl) },
                            onAuthorClick = onAuthorClick,
                            onLongClick = { onVideoLongClick(video) }
                        )
                    }
                }
            }

            items(items = videos, key = { it.id }) { video ->
                VideoListItem(
                    video = video,
                    onClick = { onVideoClick(video.videoUrl) },
                    onAuthorClick = onAuthorClick,
                    onLongClick = { onVideoLongClick(video) }
                )
            }

            // 加载中指示器（自动触发加载时显示）
            if (isLoadingMore) {
                item { SearchLoadMoreIndicator() }
            } else if (loadMoreError) {
                item { SearchLoadMoreRetry(onRetry = { onLoadMore() }) }
            } else if (!hasMore && videos.isNotEmpty() && totalPages > 1) {
                item { SearchNoMoreHint() }
            }
        }
    }
}

@Composable
private fun SearchBlockedBanner(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Block,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.search_blocked_hidden_count, count),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(
                if (expanded) R.string.search_blocked_collapse else R.string.search_blocked_expand
            ),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SearchBlockedSectionLabel() {
    Text(
        text = stringResource(R.string.search_blocked_section),
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 2.dp, top = 2.dp)
    )
}
