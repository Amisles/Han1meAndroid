package app.amisles.hanime.data.remote

import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.Base64

class DohDnsTest {

    private fun startServer(handler: (ByteArray) -> ByteArray): Pair<HttpServer, String> {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dns-query") { exchange ->
            val dns = exchange.requestURI.query.substringAfter("dns=").substringBefore("&")
            val query = Base64.getUrlDecoder().decode(dns)
            val response = handler(query)
            exchange.responseHeaders.add("Content-Type", "application/dns-message")
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        return server to "http://127.0.0.1:${server.address.port}/dns-query"
    }

    private fun answerFor(query: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(query[0].toInt())
        out.write(query[1].toInt())
        out.write(0x81)
        out.write(0x80)
        out.write(0x00)
        out.write(0x01)
        out.write(0x00)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        var pos = 12
        while (query[pos].toInt() != 0) pos += 1 + query[pos].toInt()
        pos += 1
        val questionEnd = pos + 4
        out.write(query, 12, questionEnd - 12)
        val type = ((query[pos].toInt() and 0xFF) shl 8) or (query[pos + 1].toInt() and 0xFF)
        out.write(0xC0)
        out.write(0x0C)
        out.write((type shr 8) and 0xFF)
        out.write(type and 0xFF)
        out.write(0x00)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x00)
        out.write(0x3C)
        if (type == 1) {
            out.write(0x00)
            out.write(0x04)
            out.write(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        } else {
            out.write(0x00)
            out.write(0x10)
            out.write(
                byteArrayOf(
                    0x20, 0x01, 0x0D, 0xB8.toByte(), 0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 0, 1
                )
            )
        }
        return out.toByteArray()
    }

    @Test
    fun `lookup resolves A and AAAA records over DoH`() {
        val (server, url) = startServer(::answerFor)
        try {
            val addresses = DohDns(OkHttpClient(), url).lookup("example.com")
            assertEquals(2, addresses.size)
            assertEquals("93.184.216.34", addresses[0].hostAddress)
            assertEquals("2001:db8:0:0:0:0:0:1", addresses[1].hostAddress)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `lookup fails when DoH server errors`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dns-query") { exchange ->
            exchange.sendResponseHeaders(500, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/dns-query"
            var failed = false
            try {
                DohDns(OkHttpClient(), url).lookup("example.com")
            } catch (e: IOException) {
                failed = true
            }
            assertTrue(failed)
        } finally {
            server.stop(0)
        }
    }
}
