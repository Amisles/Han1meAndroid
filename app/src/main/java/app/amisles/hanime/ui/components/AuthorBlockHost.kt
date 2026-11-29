package app.amisles.hanime.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.theme.LocalAppPreferences
import app.amisles.hanime.core.ui.util.AppSnackbar
import app.amisles.hanime.core.ui.util.AuthorBlockCommand
import app.amisles.hanime.core.ui.util.AuthorBlockRequests
import kotlinx.coroutines.delay

private const val AUTHOR_BLOCK_WINDOW_SECONDS = 5

private data class PendingAuthorBlock(val author: String, val token: Long)

/**
 * 屏蔽作者的撤销窗口。
 *
 * 屏蔽不立即落库：卡片要留在原地，等倒计时走完才随 [app.amisles.hanime.domain.repository.ContentFilterSettings.blockedAuthorsFlow]
 * 一起消失。这样点错也能撤回，且不需要重新请求列表。
 */
@Composable
fun BoxScope.AuthorBlockHost() {
    val settings = LocalAppPreferences.current
    val resources = LocalResources.current
    var pending by remember { mutableStateOf<PendingAuthorBlock?>(null) }
    var remaining by remember { mutableIntStateOf(AUTHOR_BLOCK_WINDOW_SECONDS) }
    var token by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        AuthorBlockRequests.commands.collect { command ->
            when (command) {
                is AuthorBlockCommand.Block -> {
                    // 只留一个可撤回的窗口：上一条请求先落库，再开始新的倒计时
                    pending?.let { settings.blockAuthor(it.author) }
                    remaining = AUTHOR_BLOCK_WINDOW_SECONDS
                    pending = PendingAuthorBlock(command.author, ++token)
                }
                AuthorBlockCommand.CancelPending -> pending = null
            }
        }
    }

    // 把倒计时中的作者同步给界面：详情页 / 长按菜单据此显示「待生效」并支持再点一次撤回
    LaunchedEffect(pending?.author) {
        AuthorBlockRequests.publishPending(pending?.author)
    }

    val current = pending
    if (current != null) {
        LaunchedEffect(current) {
            while (remaining > 0) {
                delay(1_000L)
                remaining -= 1
            }
            settings.blockAuthor(current.author)
            pending = null
            AppSnackbar.show(resources.getString(R.string.author_block_done, current.author))
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 15.dp, end = 15.dp, bottom = 96.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 6.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.author_block_pending,
                        current.author,
                        remaining
                    ),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { pending = null }) {
                    Text(
                        text = stringResource(R.string.author_block_undo),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = {
                        settings.blockAuthor(current.author)
                        pending = null
                        AppSnackbar.show(
                            resources.getString(R.string.author_block_done, current.author)
                        )
                    }
                ) {
                    Text(
                        text = stringResource(R.string.author_block_confirm),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
