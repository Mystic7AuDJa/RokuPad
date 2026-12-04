package app.rokupad.discovery

import app.rokupad.ecp.LanAddress
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/** One Roku that answered an SSDP search. */
data class SsdpHit(val location: String, val host: String, val port: Int, val serial: String?, val server: String?)

/**
 * Reads an SSDP reply such as:
 *
 *   HTTP/1.1 200 OK
 *   ST: roku:ecp
 *   LOCATION: http://192.168.1.50:8060/
 *   USN: uuid:roku:ecp:X00000123456
 *
 * Header names are case-insensitive. Replies without a usable LOCATION, or
 * whose ST/USN show they are not a Roku ECP answer, return null.
 */
object SsdpResponseParser {

    fun headers(text: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in text.split("\r\n", "\n")) {
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            val name = line.substring(0, idx).trim().lowercase()
            if (name.isEmpty() || name.contains(' ')) continue
            if (!map.containsKey(name)) map[name] = line.substring(idx + 1).trim()
        }
        return map
    }

    fun parse(text: String): SsdpHit? {
        val firstLine = text.lineSequence().firstOrNull()?.trim() ?: return null
        val isReply = firstLine.startsWith("HTTP/1.1 200", ignoreCase = true)
        val isNotify = firstLine.startsWith("NOTIFY", ignoreCase = true)
        if (!isReply && !isNotify) return null
        val h = headers(text)
        val st = h["st"] ?: h["nt"]
        val usn = h["usn"]
        val looksRoku = (st != null && st.equals("roku:ecp", ignoreCase = true)) ||
            (usn != null && usn.contains("roku:ecp", ignoreCase = true))
        if (!looksRoku) return null
        val location = h["location"] ?: return null
        val host = LanAddress.hostFromLocation(location) ?: return null
        val port = LanAddress.portFromLocation(location)
        return SsdpHit(location, host, port, serialFromUsn(usn), h["server"])
    }

    /** "uuid:roku:ecp:X00000123456" -> "X00000123456" */
    fun serialFromUsn(usn: String?): String? {
        if (usn == null) return null
        val marker = "roku:ecp:"
        val i = usn.indexOf(marker, ignoreCase = true)
        if (i < 0) return null
        return usn.substring(i + marker.length).substringBefore("::").trim().ifEmpty { null }
    }

    fun searchMessage(group: String, port: Int, mx: Int = 2): String =
        "M-SEARCH * HTTP/1.1\r\n" +
            "HOST: $group:$port\r\n" +
            "MAN: \"ssdp:discover\"\r\n" +
            "MX: $mx\r\n" +
            "ST: roku:ecp\r\n" +
            "\r\n"
}

/**
 * Sends the SSDP M-SEARCH twice (UDP can lose packets) and collects replies
 * for [listenMs]. Address and port are parameters so the JVM test can run it
 * against a loopback responder; on the phone they are 239.255.255.250:1900.
 *
 * Android drops multicast replies unless a WifiManager.MulticastLock is
 * held, so the caller passes [beforeSend]/[afterDone] hooks to take and
 * release it.
 */
class SsdpDiscoverer(
    private val groupAddress: String = "239.255.255.250",
    private val groupPort: Int = 1900,
    private val listenMs: Int = 3000,
    private val socketFactory: () -> DatagramSocket = { DatagramSocket(null as java.net.SocketAddress?).apply { reuseAddress = true; bind(InetSocketAddress(0)) } }
) {
    @Volatile private var cancelled = false

    fun cancel() { cancelled = true }

    @Throws(IOException::class)
    fun discover(beforeSend: () -> Unit = {}, afterDone: () -> Unit = {}, onHit: (SsdpHit) -> Unit = {}): List<SsdpHit> {
        cancelled = false
        val found = LinkedHashMap<String, SsdpHit>()
        beforeSend()
        try {
            socketFactory().use { socket ->
                val payload = SsdpResponseParser.searchMessage(groupAddress, groupPort).toByteArray(Charsets.US_ASCII)
                val target = InetAddress.getByName(groupAddress)
                val packet = DatagramPacket(payload, payload.size, target, groupPort)
                socket.send(packet)
                val start = System.currentTimeMillis()
                val deadline = start + listenMs
                val secondAt = start + 300
                var secondSent = false
                val buf = ByteArray(2048)
                while (!cancelled) {
                    val now = System.currentTimeMillis()
                    if (!secondSent && now >= secondAt) {
                        socket.send(packet); secondSent = true
                    }
                    val remaining = deadline - now
                    if (remaining <= 0) break
                    val wait = if (secondSent) remaining else minOf(remaining, secondAt - now)
                    socket.soTimeout = wait.toInt().coerceAtLeast(1)
                    val reply = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(reply)
                    } catch (e: SocketTimeoutException) {
                        continue
                    }
                    val text = String(reply.data, reply.offset, reply.length, Charsets.UTF_8)
                    val hit = SsdpResponseParser.parse(text) ?: continue
                    val key = hit.serial ?: hit.host
                    if (!found.containsKey(key)) {
                        found[key] = hit
                        onHit(hit)
                    }
                }
            }
        } finally {
            afterDone()
        }
        return found.values.toList()
    }
}
