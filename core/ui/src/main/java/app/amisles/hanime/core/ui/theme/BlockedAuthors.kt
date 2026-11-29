package app.amisles.hanime.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** 当前生效的屏蔽作者集合；随设置变化重组，未在组合层注入偏好时同 [LocalAppPreferences] 抛错。 */
@Composable
fun rememberBlockedAuthors(): Set<String> {
    val blocked by LocalAppPreferences.current.blockedAuthorsFlow.collectAsStateWithLifecycle()
    return blocked
}
