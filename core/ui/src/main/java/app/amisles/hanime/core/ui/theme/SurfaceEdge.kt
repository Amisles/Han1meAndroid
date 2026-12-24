package app.amisles.hanime.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape

/** 统一取消容器描边：调用方保留此修饰符作为边缘样式的单一入口。 */
@Composable
fun Modifier.surfaceEdge(shape: Shape): Modifier = this
