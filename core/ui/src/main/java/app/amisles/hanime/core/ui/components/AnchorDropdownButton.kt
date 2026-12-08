package app.amisles.hanime.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.amisles.hanime.core.ui.theme.LocalUiConfig

/**
 * 单选下拉：按钮与菜单拼成一个整体矩形，展开时按钮去下圆角、菜单去上圆角并紧贴按钮底边，
 * 视觉上像从按钮里拉出。
 *
 * 展开状态由调用方持有：滚动列表、切换页签时需要由外部统一收起。
 */
@Composable
fun <T> AnchorDropdownButton(
    selected: T?,
    selectedLabel: String,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 116.dp,
    contentDescription: String? = null
) {
    val radius = LocalUiConfig.current.cardCornerRadius
    val closedShape = RoundedCornerShape(radius)
    val buttonShape = if (expanded) {
        RoundedCornerShape(topStart = radius, topEnd = radius)
    } else {
        closedShape
    }
    val menuShape = RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "dropdownArrow"
    )
    val menuTransition = remember { MutableTransitionState(false) }
    menuTransition.targetState = expanded
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .width(width)
                .background(MaterialTheme.colorScheme.surface)
                .border(1.dp, MaterialTheme.colorScheme.outline, buttonShape)
                .clip(buttonShape)
                .clickable { onExpandedChange(!expanded) }
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selectedLabel,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = arrowRotation }
            )
        }
        DropdownPopup(
            transition = menuTransition,
            width = width,
            shape = menuShape,
            selected = selected,
            options = options,
            optionLabel = optionLabel,
            onSelect = onSelect,
            onDismiss = { onExpandedChange(false) }
        )
    }
}

/**
 * 锚定在按钮底边、自上而下垂直展开，收起时反向缩回。
 *
 * 用 [MutableTransitionState] 驱动动画：收起时要等动画结束再移除 Popup，否则菜单会瞬移消失。
 */
@Composable
private fun <T> DropdownPopup(
    transition: MutableTransitionState<Boolean>,
    width: Dp,
    shape: Shape,
    selected: T?,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    if (transition.isIdle && !transition.currentState) return

    Popup(
        popupPositionProvider = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset {
                    val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                    return IntOffset(
                        x = anchorBounds.left.coerceIn(0, maxX),
                        y = anchorBounds.bottom
                    )
                }
            }
        },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        AnimatedVisibility(
            visibleState = transition,
            enter = expandVertically(
                animationSpec = tween(180),
                expandFrom = Alignment.Top
            ) + fadeIn(animationSpec = tween(120)),
            exit = shrinkVertically(
                animationSpec = tween(140),
                shrinkTowards = Alignment.Top
            ) + fadeOut(animationSpec = tween(90))
        ) {
            Column(
                modifier = Modifier
                    .width(width)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                    .clip(shape)
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                options.forEach { option ->
                    val isSelected = option == selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = optionLabel(option),
                            fontSize = 13.sp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
