package app.amisles.hanime.core.ui.util

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * 屏蔽作者的请求通道。
 *
 * 只在请求方与被请求方之间传一个作者名：屏蔽要等撤销窗口结束才落库，落库与倒计时都由
 * 应用级宿主统一处理，发起方（长按菜单、详情页）不必各自持有计时状态。
 */
object AuthorBlockRequests {
    private val _events = Channel<String>(Channel.BUFFERED)
    val events: Flow<String> = _events.receiveAsFlow()

    fun request(author: String) {
        val name = author.trim()
        if (name.isNotEmpty()) _events.trySend(name)
    }
}
