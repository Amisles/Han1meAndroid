package app.amisles.hanime.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.model.SubtitleModelState
import app.amisles.hanime.domain.model.TranslationModelState

/** 弹窗唯一的主按钮；具体是下载、取消还是删除，由调用方按状态决定。 */
internal class ModelDialogAction(
    val label: String,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit
)

@Composable
internal fun ModelDownloadDialog(
    title: String,
    description: String,
    statusText: String,
    progress: Float?,
    action: ModelDialogAction?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = title, color = MaterialTheme.colorScheme.onBackground)
        },
        text = {
            Column {
                Text(
                    text = description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
                Text(
                    text = statusText,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            if (action != null) {
                TextButton(onClick = action.onClick) {
                    Text(
                        text = action.label,
                        color = if (action.isDestructive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.common_close),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
internal fun translationModelStatusText(
    state: TranslationModelState,
    isPublished: Boolean
): String = when (state) {
    is TranslationModelState.Downloading -> downloadingText(state.progress, state.totalBytes)
    is TranslationModelState.Ready -> stringResource(R.string.translation_model_ready)
    TranslationModelState.Failed -> stringResource(R.string.translation_model_failed)
    TranslationModelState.NotDownloaded -> if (isPublished) {
        stringResource(R.string.translation_model_not_downloaded)
    } else {
        stringResource(R.string.translation_model_unpublished)
    }
}

@Composable
internal fun subtitleModelStatusText(state: SubtitleModelState): String = when (state) {
    is SubtitleModelState.Downloading -> downloadingText(state.progress, state.totalBytes)
    SubtitleModelState.Ready -> stringResource(R.string.translation_model_ready)
    SubtitleModelState.Failed -> stringResource(R.string.translation_model_failed)
    SubtitleModelState.NotDownloaded -> stringResource(R.string.translation_model_not_downloaded)
}

@Composable
private fun downloadingText(progress: Float, totalBytes: Long): String = if (totalBytes > 0L) {
    stringResource(R.string.translation_model_downloading_percent, (progress * 100).toInt())
} else {
    stringResource(R.string.translation_model_downloading)
}

@Composable
internal fun TranslationModelDialog(
    state: TranslationModelState,
    isPublished: Boolean,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    ModelDownloadDialog(
        title = stringResource(R.string.settings_translation_model),
        description = stringResource(R.string.translation_model_desc),
        statusText = translationModelStatusText(state, isPublished),
        progress = (state as? TranslationModelState.Downloading)
            ?.takeIf { it.totalBytes > 0L }
            ?.progress,
        action = when (state) {
            is TranslationModelState.Downloading -> ModelDialogAction(
                label = stringResource(R.string.translation_model_cancel_download),
                onClick = onCancelDownload
            )

            is TranslationModelState.Ready -> ModelDialogAction(
                label = stringResource(R.string.common_delete),
                isDestructive = true,
                onClick = onDelete
            )

            TranslationModelState.Failed, TranslationModelState.NotDownloaded -> if (isPublished) {
                ModelDialogAction(
                    label = stringResource(R.string.translation_model_download),
                    onClick = onDownload
                )
            } else {
                null
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
internal fun SubtitleModelDialog(
    state: SubtitleModelState,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    ModelDownloadDialog(
        title = stringResource(R.string.settings_subtitle_model),
        description = stringResource(R.string.subtitle_model_desc),
        statusText = subtitleModelStatusText(state),
        progress = (state as? SubtitleModelState.Downloading)
            ?.takeIf { it.totalBytes > 0L }
            ?.progress,
        action = when (state) {
            is SubtitleModelState.Downloading -> ModelDialogAction(
                label = stringResource(R.string.translation_model_cancel_download),
                onClick = onCancelDownload
            )

            SubtitleModelState.Ready -> ModelDialogAction(
                label = stringResource(R.string.common_delete),
                isDestructive = true,
                onClick = onDelete
            )

            SubtitleModelState.Failed, SubtitleModelState.NotDownloaded -> ModelDialogAction(
                label = stringResource(R.string.translation_model_download),
                onClick = onDownload
            )
        },
        onDismiss = onDismiss
    )
}
