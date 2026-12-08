package app.amisles.hanime.feature.download

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadTask
import app.amisles.hanime.core.common.util.formatBytes
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.model.DownloadErrorCode
import app.amisles.hanime.domain.model.TranslationError
import app.amisles.hanime.domain.model.TranslationStage
import app.amisles.hanime.domain.model.TranslationStatus
import app.amisles.hanime.domain.model.VideoTranslationJob
import app.amisles.hanime.core.ui.components.PrivacyAwareAsyncImage
import app.amisles.hanime.core.ui.theme.surfaceEdge
import coil3.compose.AsyncImage
import java.util.Locale

private val QUALITY_RESOLUTION_REGEX = Regex("\\((\\d+p)\\)")
private val BARE_RESOLUTION_REGEX = Regex("\\d{3,4}p")

/**
 * 下载条目的交互回调。
 *
 * 原先 [DownloadTaskItem] 有 8 个带默认值的回调参数：调用点按分组视图 / 扁平视图 / 选择模式
 * 各传一部分，漏传不会编译失败，只会让某个按钮静默失效。收拢成一个对象后，调用点能整体看出
 * 「这个视图支持哪些操作」，新增按钮也不会再扩散参数列表。
 */
@Immutable
internal data class DownloadItemActions(
    val onToggleSelection: () -> Unit = {},
    val onPauseClick: () -> Unit = {},
    val onResumeClick: () -> Unit = {},
    val onCancelClick: () -> Unit = {},
    val onRetryClick: () -> Unit = {},
    val onPlayClick: () -> Unit = {},
    val onRenameClick: () -> Unit = {},
    val onDeleteClick: () -> Unit = {},
    val onMoveToFront: () -> Unit = {},
    val onTranslateClick: (() -> Unit)? = null,
    val onCancelTranslationClick: (() -> Unit)? = null,
)

@Composable
internal fun SectionHeader(
    title: String,
    isSelectionMode: Boolean,
    tasks: List<DownloadTask>,
    selectedIds: Set<Int>,
    onToggleAll: (Boolean) -> Unit
) {
    val allSelected = tasks.all { it.id in selectedIds }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = allSelected,
                onCheckedChange = { onToggleAll(allSelected) },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
internal fun DownloadTaskItem(
    task: DownloadTask,
    actions: DownloadItemActions,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    translation: VideoTranslationJob? = null,
    translated: Boolean = false,
) {
    val progress = if (task.totalBytes > 0) {
        task.downloadedBytes.toFloat() / task.totalBytes.toFloat()
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 4.dp)
            .background(
                if (isSelectionMode && isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else MaterialTheme.colorScheme.surface,
                RoundedCornerShape(8.dp)
            )
            .surfaceEdge(RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            // 已完成项整卡可点即播放；选中模式优先切换选中态。其余状态不可点，避免出现无响应的点击反馈
            .clickable(
                enabled = isSelectionMode || task.status == DownloadStatus.COMPLETED
            ) {
                if (isSelectionMode) actions.onToggleSelection() else actions.onPlayClick()
            }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isSelectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { actions.onToggleSelection() },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.size(24.dp)
            )
        }

        Box(
            modifier = Modifier
                .width(112.dp)
                .height(63.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.3f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (task.status == DownloadStatus.COMPLETED && task.thumbnailUrl.isNotEmpty()) {
                PrivacyAwareAsyncImage(
                    model = task.thumbnailUrl,
                    contentDescription = task.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text(
                    text = resolutionLabel(task.quality),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = task.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )

            if (task.status == DownloadStatus.DOWNLOADING) {
                Text(
                    text = "${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.background, RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(3.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                    )
                }
                val statusText = if (task.speedBps > 0L && task.totalBytes > 0L) {
                    val remainingMs = (task.totalBytes - task.downloadedBytes).coerceAtLeast(0L) * 1000L / task.speedBps
                    stringResource(
                        R.string.download_speed_eta,
                        formatBytes(task.speedBps),
                        formatEtaText(remainingMs)
                    )
                } else {
                    stringResource(R.string.download_downloading)
                }
                Text(
                    text = statusText,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 3.dp)
                )
            } else if (task.status == DownloadStatus.COMPLETED) {
                Text(
                    text = formatBytes(task.totalBytes),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = stringResource(R.string.download_completed),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 3.dp)
                )
                if (translation != null) {
                    Text(
                        text = translationStatusText(translation),
                        fontSize = 10.sp,
                        color = if (translation.status == TranslationStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (translation.isActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .height(3.dp)
                                .background(MaterialTheme.colorScheme.background, RoundedCornerShape(2.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(translation.progress.coerceIn(0f, 1f))
                                    .height(3.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                            )
                        }
                    }
                } else if (translated) {
                    Text(
                        text = stringResource(R.string.translate_state_completed),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else if (task.status == DownloadStatus.PENDING) {
                Text(
                    text = stringResource(R.string.download_pending),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            } else if (task.status == DownloadStatus.FAILED) {
                Text(
                    text = formatBytes(task.downloadedBytes) + " / " + formatBytes(task.totalBytes),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = stringResource(R.string.download_failed),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 3.dp)
                )
                // 展示细分失败原因（如网络超时、HTTP 4xx/5xx）
                if (task.errorMessage.isNotBlank()) {
                    Text(
                        text = downloadErrorText(task.errorMessage),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else if (task.status == DownloadStatus.PAUSED) {
                Text(
                    text = "${formatBytes(task.downloadedBytes)} / ${formatBytes(task.totalBytes)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = stringResource(R.string.download_paused),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }

        if (!isSelectionMode) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    task.status == DownloadStatus.DOWNLOADING -> {
                        IconButton(
                            onClick = actions.onPauseClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = stringResource(R.string.download_pause),
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    task.status == DownloadStatus.PAUSED -> {
                        IconButton(
                            onClick = actions.onResumeClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.download_resume),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    task.status == DownloadStatus.FAILED -> {
                        IconButton(
                            onClick = actions.onRetryClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.common_retry),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    task.status == DownloadStatus.PENDING -> {
                        IconButton(
                            onClick = actions.onMoveToFront,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerticalAlignTop,
                                contentDescription = stringResource(R.string.download_queue_move_front),
                                tint = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // 进行中的翻译优先占位：此时再点一次只会被排队逻辑拒绝，不如直接给取消
                if (translation?.isActive == true && actions.onCancelTranslationClick != null) {
                    IconButton(
                        onClick = actions.onCancelTranslationClick!!,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.translate_cancel),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else if (translation?.isActive != true &&
                    task.status == DownloadStatus.COMPLETED &&
                    actions.onTranslateClick != null
                ) {
                    IconButton(
                        onClick = actions.onTranslateClick!!,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = stringResource(R.string.download_translate),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // 重命名只对成品文件有意义：未完成的文件由下载流程按命名规则继续写入
                if (task.status == DownloadStatus.COMPLETED) {
                    IconButton(
                        onClick = actions.onRenameClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.download_rename),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = {
                        if (task.status == DownloadStatus.COMPLETED) {
                            actions.onDeleteClick()
                        } else {
                            actions.onCancelClick()
                        }
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * 从官网画质全称（如「全高清畫質 (1080p)」）提取分辨率短文案（如「1080p」）。
 *
 * 官网全称是繁体中文，直接占位会让非中文界面出现中文残留；分辨率数字本身是语言中立的。
 * 全称写回 [DownloadTask.quality] 参与文件名与去重，这里只做展示层提取，识别不出时回退原文。
 */
internal fun resolutionLabel(quality: String): String {
    QUALITY_RESOLUTION_REGEX.find(quality)?.groupValues?.get(1)?.let { return it }
    BARE_RESOLUTION_REGEX.find(quality)?.value?.let { return it }
    val bare = quality.lowercase()
    return when {
        "1080" in bare -> "1080p"
        "720" in bare -> "720p"
        "480" in bare -> "480p"
        else -> quality
    }
}

/** 翻译状态文案：阶段与百分比都由任务本身给出，界面不再猜测。 */
@Composable
private fun translationStatusText(job: VideoTranslationJob): String {
    val percent = (job.progress.coerceIn(0f, 1f) * 100).toInt()
    return when (job.status) {
        TranslationStatus.QUEUED -> stringResource(R.string.translate_state_queued)
        TranslationStatus.RUNNING -> when (job.stage) {
            TranslationStage.PREPARING,
            TranslationStage.RECOGNIZING -> stringResource(R.string.translate_state_recognizing, percent)

            TranslationStage.TRANSLATING -> stringResource(R.string.translate_state_translating, percent)
            TranslationStage.EXPORTING -> stringResource(R.string.translate_state_exporting, percent)
        }

        TranslationStatus.COMPLETED -> stringResource(R.string.translate_state_completed)
        TranslationStatus.FAILED -> when (job.error) {
            TranslationError.SOURCE_MISSING -> stringResource(R.string.translate_error_source_missing)
            TranslationError.NO_AUDIO -> stringResource(R.string.translate_error_no_audio)
            TranslationError.NO_SPEECH -> stringResource(R.string.translate_error_no_speech)
            TranslationError.FAILED, null -> stringResource(R.string.translate_error_failed)
        }

        TranslationStatus.CANCELLED -> stringResource(R.string.translate_state_cancelled)
    }
}

@Composable
private fun formatEtaText(remainingMs: Long): String {
    val minutes = remainingMs / 60_000L
    return if (minutes < 60L) {
        stringResource(R.string.download_eta_minutes, minutes.coerceAtLeast(1L))
    } else {
        stringResource(R.string.download_eta_hours, String.format(Locale.US, "%.1f", minutes / 60.0))
    }
}

@Composable
private fun downloadErrorText(raw: String): String {
    val code = DownloadErrorCode.entries.firstOrNull { it.name == raw } ?: return raw
    return stringResource(
        when (code) {
            DownloadErrorCode.STORAGE_FULL -> R.string.download_error_storage_full
            DownloadErrorCode.NETWORK_TIMEOUT -> R.string.download_error_network_timeout
            DownloadErrorCode.NETWORK_DNS -> R.string.download_error_network_dns
            DownloadErrorCode.NETWORK_TLS -> R.string.download_error_network_tls
            DownloadErrorCode.NETWORK_CONNECT -> R.string.download_error_network_connect
            DownloadErrorCode.NETWORK_IO -> R.string.download_error_network_io
            DownloadErrorCode.HTTP_REJECTED -> R.string.download_error_http_rejected
            DownloadErrorCode.HTTP_SERVER -> R.string.download_error_http_server
            DownloadErrorCode.NO_DATA -> R.string.download_error_no_data
            DownloadErrorCode.INCOMPLETE -> R.string.download_error_incomplete
            DownloadErrorCode.FILE_MISSING -> R.string.download_error_file_missing
            DownloadErrorCode.UNKNOWN -> R.string.download_error_unknown
        }
    )
}
