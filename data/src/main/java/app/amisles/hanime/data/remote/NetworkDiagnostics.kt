package app.amisles.hanime.data.remote

import app.amisles.hanime.domain.repository.SessionRepository
import app.amisles.hanime.domain.repository.SiteSettings
import javax.inject.Inject
import javax.inject.Singleton
import app.amisles.hanime.domain.model.SiteProbeResult
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.security.cert.X509Certificate

/** 已下沉到 domain（[app.amisles.hanime.domain.model.DiagnosticType]）；保留别名。 */
typealias DiagnosticType = app.amisles.hanime.domain.model.DiagnosticType

/** 已下沉到 domain；保留别名。 */
typealias DiagnosticStatus = app.amisles.hanime.domain.model.DiagnosticStatus

/** 已下沉到 domain；保留别名。 */
typealias DiagnosticResult = app.amisles.hanime.domain.model.DiagnosticResult

/**
 * 站点可用性诊断器：检测 DNS、连接、证书、镜像 GATE、登录 cookie 有效性等常见问题。
 * 所有检测在 IO 线程执行，按 DNS → 连接 → SSL → 镜像状态 → 登录状态的顺序返回 [DiagnosticResult]。
 */
@Singleton
class NetworkDiagnostics @Inject constructor(
    private val site: SiteSettings,
    private val session: SessionRepository,
    private val dns: AppDns
) : app.amisles.hanime.domain.repository.DiagnosticsRepository {

    private val uaString =
        "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"

    // 三个检测项共用一个 OkHttpClient 实例，复用同一连接池与线程池，避免每次检测都新建并泄漏
    private val sharedClient = OkHttpClient.Builder()
        .dns(dns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .dns(dns)
        .connectTimeout(3, TimeUnit.SECONDS)
        .callTimeout(3, TimeUnit.SECONDS)
        .build()

    /** 运行全部诊断项，返回按检测顺序排列的结果列表。 */
    override suspend fun runAll(): List<DiagnosticResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiagnosticResult>()
        val baseUrl = site.baseUrl
        val host = runCatching { URL(baseUrl).host }.getOrNull() ?: ""

        // 1. DNS 解析
        val dnsResult = checkDns(host)
        results.add(dnsResult)

        // DNS 失败则后续连接类检测无法进行
        if (dnsResult.status != DiagnosticStatus.OK) {
            results.add(skipConnectivity(baseUrl))
            results.add(skipSsl(baseUrl))
            results.add(skipMirror(baseUrl))
            results.add(skipLogin())
            return@withContext results
        }

        // 2. TCP 连接 + HTTP 可达性
        val connResult = checkConnectivity(baseUrl)
        results.add(connResult)

        // 3. SSL 证书（仅 HTTPS）
        val sslResult = checkSslCertificate(baseUrl)
        results.add(sslResult)

        // 4. 镜像 GATE 状态
        val mirrorResult = checkMirrorStatus(baseUrl)
        results.add(mirrorResult)

        // 5. 登录状态（未登录则跳过）
        val loginResult = checkLoginStatus()
        results.add(loginResult)

        results
    }

    /** DNS 解析检测：尝试解析域名，失败说明 DNS 被污染或域名错误。 */
    private fun checkDns(host: String): DiagnosticResult {
        if (host.isBlank()) {
            return DiagnosticResult(
                type = DiagnosticType.DNS,
                status = DiagnosticStatus.FAIL,
                title = "DNS 解析",
                detail = "官网地址格式无效，无法提取域名",
                suggestion = "请在设置中检查官网网址是否正确"
            )
        }
        val start = System.currentTimeMillis()
        return try {
            val addresses = dns.lookup(host)
            val latency = System.currentTimeMillis() - start
            val ipList = addresses.take(3).joinToString(", ") { it.hostAddress ?: "" }
            DiagnosticResult(
                type = DiagnosticType.DNS,
                status = DiagnosticStatus.OK,
                title = "DNS 解析",
                detail = "域名 $host 解析成功：$ipList",
                latencyMs = latency
            )
        } catch (e: java.net.UnknownHostException) {
            DiagnosticResult(
                type = DiagnosticType.DNS,
                status = DiagnosticStatus.FAIL,
                title = "DNS 解析",
                detail = "无法解析域名 $host：${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "DNS 可能被污染，请尝试切换网络环境、使用 VPN，或在设置中切换其他镜像站地址"
            )
        } catch (e: SecurityException) {
            DiagnosticResult(
                type = DiagnosticType.DNS,
                status = DiagnosticStatus.FAIL,
                title = "DNS 解析",
                detail = "DNS 查询异常：${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络连接后重试"
            )
        }
    }

    /**
     * 连接可达性检测：发送 HTTP HEAD 请求，测量响应时间并按状态码判定成败。
     * 仅建连成功不等于可达 —— 服务端返回 403/429/5xx 时 TCP 连接是通的，但内容已被拦截
     * 或服务不可用，必须判定为 FAIL，否则诊断页会给出「一切正常」的误导结论。
     */
    private fun checkConnectivity(baseUrl: String): DiagnosticResult {
        val client = sharedClient
        val start = System.currentTimeMillis()
        return try {
            val request = Request.Builder()
                .url(baseUrl)
                .head()
                .header("User-Agent", uaString)
                .build()
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val code = response.code
                // 3xx：服务端可达并给出了跳转（镜像站的 / → /enter 即属此类），不算失败
                val location = response.header("Location")
                when (code) {
                    in 200..299 -> connectivityResult(
                        status = DiagnosticStatus.OK,
                        detail = "HTTP $code，耗时 ${latency}ms",
                        latencyMs = latency
                    )
                    in 300..399 -> connectivityResult(
                        status = DiagnosticStatus.OK,
                        detail = "HTTP $code，服务端可达" +
                            (if (!location.isNullOrBlank()) "，跳转至 $location" else ""),
                        latencyMs = latency
                    )
                    401, 403 -> connectivityResult(
                        status = DiagnosticStatus.FAIL,
                        detail = "HTTP $code，访问被拒绝",
                        latencyMs = latency,
                        suggestion = "请求被服务端拒绝，可能是 Cloudflare 校验或地区限制，请切换网络环境或更换镜像站"
                    )
                    404 -> connectivityResult(
                        status = DiagnosticStatus.FAIL,
                        detail = "HTTP $code，路径不存在",
                        latencyMs = latency,
                        suggestion = "官网地址可能已变更，请在设置中检查并更新"
                    )
                    429 -> connectivityResult(
                        status = DiagnosticStatus.FAIL,
                        detail = "HTTP $code，请求过于频繁",
                        latencyMs = latency,
                        suggestion = "当前 IP 被限流，请稍后重试或切换网络"
                    )
                    in 500..599 -> connectivityResult(
                        status = DiagnosticStatus.FAIL,
                        detail = "HTTP $code，服务端错误",
                        latencyMs = latency,
                        suggestion = "服务端异常或站点维护中（镜像站根路径返回 500 属正常，请以镜像站状态检测为准），可尝试更换镜像站"
                    )
                    else -> connectivityResult(
                        status = DiagnosticStatus.FAIL,
                        detail = "HTTP $code，响应异常",
                        latencyMs = latency,
                        suggestion = "服务端返回异常状态码，请尝试更换镜像站"
                    )
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            connectivityResult(
                status = DiagnosticStatus.FAIL,
                detail = "连接超时：${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "服务器响应过慢或网络不通，请检查网络后重试"
            )
        } catch (e: java.net.ConnectException) {
            connectivityResult(
                status = DiagnosticStatus.FAIL,
                detail = "连接被拒绝：${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "服务器可能离线，请尝试切换镜像站"
            )
        } catch (e: IOException) {
            connectivityResult(
                status = DiagnosticStatus.FAIL,
                detail = "连接异常：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = resetSuggestion(e)
            )
        } catch (e: IllegalArgumentException) {
            connectivityResult(
                status = DiagnosticStatus.FAIL,
                detail = "连接异常：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络连接"
            )
        }
    }

    private fun resetSuggestion(error: IOException): String? =
        if (error.message?.contains("reset", ignoreCase = true) == true) {
            "连接被重置，可能是 SNI 或目标 IP 在当前网络下被拦截；建议在设置中开启 DoH、使用私人 DNS 或更换网络"
        } else {
            null
        }

    /** 连接可达性结果工厂，统一 type/title，避免各分支重复书写。 */
    private fun connectivityResult(
        status: DiagnosticStatus,
        detail: String,
        latencyMs: Long? = null,
        suggestion: String? = null
    ) = DiagnosticResult(
        type = DiagnosticType.CONNECTIVITY,
        status = status,
        title = "连接可达性",
        detail = detail,
        latencyMs = latencyMs,
        suggestion = suggestion
    )

    /** SSL 证书检测：仅 HTTPS 地址才检测，验证证书链是否有效。 */
    private fun checkSslCertificate(baseUrl: String): DiagnosticResult {
        if (!baseUrl.startsWith("https://", ignoreCase = true)) {
            return DiagnosticResult(
                type = DiagnosticType.SSL_CERTIFICATE,
                status = DiagnosticStatus.SKIPPED,
                title = "SSL 证书",
                detail = "当前地址非 HTTPS，跳过证书检测"
            )
        }
        val start = System.currentTimeMillis()
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL(baseUrl)
            conn = (url.openConnection() as HttpsURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", uaString)
            }
            conn.connect()
            val latency = System.currentTimeMillis() - start
            val certs = conn.serverCertificates
            val certInfo = if (certs != null && certs.isNotEmpty()) {
                val cert = certs[0] as X509Certificate
                "颁发者：${cert.issuerX500Principal.name.take(40)}"
            } else {
                "证书信息不可用"
            }
            DiagnosticResult(
                type = DiagnosticType.SSL_CERTIFICATE,
                status = DiagnosticStatus.OK,
                title = "SSL 证书",
                detail = "证书有效，$certInfo",
                latencyMs = latency
            )
        } catch (e: SSLException) {
            DiagnosticResult(
                type = DiagnosticType.SSL_CERTIFICATE,
                status = DiagnosticStatus.FAIL,
                title = "SSL 证书",
                detail = "证书验证失败：${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "证书可能已过期或不被信任，请勿在该站点输入账号密码，尝试切换镜像站"
            )
        } catch (e: IOException) {
            DiagnosticResult(
                type = DiagnosticType.SSL_CERTIFICATE,
                status = DiagnosticStatus.FAIL,
                title = "SSL 证书",
                detail = "SSL 检测异常：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = resetSuggestion(e) ?: "请检查网络或切换镜像站"
            )
        } catch (e: ClassCastException) {
            DiagnosticResult(
                type = DiagnosticType.SSL_CERTIFICATE,
                status = DiagnosticStatus.FAIL,
                title = "SSL 证书",
                detail = "SSL 检测异常：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络或切换镜像站"
            )
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /** 镜像 GATE 状态检测：访问 /enter，验证镜像站是否可用（镜像站根路径 / 永远返回 500）。 */
    private fun checkMirrorStatus(baseUrl: String): DiagnosticResult {
        val enterUrl = baseUrl.trimEnd('/') + "/enter"
        val client = sharedClient.newBuilder().followRedirects(true).build()
        val start = System.currentTimeMillis()
        return try {
            val request = Request.Builder()
                .url(enterUrl)
                .get()
                .header("User-Agent", uaString)
                .build()
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                when (response.code) {
                    in 200..299 -> DiagnosticResult(
                        type = DiagnosticType.MIRROR_STATUS,
                        status = DiagnosticStatus.OK,
                        title = "镜像站状态",
                        detail = "/enter 返回 HTTP ${response.code}，镜像站可用",
                        latencyMs = latency
                    )
                    500 -> DiagnosticResult(
                        type = DiagnosticType.MIRROR_STATUS,
                        status = DiagnosticStatus.FAIL,
                        title = "镜像站状态",
                        detail = "/enter 返回 HTTP 500，镜像站 GATE 异常",
                        latencyMs = latency,
                        suggestion = "该镜像站可能已失效，请在设置中切换其他镜像站或官方域名"
                    )
                    else -> DiagnosticResult(
                        type = DiagnosticType.MIRROR_STATUS,
                        status = DiagnosticStatus.FAIL,
                        title = "镜像站状态",
                        detail = "/enter 返回 HTTP ${response.code}，镜像站异常",
                        latencyMs = latency,
                        suggestion = "镜像站状态异常，请尝试切换其他镜像站"
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticResult(
                type = DiagnosticType.MIRROR_STATUS,
                status = DiagnosticStatus.FAIL,
                title = "镜像站状态",
                detail = "镜像站检测失败：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = resetSuggestion(e) ?: "请检查网络或切换镜像站"
            )
        } catch (e: IllegalArgumentException) {
            DiagnosticResult(
                type = DiagnosticType.MIRROR_STATUS,
                status = DiagnosticStatus.FAIL,
                title = "镜像站状态",
                detail = "镜像站检测失败：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络或切换镜像站"
            )
        }
    }

    /**
     * 登录状态检测：用已保存的 cookie 请求 /login，被重定向到非 /login 页面说明 cookie 有效；
     * 停留在 /login 说明登录已失效。未登录时跳过此检测。
     */
    private fun checkLoginStatus(): DiagnosticResult {
        if (!session.isLoggedIn) {
            return DiagnosticResult(
                type = DiagnosticType.LOGIN_STATUS,
                status = DiagnosticStatus.SKIPPED,
                title = "登录状态",
                detail = "当前未登录，跳过登录检测"
            )
        }
        val baseUrl = site.baseUrl
        val loginUrl = baseUrl.trimEnd('/') + "/login"
        val sessionHost = session.loginCookieDomain
        val baseHost = runCatching { URL(baseUrl).host.orEmpty().lowercase() }.getOrDefault("")
        if (sessionHost.isBlank() || baseHost != sessionHost) {
            return DiagnosticResult(
                type = DiagnosticType.LOGIN_STATUS,
                status = DiagnosticStatus.SKIPPED,
                title = "登录状态",
                detail = "登录会话来源与当前站点不一致，已跳过检测（避免会话凭据发往其它站点）"
            )
        }
        // 使用不跟随重定向的 client，以便判断是否被重定向
        val client = sharedClient
        val start = System.currentTimeMillis()
        return try {
            val request = Request.Builder()
                .url(loginUrl)
                .get()
                .header("User-Agent", uaString)
                .header("Cookie", session.loginCookie.raw)
                .build()
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                when {
                    response.code in 300..399 -> DiagnosticResult(
                        type = DiagnosticType.LOGIN_STATUS,
                        status = DiagnosticStatus.OK,
                        title = "登录状态",
                        detail = "登录 cookie 有效（被重定向，HTTP ${response.code}）",
                        latencyMs = latency
                    )
                    response.code == 200 -> DiagnosticResult(
                        type = DiagnosticType.LOGIN_STATUS,
                        status = DiagnosticStatus.FAIL,
                        title = "登录状态",
                        detail = "登录 cookie 可能已失效（仍停留在 /login 页面）",
                        latencyMs = latency,
                        suggestion = "请在我的页面重新登录"
                    )
                    else -> DiagnosticResult(
                        type = DiagnosticType.LOGIN_STATUS,
                        status = DiagnosticStatus.FAIL,
                        title = "登录状态",
                        detail = "登录检测异常：HTTP ${response.code}",
                        latencyMs = latency,
                        suggestion = "请尝试重新登录"
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticResult(
                type = DiagnosticType.LOGIN_STATUS,
                status = DiagnosticStatus.FAIL,
                title = "登录状态",
                detail = "登录检测失败：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络后重试"
            )
        } catch (e: IllegalArgumentException) {
            DiagnosticResult(
                type = DiagnosticType.LOGIN_STATUS,
                status = DiagnosticStatus.FAIL,
                title = "登录状态",
                detail = "登录检测失败：${e.javaClass.simpleName} - ${e.message}",
                latencyMs = System.currentTimeMillis() - start,
                suggestion = "请检查网络后重试"
            )
        }
    }

    // 跳过项工厂方法（DNS 失败时后续检测无意义）
    private fun skipConnectivity(baseUrl: String) = DiagnosticResult(
        type = DiagnosticType.CONNECTIVITY,
        status = DiagnosticStatus.SKIPPED,
        title = "连接可达性",
        detail = "DNS 解析失败，跳过连接检测"
    )

    private fun skipSsl(baseUrl: String) = DiagnosticResult(
        type = DiagnosticType.SSL_CERTIFICATE,
        status = DiagnosticStatus.SKIPPED,
        title = "SSL 证书",
        detail = "DNS 解析失败，跳过证书检测"
    )

    private fun skipMirror(baseUrl: String) = DiagnosticResult(
        type = DiagnosticType.MIRROR_STATUS,
        status = DiagnosticStatus.SKIPPED,
        title = "镜像站状态",
        detail = "DNS 解析失败，跳过镜像站检测"
    )

    private fun skipLogin() = DiagnosticResult(
        type = DiagnosticType.LOGIN_STATUS,
        status = DiagnosticStatus.SKIPPED,
        title = "登录状态",
        detail = "DNS 解析失败，跳过登录检测"
    )

    override suspend fun probeSite(): SiteProbeResult = withContext(Dispatchers.IO) {
        if (probeHostOf(site.baseUrl) == null) {
            return@withContext SiteProbeResult.Unreachable(SiteProbeResult.Reason.INVALID_URL)
        }
        val startedAt = System.currentTimeMillis()
        try {
            probeCode(site.baseUrl)
            SiteProbeResult.Reachable(System.currentTimeMillis() - startedAt)
        } catch (e: IOException) {
            SiteProbeResult.Unreachable(probeFailureReason(e))
        } catch (e: IllegalArgumentException) {
            SiteProbeResult.Unreachable(SiteProbeResult.Reason.INVALID_URL)
        }
    }

    private fun probeCode(baseUrl: String): Int =
        try {
            executeProbe(baseUrl, "HEAD")
        } catch (headFailure: IOException) {
            executeProbe(baseUrl, "GET")
        }

    private fun executeProbe(baseUrl: String, method: String): Int {
        val request = Request.Builder()
            .url(baseUrl)
            .method(method, null)
            .header("User-Agent", uaString)
            .build()
        return probeClient.newCall(request).execute().use { it.code }
    }

    companion object {
        internal fun probeHostOf(baseUrl: String): String? =
            runCatching { URL(baseUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }

        internal fun probeFailureReason(failure: IOException): SiteProbeResult.Reason = when (failure) {
            is UnknownHostException -> SiteProbeResult.Reason.DNS
            is SocketTimeoutException -> SiteProbeResult.Reason.TIMEOUT
            else -> SiteProbeResult.Reason.IO
        }
    }
}
