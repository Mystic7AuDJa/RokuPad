package app.rokupad.ecp

/**
 * Small IPv4 helpers. RokuPad only talks to private (home network)
 * addresses, so a typo or a malicious link can't make it send requests to
 * the internet.
 */
object LanAddress {

    /** Parses dotted IPv4 ("192.168.1.50") into 4 octets, or null. */
    fun parseIpv4(text: String): IntArray? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        val out = IntArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val v = p.toInt()
            if (v > 255) return null
            out[i] = v
        }
        return out
    }

    /** RFC 1918 ranges, plus 169.254/16 link-local. Loopback is allowed only for tests. */
    fun isPrivate(ip: String, allowLoopback: Boolean = false): Boolean {
        val o = parseIpv4(ip) ?: return false
        return when {
            o[0] == 10 -> true
            o[0] == 172 && o[1] in 16..31 -> true
            o[0] == 192 && o[1] == 168 -> true
            o[0] == 169 && o[1] == 254 -> true
            o[0] == 127 -> allowLoopback
            else -> false
        }
    }

    fun sameSlash24(a: String, b: String): Boolean {
        val x = parseIpv4(a) ?: return false
        val y = parseIpv4(b) ?: return false
        return x[0] == y[0] && x[1] == y[1] && x[2] == y[2]
    }

    /** "192.168.1.50" -> "192.168.1." */
    fun slash24Prefix(ip: String): String? {
        val o = parseIpv4(ip) ?: return null
        return "${o[0]}.${o[1]}.${o[2]}."
    }

    /** Pulls the host out of "http://192.168.1.50:8060/" or returns null. */
    fun hostFromLocation(location: String): String? {
        val s = location.trim()
        val afterScheme = s.substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        val hostPort = afterScheme.substringBefore('/')
        val host = hostPort.substringBefore(':')
        return host.ifEmpty { null }
    }

    fun portFromLocation(location: String, default: Int = 8060): Int {
        val hostPort = location.trim().substringAfter("://", "").substringBefore('/')
        if (!hostPort.contains(':')) return default
        return hostPort.substringAfter(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: default
    }
}
