package app.amisles.hanime.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.common.util.formatBytes
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.model.LocalModelStatus
import app.amisles.hanime.domain.model.ModelInstallState
import app.amisles.hanime.domain.model.ModelKind

/** 设置页里模型行的副标题：类别 · 体积 · 状态。 */
@Composable
internal fun modelSubtitle(status: LocalModelStatus): String {
    val kind = stringResource(
        if (status.model.kind == ModelKind.ASR) R.string.settings_asr_model else R.string.settings_mt_model
    )
    val size = stringResource(R.string.model_size, formatBytes(status.model.sizeBytes))
    return kind + " · " + size + " · " + modelStateText(status.state)
}

@Composable
private fun modelStateText(state: ModelInstallState): String = when (state) {
    ModelInstallState.NotInstalled -> stringResource(R.string.model_status_not_installed)
    is ModelInstallState.Downloading -> stringResource(
        R.string.model_status_downloading,
        (state.progress * 100).toInt()
    )

    ModelInstallState.Installed -> stringResource(R.string.model_status_installed)
    ModelInstallState.Failed -> stringResource(R.string.model_status_failed)
}

/**
 * 单个模型的下载 / 取消 / 删除。
 *
 * 只处理一个模型：目录里模型数量会变，弹出的窗永远只对应被点中的那一个。
 */
@Composable
internal fun ModelDownloadDialog(
    status: LocalModelStatus,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val state = status.state
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(status.model.displayName) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.model_dialog_hint),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = modelSubtitle(status),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state is ModelInstallState.Downloading && state.totalBytes > 0L) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
            }
        },
        confirmButton = {
            when (state) {
                is ModelInstallState.Downloading -> TextButton(onClick = onCancelDownload) {
                    Text(stringResource(R.string.model_action_cancel))
                }

                ModelInstallState.Installed -> TextButton(onClick = onDelete) {
                    Text(
                        text = stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }

                ModelInstallState.Failed, ModelInstallState.NotInstalled -> TextButton(onClick = onDownload) {
                    Text(stringResource(R.string.model_action_download))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        }
    )
}
