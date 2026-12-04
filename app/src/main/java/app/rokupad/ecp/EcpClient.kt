package app.rokupad.ecp

import app.rokupad.util.RingLog
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Talks ECP to one TV. Every method blocks, so call it from a background
 * thread (the CommandQueue for keys, a worker for queries).
 *
 * @param host the TV's IPv4 address
 * @param allowAnyHost debug switch: skip the "private address only" check
 * @param allowLoopback lets the JVM tests use 127.0.0.1
 */
class EcpClient(
    val host: String,
    val port: Int = 8060,
    private val transport: EcpTransport,
    private val log: RingLog? = null,
    private val allowAnyHost: Boolean = false,
    private val allowLoopback: Boolean = false,
    private val keyConnectTimeoutMs: Int = 2500,
    private val keyReadTimeoutMs: Int = 3000,
    private val queryTimeoutMs: Int = 4000
) {
    val baseUrl: String get() = "http://$host:$port/"

    /** Set after each device-info read; used by the third "blocked" rule. */
    @Volatile var lastDeviceInfoOk: Boolean = false
        private set

    fun keypress(key: RokuKey): EcpResult = post(key.path)
    fun keydown(key: RokuKey): EcpResult = post("keydown/${key.ecpName}")
    fun keyup(key: RokuKey): EcpResult = post("keyup/${key.ecpName}")

    /** [encoded] is already percent-encoded by LitEncoder. */
    fun literal(encoded: String): EcpResult = post("keypress/Lit_$encoded")

    fun launch(appId: String): EcpResult = post("launch/${pathSegment(appId)}")

    /** Undocumented on Roku's page but used by rokuecp. Kept for the probe and future use. */
    fun searchBrowse(keyword: String): EcpResult =
        post("search/browse?keyword=" + app.rokupad.keyboard.LitEncoder.percentEncode(keyword))

    fun deviceInfoRaw(): EcpResult {
        val r = get("query/device-info")
        lastDeviceInfoOk = r is EcpResult.Success
        return r
    }

    fun deviceInfo(): Pair<EcpResult, DeviceInfo?> {
        val r = deviceInfoRaw()
        val info = (r as? EcpResult.Success)?.let { EcpXml.parseDeviceInfo(it.body) }
        return r to info
    }

    fun apps(): Pair<EcpResult, List<RokuApp>?> {
        val r = get("query/apps")
        return r to (r as? EcpResult.Success)?.let { EcpXml.parseApps(it.body) }
    }

    fun activeApp(): Pair<EcpResult, ActiveApp?> {
        val r = get("query/active-app")
        return r to (r as? EcpResult.Success)?.let { EcpXml.parseActiveApp(it.body) }
    }

    fun icon(appId: String): EcpResult = get("query/icon/${pathSegment(appId)}", maxBytes = 512 * 1024)

    fun post(path: String): EcpResult = call("POST", path, keyConnectTimeoutMs, keyReadTimeoutMs, 16 * 1024)

    fun get(path: String, maxBytes: Int = 256 * 1024): EcpResult = call("GET", path, queryTimeoutMs, queryTimeoutMs, maxBytes)

    private fun call(method: String, path: String, connectMs: Int, readMs: Int, maxBytes: Int): EcpResult {
        if (!allowAnyHost && !LanAddress.isPrivate(host, allowLoopback)) {
            val r = EcpResult.Unreachable(EcpResult.Kind.NOT_PRIVATE_ADDRESS, "$host is not a home-network address")
            log?.add("$method /$path -> refused locally: not a private IPv4 address")
            return r
        }
        val url = "http://$host:$port/$path"
        return try {
            val resp = transport.request(method, url, connectMs, readMs, maxBytes)
            val snippet = snippet(resp.body)
            log?.add("$method /$path -> ${resp.status} (${resp.body.size} B, ${resp.elapsedMs} ms)" +
                if (resp.status !in 200..299 && snippet.isNotEmpty()) " body: $snippet" else "")
            when {
                resp.status in 200..299 -> EcpResult.Success(resp.status, resp.body)
                ControlBlockedDetector.isBlocked(path, resp.status, resp.bodyText) ||
                    (ControlBlockedDetector.isGatedPath(path) &&
                        ControlBlockedDetector.blockedAfterGoodDeviceInfo(lastDeviceInfoOk, resp.status)) ->
                    EcpResult.ControlBlocked(resp.status, snippet)
                else -> EcpResult.HttpError(resp.status, snippet)
            }
        } catch (e: IOException) {
            val r = classify(e)
            log?.add("$method /$path -> ${r.kind}: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
            r
        } catch (e: RuntimeException) {
            // e.g. a malformed URL from a bad stored address
            log?.add("$method /$path -> error: ${e.javaClass.simpleName} ${e.message ?: ""}".trim())
            EcpResult.Unreachable(EcpResult.Kind.OTHER, e.message ?: e.javaClass.simpleName)
        }
    }

    companion object {
        fun classify(e: IOException): EcpResult.Unreachable = when (e) {
            is ConnectException -> EcpResult.Unreachable(EcpResult.Kind.REFUSED, e.message ?: "connection refused")
            is SocketTimeoutException -> EcpResult.Unreachable(EcpResult.Kind.TIMEOUT, e.message ?: "timed out")
            is InterruptedIOException -> EcpResult.Unreachable(EcpResult.Kind.TIMEOUT, e.message ?: "timed out")
            is NoRouteToHostException -> EcpResult.Unreachable(EcpResult.Kind.NO_ROUTE, e.message ?: "no route to host")
            is UnknownHostException -> EcpResult.Unreachable(EcpResult.Kind.NO_ROUTE, e.message ?: "unknown host")
            else -> EcpResult.Unreachable(EcpResult.Kind.OTHER, e.message ?: e.javaClass.simpleName)
        }

        /** First 200 bytes of a body, on one line. */
        fun snippet(body: ByteArray): String =
            String(body, 0, minOf(body.size, 200), Charsets.UTF_8).replace(Regex("[\\r\\n\\t]+"), " ").trim()

        /** App ids are normally digits or "dev"; encode anything else so it stays one path segment. */
        fun pathSegment(s: String): String = app.rokupad.keyboard.LitEncoder.percentEncode(s)
    }
}
