package app.amisles.hanime.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.model.HanimeVideo

/**
 * 视频卡片长按快捷菜单：收藏 / 下载 / 稍后观看 / 分享 / 搜索相关视频。
 *
 * 动作的可用性由调用方决定：[onFavorite] 为 null 时整个收藏项隐藏，避免在收藏页里出现
 * 「收藏」这种自指操作；[isFavorite] 只切换该项的图标与「收藏 / 取消收藏」文案。
 * [onDownload] 为 null 时隐藏下载项（无法拿到 videoId 的场景，如无 id 的列表项）；
 * [onWatchLater] 为 null 时隐藏稍后观看项，[isWatchLater] 决定其文案。
 * [onBlockAuthor] 为 null 时隐藏屏蔽作者项（作者名为空的长按场景）；
 * [isBlockedAuthor] 为真时该项改为「取消屏蔽」，与详情页的开关语义保持一致。
 */
@Composable
fun VideoActionSheet(
    video: HanimeVideo,
    isFavorite: Boolean,
    onFavorite: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onShare: () -> Unit,
    onSearchRelated: () -> Unit,
    onDismiss: () -> Unit,
    onWatchLater: (() -> Unit)? = null,
    isWatchLater: Boolean = false,
    onBlockAuthor: (() -> Unit)? = null,
    isBlockedAuthor: Boolean = false
) {
    val items = buildList {
        if (onFavorite != null) {
            add(
                ActionSheetItem(
                    icon = if (isFavorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    label = stringResource(if (isFavorite) R.string.detail_unfavorite else R.string.detail_favorite),
                    onClick = onFavorite
                )
            )
        }
        if (onDownload != null) {
            add(ActionSheetItem(Icons.Filled.Download, stringResource(R.string.detail_download), onDownload))
        }
        if (onWatchLater != null) {
            add(
                ActionSheetItem(
                    icon = Icons.Outlined.WatchLater,
                    label = stringResource(
                        if (isWatchLater) R.string.watch_later_remove else R.string.watch_later_add
                    ),
                    onClick = onWatchLater
                )
            )
        }
        add(ActionSheetItem(Icons.Filled.Share, stringResource(R.string.detail_share), onShare))
        add(ActionSheetItem(Icons.Filled.Search, stringResource(R.string.card_search_related), onSearchRelated))
        if (onBlockAuthor != null) {
            add(
                ActionSheetItem(
                    icon = if (isBlockedAuthor) Icons.Filled.Block else Icons.Outlined.Block,
                    label = stringResource(
                        if (isBlockedAuthor) R.string.unblock_author_action
                        else R.string.block_author_action,
                        video.author
                    ),
                    onClick = onBlockAuthor
                )
            )
        }
    }
    ActionBottomSheet(title = video.title, items = items, onDismiss = onDismiss)
}
