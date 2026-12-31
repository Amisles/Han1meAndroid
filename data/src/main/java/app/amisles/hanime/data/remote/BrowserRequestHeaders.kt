package app.amisles.hanime.data.remote

import app.amisles.hanime.core.common.util.BrowserUserAgent
import okhttp3.Request

object BrowserRequestHeaders {

    private const val ACCEPT_DOCUMENT =
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7"
    private const val ACCEPT_IMAGE = "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
    private const val ACCEPT_LANGUAGE = "zh-CN,zh;q=0.9,en;q=0.8"
    private const val CLIENT_HINT_BRAND =
        "\"Chromium\";v=\"125\", \"Google Chrome\";v=\"125\", \"Not.A/Brand\";v=\"24\""

    fun applyDocument(builder: Request.Builder, referer: String?): Request.Builder {
        builder
            .header("User-Agent", BrowserUserAgent.VALUE)
            .header("Accept", ACCEPT_DOCUMENT)
            .header("Accept-Language", ACCEPT_LANGUAGE)
            .header("Upgrade-Insecure-Requests", "1")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", "none")
            .header("Sec-Fetch-User", "?1")
            .header("sec-ch-ua", CLIENT_HINT_BRAND)
            .header("sec-ch-ua-mobile", "?1")
            .header("sec-ch-ua-platform", "\"Android\"")
        if (referer != null) builder.header("Referer", referer)
        return builder
    }

    fun applyImage(request: Request, referer: String): Request {
        val builder = request.newBuilder()
            .header("User-Agent", BrowserUserAgent.VALUE)
            .header("Accept-Language", ACCEPT_LANGUAGE)
            .header("Referer", referer)
            .header("Sec-Fetch-Dest", "image")
            .header("Sec-Fetch-Mode", "no-cors")
            .header("Sec-Fetch-Site", "cross-site")
            .header("sec-ch-ua", CLIENT_HINT_BRAND)
            .header("sec-ch-ua-mobile", "?1")
            .header("sec-ch-ua-platform", "\"Android\"")
        if (request.header("Accept") == null) builder.header("Accept", ACCEPT_IMAGE)
        return builder.build()
    }
}
