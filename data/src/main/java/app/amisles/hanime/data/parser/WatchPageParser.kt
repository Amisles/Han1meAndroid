package app.amisles.hanime.data.parser

import app.amisles.hanime.domain.model.HanimeVideo
import app.amisles.hanime.domain.model.PlaylistInfo
import app.amisles.hanime.domain.model.SubtitleLang
import app.amisles.hanime.domain.model.VideoDetail
import app.amisles.hanime.domain.model.VideoDetailEvent
import app.amisles.hanime.domain.model.VideoSource
import app.amisles.hanime.core.common.util.AppLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WatchPageParser @Inject constructor(
    private val videoListParser: VideoListParser,
    private val playlistParser: PlaylistParser,
    private val saveOptionsParser: SaveOptionsParser = SaveOptionsParser()
) {

    private companion object {
        private val RELEASE_DATE_REGEX = Regex("(20\\d{2}/\\d{2}/\\d{2})")
        private val FILE_SIZE_REGEX = Regex("([\\d.]+\\s*(?:GB|MB|KB))", RegexOption.IGNORE_CASE)
        private val COMMENT_COUNT_REGEX = Regex("comment-count\"\\s+value=\"(\\d+)\"")
        private val USER_ID_REGEX = Regex("/user/(\\d+)")
    }

    /**
     * 同步解析：一次性产出完整 [VideoDetail]，供测试与同步兜底使用。
     * 内部复用 [parseMain] / [parsePlaylist] / [parseRelatedVideos]，与流式解析共享同一套抽取逻辑。
     */
    fun parse(html: String, baseUrl: String): VideoDetail? {
        return try {
            val doc: Document = Jsoup.parse(html, baseUrl)
            val main = parseMain(doc, html, baseUrl)
            val playlist = parsePlaylist(doc, baseUrl)
            val related = parseRelatedVideos(doc, baseUrl, playlist)
            main.copy(relatedVideos = related, playlist = playlist)
        } catch (e: IndexOutOfBoundsException) {
            AppLogger.logError("WatchPageParser", "Error parsing watch page: ${e.message}", e)
            null
        } catch (e: NullPointerException) {
            AppLogger.logError("WatchPageParser", "Error parsing watch page: ${e.message}", e)
            null
        } catch (e: IllegalArgumentException) {
            AppLogger.logError("WatchPageParser", "Error parsing watch page: ${e.message}", e)
            null
        }
    }

    /** 流式解析 */
    fun parseStreaming(html: String, baseUrl: String): Flow<VideoDetailEvent> = flow {
        try {
            val doc: Document = Jsoup.parse(html, baseUrl)
            emit(VideoDetailEvent.MainInfo(parseMain(doc, html, baseUrl)))
            val playlist = parsePlaylist(doc, baseUrl)
            emit(VideoDetailEvent.Playlist(playlist))
            val related = parseRelatedVideos(doc, baseUrl, playlist)
            emit(VideoDetailEvent.RelatedVideos(related))
        } catch (e: IndexOutOfBoundsException) {
            emit(VideoDetailEvent.Error(e.message.orEmpty(), e))
        } catch (e: NullPointerException) {
            emit(VideoDetailEvent.Error(e.message.orEmpty(), e))
        } catch (e: IllegalArgumentException) {
            emit(VideoDetailEvent.Error(e.message.orEmpty(), e))
        }
    }

    /**
     * 抽取主信息（标题/播放器/封面/标签/作者/订阅态/CSRF 等），相关视频与播放列表置空。
     */
    private fun parseMain(doc: Document, html: String, baseUrl: String): VideoDetail {
        val videoTag: Element? = doc.selectFirst("video#player")
        val defaultSourceUrl = videoTag?.let { sourceUrl(it) } ?: ""
        val posterUrl = videoTag?.let { it.attr("abs:poster").ifEmpty { it.attr("poster") } } ?: ""

        val sources = mutableListOf<VideoSource>()
        val sourceTags = doc.select("video#player source")
        for (source in sourceTags) {
            val src = sourceUrl(source)
            val size = source.attr("size").toIntOrNull() ?: 0
            val type = source.attr("type").trim()
            if (src.isNotEmpty()) {
                sources.add(VideoSource(url = src, resolution = "${size}p", size = size, mimeType = type))
            }
        }
        sources.sortByDescending { it.size }

        // 站点只给简繁双字幕的视频渲染这个入口：它存在才谈得上切换，data-lang 即当前页面的语种
        val subtitleLang = doc.selectFirst("#player-lang-wrapper")
            ?.let { doc.selectFirst("#player-switch-lang")?.attr("data-lang")?.trim() }
            ?.takeIf { it in SubtitleLang.SUPPORTED }
            .orEmpty()

        val titleElement = doc.selectFirst("h3#shareBtn-title")
            ?: doc.selectFirst("h3.single-video-title")
            ?: doc.selectFirst("h3")
        val rawTitle = titleElement?.text()?.trim() ?: ""
        val title = if (rawTitle.startsWith("[")) {
            val closingBracket = rawTitle.indexOf(']')
            if (closingBracket > 0 && closingBracket < rawTitle.length - 1) {
                rawTitle.substring(closingBracket + 1).trim()
            } else rawTitle
        } else rawTitle

        val tags = mutableListOf<String>()
        val tagElements = doc.select(".video-tags-wrapper .single-video-tag")
        val seenTags = mutableSetOf<String>()
        for (tagDiv in tagElements) {
            // 剔除官网「添加 / 移除标签」功能按钮：其 div 带 data-toggle / data-target="#signUpModal"，
            // 且内含 material-icons 图标，<a> 没有有效的搜索链接
            val isActionButton = tagDiv.hasAttr("data-toggle") ||
                tagDiv.attr("data-target").contains("signUpModal", ignoreCase = true)
            if (isActionButton) continue
            if (tagDiv.selectFirst("span.material-icons, span.material-icons-sharp, span.material-icons-outlined") != null) continue

            val link = tagDiv.selectFirst("a") ?: continue
            // 兜底：<a> 带链接但不指向 /search 则不是标签；功能按钮的 <a> 无 href（已被上方过滤）
            val href = link.attr("abs:href").ifEmpty { link.attr("href") }
            if (href.isNotEmpty() && !href.contains("/search", ignoreCase = true)) continue

            val tagText = link.text().trim()
                .replace('\u00A0', ' ')
                .replace('\u2007', ' ')
                .replace('\u202F', ' ')
                .trim()
            if (tagText.isNotEmpty() && tagText.length < 30 && !seenTags.contains(tagText)) {
                tags.add(tagText)
                seenTags.add(tagText)
            }
        }

        val releaseDate = RELEASE_DATE_REGEX.find(html)?.value ?: ""

        val fileSizeMatch = FILE_SIZE_REGEX.find(html)
        val fileSize = fileSizeMatch?.value ?: ""

        val author = doc.selectFirst("a#video-artist-name")?.text()?.trim() ?: ""

        val avatarContainer = doc.selectFirst("div[style*=\"position: relative; display: inline-block;\"]")
        val authorAvatarUrl = avatarContainer?.selectFirst("img[style*=\"position: absolute\"]")?.attr("abs:src")
            ?: avatarContainer?.selectFirst("img#video-user-avatar")?.attr("abs:src")
            ?: ""

        val description = doc.selectFirst(".video-caption-text")?.wholeText()?.trim() ?: ""

        val csrfToken = doc.selectFirst("meta[name=\"csrf-token\"]")?.attr("content")?.trim() ?: ""

        // 当前登录用户数字 ID（点赞/评论接口需要）
        val currentUserId = parseCurrentUserId(doc, html)

        val authorPageUrl = parseAuthorPageUrl(doc, currentUserId)

        val (subscribeArtistId, subscribeUserId, subscribeStatus) =
            parseSubscribeForm(doc, authorPageUrl, currentUserId)

        // 解析当前评论数：优先从 createComment 表单的 comment-count 隐藏 input 获取
        val commentCount = doc.selectFirst("input[name=\"comment-count\"]")
            ?.attr("value")?.trim()?.toIntOrNull()
            ?: COMMENT_COUNT_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: doc.selectFirst("#tab-comments-count")?.text()?.trim()?.toIntOrNull()
            ?: 0

        val resolvedDefaultSourceUrl = if (defaultSourceUrl.isEmpty() && sources.isNotEmpty()) {
            (sources.find { it.size == 720 } ?: sources.first()).url
        } else {
            defaultSourceUrl
        }

        return VideoDetail(
            title = title,
            posterUrl = posterUrl,
            videoSources = sources,
            defaultSourceUrl = resolvedDefaultSourceUrl,
            tags = tags,
            releaseDate = releaseDate,
            fileSize = fileSize,
            author = author,
            authorAvatarUrl = authorAvatarUrl,
            authorPageUrl = authorPageUrl,
            description = description,
            relatedVideos = emptyList(),
            playlist = null,
            csrfToken = csrfToken,
            commentCount = commentCount,
            currentUserId = currentUserId,
            subscribeArtistId = subscribeArtistId,
            subscribeUserId = subscribeUserId,
            subscribeStatus = subscribeStatus,
            saveOptions = saveOptionsParser.parse(doc, csrfToken),
            subtitleLang = subtitleLang
        )
    }

    private fun parseAuthorPageUrl(doc: Document, currentUserId: String): String {
        doc.selectFirst("a:has(img#video-user-avatar)")?.let { link ->
            linkHref(link).takeIf { it.isNotEmpty() && isAuthorPageLink(it) }?.let { return it }
        }

        doc.selectFirst(".video-details-wrapper")?.let { scope ->
            scope.select("a[href*=\"/user/\"]").firstNotNullOfOrNull { link ->
                linkHref(link).takeIf { it.isNotEmpty() && isAuthorPageLink(it) }
            }?.let { return it }
        }

        return doc.select("a[href*=\"/user/\"]").firstNotNullOfOrNull { link ->
            linkHref(link).takeIf {
                it.isNotEmpty() &&
                    isAuthorPageLink(it) &&
                    !isHeaderAccountLink(link) &&
                    !isOwnProfileLink(it, currentUserId)
            }
        }.orEmpty()
    }

    private fun linkHref(link: Element): String =
        link.attr("abs:href").ifEmpty { link.attr("href") }.trim()

    private fun sourceUrl(element: Element): String {
        for (key in listOf("abs:src", "src", "abs:data-src", "data-src")) {
            val value = element.attr(key)
            if (value.isNotEmpty()) return value
        }
        return ""
    }

    private fun isAuthorPageLink(href: String): Boolean {
        val idMatch = USER_ID_REGEX.find(href) ?: return false
        val tail = href.substring(idMatch.range.last + 1)
            .substringBefore('?')
            .substringBefore('#')
            .trimEnd('/')
        return tail != "/edit" && tail != "/saves" && tail != "/report"
    }

    private fun isHeaderAccountLink(link: Element): Boolean =
        link.hasClass("user-modal-link") ||
            link.id() == "user-modal-trigger" ||
            link.parents().any { it.id() == "user-modal" }

    private fun isOwnProfileLink(href: String, currentUserId: String): Boolean {
        if (currentUserId.isEmpty()) return false
        val id = USER_ID_REGEX.find(href)?.groupValues?.getOrNull(1) ?: return false
        return id == currentUserId
    }

    private fun parsePlaylist(doc: Document, baseUrl: String): PlaylistInfo? {
        return playlistParser.parse(doc, baseUrl)
    }

    private fun parseRelatedVideos(doc: Document, baseUrl: String, playlist: PlaylistInfo?): List<HanimeVideo> {
        val relatedVideos = videoListParser.parseVideoList(doc, baseUrl)
        return if (playlist != null) {
            val playlistUrls = playlist.videos.map { it.videoUrl }.toSet()
            relatedVideos.filter { it.videoUrl !in playlistUrls }
        } else {
            relatedVideos
        }
    }

    /**
     * 从详情页 HTML 中解析当前登录用户的数字 ID。
     *
     * 评论/点赞接口需携带当前用户 ID（comment-user-id / comment-like-user-id），该值不在登录
     * Cookie 中，而是随已登录会话在页面内渲染。按优先级尝试 meta、隐藏 input、data-user-id、
     * JS 全局变量等位置，命中即返回其数字值；均未命中返回空字符串。
     */
    private fun parseCurrentUserId(doc: Document, html: String): String {
        // 1) meta 标签
        for (name in listOf("user-id", "user_id", "userId", "auth-user-id", "current-user-id")) {
            doc.selectFirst("meta[name=\"$name\"]")?.attr("content")?.toNumericId()
                ?.let { return it }
        }

        // 2) 隐藏输入框（评论/点赞表单常用字段名）
        for (name in listOf(
            "comment-user-id", "comment-like-user-id", "comment_user_id",
            "user-id", "user_id", "userId"
        )) {
            doc.selectFirst("input[name=\"$name\"]")?.attr("value")?.toNumericId()
                ?.let { return it }
        }

        // 3) data-user-id 属性
        doc.selectFirst("[data-user-id]")?.attr("data-user-id")?.toNumericId()?.let { return it }

        // 4) JS 全局变量 / 对象字段（兜底，覆盖 window.userId=123、{userId:123} 等）
        val jsPatterns = listOf(
            "(?:window\\.)?(?:userId|user_id|currentUserId|authUserId|loggedInUserId|auth_user_id|current_user_id)\\s*[:=]\\s*\"?(\\d+)\"?",
            "comment-like-user-id\"?\\s*[:=]\\s*\"?(\\d+)\"?",
            "\"user_id\"\\s*:\\s*\"?(\\d+)\"?",
            "\"userId\"\\s*:\\s*(\\d+)"
        )
        for (pattern in jsPatterns) {
            val m = runCatching { Regex(pattern).find(html) }.getOrNull() ?: continue
            // 与前面几条来源走同一套校验：JS 里的 userId 可能是无关数字（例如未登录时的占位 0）
            m.groupValues.getOrNull(1)?.toNumericId()?.let { return it }
        }

        return ""
    }

    /**
     * 把「看起来像用户 ID」的文本规整成纯数字串。
     *
     * 只接受十进制正整数：0 不是有效用户 ID（页面上的 userId = 0 通常是未登录占位或无关脚本），
     * 负数、溢出、夹杂其它字符一律视为无效。否则会把无关数字当成真实 ID 发请求，换来服务器错误。
     */
    private fun String?.toNumericId(): String? {
        if (this.isNullOrBlank()) return null
        val v = this.trim()
        if (v.isEmpty() || !v.all { it.isDigit() }) return null
        return v.toLongOrNull()?.takeIf { it > 0 }?.toString()
    }

    /**
     * 从详情页解析订阅作者表单字段（#video-subscribe-form 内的隐藏 input：
     * subscribe-artist-id、subscribe-user-id、subscribe-status）。
     *
     * 兜底：表单缺失时 artistId 从 authorPageUrl 的 /user/{id} 提取、userId 回退 currentUserId；
     * subscribe-status 缺失时记为 ""（未订阅）。
     *
     * @return Triple(artistId, userId, status)
     */
    private fun parseSubscribeForm(doc: Document, authorPageUrl: String, currentUserId: String): Triple<String, String, String> {
        val scope = doc.selectFirst("#video-subscribe-form")
            ?: doc.selectFirst("#video-subscribe-form-wrapper")

        val artistId = scope?.selectFirst("input[name=\"subscribe-artist-id\"]")?.attr("value")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: USER_ID_REGEX.find(authorPageUrl)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }
            ?: ""

        // 表单里的值同样要过一遍校验：某些页面会渲染 subscribe-user-id=0（未登录占位）
        val userId = scope?.selectFirst("input[name=\"subscribe-user-id\"]")?.attr("value")?.toNumericId()
            ?: currentUserId

        val status = scope?.selectFirst("input[name=\"subscribe-status\"]")?.attr("value")?.trim() ?: ""

        return Triple(artistId, userId, status)
    }
}
