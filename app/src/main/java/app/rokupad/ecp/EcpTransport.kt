package app.rokupad.ecp

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection

/** What came back from one HTTP request. */
class TransportResponse(val status: Int, val body: ByteArray, val elapsedMs: Long) {
    val bodyText: String get() = String(body, Charsets.UTF_8)
}

/**
 * The only thing EcpClient needs from the network: "do this request, give me
 * the status and body". It is an interface so the JVM tests can point the
 * client at the mock ECP server, and so the phone build can route requests
 * over the Wi-Fi network even when a VPN or mobile data is the default route.
 */
interface EcpTransport {
    @Throws(IOException::class)
    fun request(method: String, url: String, connectTimeoutMs: Int, readTimeoutMs: Int, maxBytes: Int): TransportResponse
}

/**
 * Plain java.net.HttpURLConnection. No libraries, and it honours Android's
 * network security config (cleartext is allowed app-wide there).
 *
 * [opener] lets Android pass `network::openConnection` to pin traffic to Wi-Fi.
 */
class HttpUrlConnectionTransport(
    private val opener: (URL) -> URLConnection = { it.openConnection() }
) : EcpTransport {

    override fun request(method: String, url: String, connectTimeoutMs: Int, readTimeoutMs: Int, maxBytes: Int): TransportResponse {
        val started = System.nanoTime()
        val conn = opener(URL(url)) as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = connectTimeoutMs
            conn.readTimeout = readTimeoutMs
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", "RokuPad")
            if (method == "POST") {
                // ECP POSTs carry no body; send an explicit zero length.
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(0)
                conn.outputStream.close()
            }
            val status = conn.responseCode
            val stream: InputStream? = if (status >= 400) conn.errorStream else conn.inputStream
            val body = stream?.use { readCapped(it, maxBytes) } ?: ByteArray(0)
            return TransportResponse(status, body, (System.nanoTime() - started) / 1_000_000)
        } finally {
            conn.disconnect()
        }
    }

    private fun readCapped(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            val room = maxBytes - out.size()
            if (room <= 0) break
            out.write(buf, 0, minOf(n, room))
        }
        return out.toByteArray()
    }
}
