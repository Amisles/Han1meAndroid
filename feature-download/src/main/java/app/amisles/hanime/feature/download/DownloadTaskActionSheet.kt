package app.amisles.hanime.feature.download

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.core.ui.components.ActionBottomSheet
import app.amisles.hanime.core.ui.components.ActionSheetItem
import app.amisles.hanime.domain.model.DownloadStatus
import app.amisles.hanime.domain.model.DownloadTask

@Composable
internal fun DownloadTaskActionSheet(
    task: DownloadTask,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val items = buildList {
        if (task.status == DownloadStatus.COMPLETED) {
            add(
                ActionSheetItem(
                    icon = Icons.Filled.Edit,
                    label = stringResource(R.string.download_rename),
                    onClick = onRename
                )
            )
        }
        add(
            ActionSheetItem(
                icon = Icons.Filled.Delete,
                label = stringResource(R.string.common_delete),
                onClick = onDelete
            )
        )
    }
    ActionBottomSheet(title = task.title, items = items, onDismiss = onDismiss)
}
