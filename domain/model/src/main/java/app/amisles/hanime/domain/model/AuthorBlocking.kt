package app.amisles.hanime.domain.model

private val WHITESPACE_RUN = Regex("[\\s\\u3000]+")

/**
 * 作者名归一化。
 *
 * 卡片上的作者名取自 HTML 文本，制表与全角空格、首尾空白都可能与设置里保存的那一份不同；
 * 不做归一化就会出现「规则明明在，卡片却照旧显示」的假故障。大小写也一并折叠。
 */
fun normalizeAuthorName(author: String): String =
    author.trim().replace(WHITESPACE_RUN, " ").lowercase()

fun isAuthorBlocked(author: String, blockedAuthors: Set<String>): Boolean {
    if (author.isBlank() || blockedAuthors.isEmpty()) return false
    val key = normalizeAuthorName(author)
    return blockedAuthors.any { normalizeAuthorName(it) == key }
}

fun List<HanimeVideo>.withoutBlockedAuthors(blockedAuthors: Set<String>): List<HanimeVideo> {
    if (blockedAuthors.isEmpty() || isEmpty()) return this
    val keys = blockedAuthors.mapTo(HashSet(blockedAuthors.size)) { normalizeAuthorName(it) }
    return filterNot { normalizeAuthorName(it.author) in keys }
}
