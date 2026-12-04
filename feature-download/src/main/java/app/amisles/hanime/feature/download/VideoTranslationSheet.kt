package app.amisles.hanime.feature.download

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.amisles.hanime.core.common.util.formatBytes
import app.amisles.hanime.core.ui.R
import app.amisles.hanime.domain.model.LocalModelStatus
import app.amisles.hanime.domain.model.ModelInstallState
import app.amisles.hanime.domain.model.ModelKind

/**
 * 翻译前的模型选择：只列出已装好的模型。
 *
 * 没装够两个模型时入口本身不出现（见卡片上的按钮），所以这里不会再引导去设置页，
 * 只保留一句空态兜底，避免模型刚被删除时弹窗变成白板。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoTranslationSheet(
    models: List<LocalModelStatus>,
    onConfirm: (asrModelId: String, translationModelId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val installed = remember(models) {
        models.filter { it.state is ModelInstallState.Installed }
    }
    val asrModels = remember(installed) { installed.filter { it.model.kind == ModelKind.ASR } }
    val translationModels = remember(installed) { installed.filter { it.model.kind == ModelKind.TRANSLATION } }
    var asrId by remember(asrModels) { mutableStateOf(asrModels.firstOrNull()?.model?.id.orEmpty()) }
    var translationId by remember(translationModels) {
        mutableStateOf(translationModels.firstOrNull()?.model?.id.orEmpty())
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.translate_sheet_title),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (asrModels.isEmpty() || translationModels.isEmpty()) {
                Text(
                    text = stringResource(R.string.translate_sheet_empty),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            SectionLabel(stringResource(R.string.translate_sheet_asr))
            asrModels.forEach { status ->
                ModelOption(
                    status = status,
                    selected = status.model.id == asrId,
                    onSelect = { asrId = status.model.id }
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            SectionLabel(stringResource(R.string.translate_sheet_mt))
            translationModels.forEach { status ->
                ModelOption(
                    status = status,
                    selected = status.model.id == translationId,
                    onSelect = { translationId = status.model.id }
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = { onConfirm(asrId, translationId) },
                enabled = asrId.isNotEmpty() && translationId.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.translate_sheet_confirm))
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 2.dp)
    )
}

@Composable
private fun ModelOption(
    status: LocalModelStatus,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = status.model.displayName,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.model_size, formatBytes(status.model.sizeBytes)),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
