package app.amisles.hanime.core.ui.util

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** 通道上的两类指令：开一个可撤回的屏蔽窗口，或取消尚未落库的那一次。 */
sealed interface AuthorBlockCommand {
    data class Block(val author: String) : AuthorBlockCommand
    data object CancelPending : AuthorBlockCommand
}

/**
 * 屏蔽作者的请求通道。
 *
 * 只在发起方与宿主之间传指令：屏蔽要等撤销窗口结束才落库，落库与倒计时都由应用级宿主
 * 统一处理，发起方（长按菜单、详情页）不必各自持有计时状态。
 *
 * [pendingAuthor] 是宿主倒计时的只读镜像：按钮据此显示「待生效」，再点一次即可撤回。
 */
object AuthorBlockRequests {
    private val _commands = Channel<AuthorBlockCommand>(Channel.BUFFERED)
    val commands: Flow<AuthorBlockCommand> = _commands.receiveAsFlow()

    private val _pendingAuthor = MutableStateFlow<String?>(null)
    val pendingAuthor: StateFlow<String?> = _pendingAuthor.asStateFlow()

    fun request(author: String) {
        val name = author.trim()
        if (name.isNotEmpty()) _commands.trySend(AuthorBlockCommand.Block(name))
    }

    fun cancelPending() {
        _commands.trySend(AuthorBlockCommand.CancelPending)
    }

    /** 仅供宿主在倒计时状态变化时写入；其它地方只读 [pendingAuthor]。 */
    fun publishPending(author: String?) {
        _pendingAuthor.value = author
    }
}
