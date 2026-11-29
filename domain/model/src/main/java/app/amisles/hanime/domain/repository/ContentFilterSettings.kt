package app.amisles.hanime.domain.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * 内容过滤设置：目前只有按作者屏蔽。
 *
 * 规则存作者名而不是站点作者 ID：除详情页外，各处卡片只暴露作者名，按 ID 存会让首页与搜索的
 * 规则整片失效；代价是同名作者会一起被屏蔽。
 */
interface ContentFilterSettings {
    val blockedAuthorsFlow: StateFlow<Set<String>>

    fun blockAuthor(author: String)

    fun unblockAuthor(author: String)

    fun setBlockedAuthors(authors: Set<String>)
}
