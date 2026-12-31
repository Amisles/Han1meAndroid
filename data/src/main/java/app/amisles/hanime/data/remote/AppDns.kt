package app.amisles.hanime.data.remote

import app.amisles.hanime.domain.repository.SiteSettings
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

@Singleton
class AppDns @Inject constructor(
    private val site: SiteSettings
) : Dns {

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .dns(Dns.SYSTEM)
        .build()

    private var cachedUrl = ""
    private var delegate: Dns = Dns.SYSTEM

    override fun lookup(hostname: String): List<InetAddress> {
        val url = site.dohUrl
        synchronized(this) {
            if (url != cachedUrl) {
                cachedUrl = url
                delegate = if (url.isEmpty()) Dns.SYSTEM else DohDns(dohClient, url)
            }
            return delegate.lookup(hostname)
        }
    }
}

private const val TYPE_A = 1
private const val TYPE_AAAA = 28

internal class DohDns(
    private val client: OkHttpClient,
    private val endpoint: String
) : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = mutableListOf<InetAddress>()
        var failure: IOException? = null
        for (type in intArrayOf(TYPE_A, TYPE_AAAA)) {
            try {
                addresses += query(hostname, type)
            } catch (e: IOException) {
                if (failure == null) failure = e
            }
        }
        if (addresses.isEmpty()) throw failure ?: UnknownHostException(hostname)
        return addresses
    }

    private fun query(hostname: String, type: Int): List<InetAddress> {
        val id = Random.nextInt(0, 0x10000)
        val wire = buildQuery(id, hostname, type)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(wire)
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("dns", encoded)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-message")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("DoH HTTP ${response.code}")
            return parseResponse(response.body.bytes(), id)
        }
    }

    private fun buildQuery(id: Int, hostname: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write((id shr 8) and 0xFF)
        out.write(id and 0xFF)
        out.write(0x01)
        out.write(0x00)
        out.write(0x00)
        out.write(0x01)
        repeat(6) { out.write(0) }
        for (label in hostname.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write((type shr 8) and 0xFF)
        out.write(type and 0xFF)
        out.write(0x00)
        out.write(0x01)
        return out.toByteArray()
    }

    private fun parseResponse(data: ByteArray, expectedId: Int): List<InetAddress> {
        if (data.size < 12) throw IOException("DoH response too short")
        val id = readU16(data, 0)
        if (id != expectedId) throw IOException("DoH response id mismatch")
        val rcode = readU16(data, 2) and 0x0F
        if (rcode != 0) throw UnknownHostException("DoH rcode=$rcode")
        val qdCount = readU16(data, 4)
        val anCount = readU16(data, 6)
        var pos = 12
        repeat(qdCount) {
            pos = skipName(data, pos)
            pos += 4
        }
        val result = mutableListOf<InetAddress>()
        repeat(anCount) {
            pos = skipName(data, pos)
            if (pos + 10 > data.size) throw IOException("DoH answer truncated")
            val type = readU16(data, pos)
            val rdLength = readU16(data, pos + 8)
            val rdataStart = pos + 10
            if (rdataStart + rdLength > data.size) throw IOException("DoH rdata truncated")
            if ((type == TYPE_A && rdLength == 4) || (type == TYPE_AAAA && rdLength == 16)) {
                result += InetAddress.getByAddress(data.copyOfRange(rdataStart, rdataStart + rdLength))
            }
            pos = rdataStart + rdLength
        }
        return result
    }

    private fun skipName(data: ByteArray, start: Int): Int {
        var pos = start
        while (pos < data.size) {
            val len = data[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if (len and 0xC0 == 0xC0) return pos + 2
            pos += 1 + len
        }
        throw IOException("DoH name truncated")
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
}
