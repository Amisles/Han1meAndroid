package app.amisles.hanime.data.remote

import app.amisles.hanime.core.common.util.BrowserUserAgent
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRequestHeadersTest {

    @Test
    fun `document request carries browser navigation headers`() {
        val request = BrowserRequestHeaders.applyDocument(
            Request.Builder().url("https://hanime2.one/"),
            referer = "https://hanime2.one/"
        ).get().build()

        assertEquals(BrowserUserAgent.VALUE, request.header("User-Agent"))
        assertEquals("https://hanime2.one/", request.header("Referer"))
        assertEquals("document", request.header("Sec-Fetch-Dest"))
        assertEquals("navigate", request.header("Sec-Fetch-Mode"))
        assertEquals("none", request.header("Sec-Fetch-Site"))
        assertEquals("?1", request.header("Sec-Fetch-User"))
        assertEquals("1", request.header("Upgrade-Insecure-Requests"))
        assertTrue(request.header("Accept")!!.contains("text/html"))
        assertTrue(request.header("sec-ch-ua")!!.contains("Google Chrome"))
        assertNull("手动设置 Accept-Encoding 会关闭 OkHttp 透明解压", request.header("Accept-Encoding"))
    }

    @Test
    fun `image request keeps caller accept header and adds fetch metadata`() {
        val original = Request.Builder()
            .url("https://simg.example.cc/image/thumbnail/1.jpg")
            .header("Accept", "image/*")
            .build()
        val patched = BrowserRequestHeaders.applyImage(original, "https://hanime2.one/")

        assertEquals("image/*", patched.header("Accept"))
        assertEquals("https://hanime2.one/", patched.header("Referer"))
        assertEquals("image", patched.header("Sec-Fetch-Dest"))
        assertEquals("no-cors", patched.header("Sec-Fetch-Mode"))
    }
}
