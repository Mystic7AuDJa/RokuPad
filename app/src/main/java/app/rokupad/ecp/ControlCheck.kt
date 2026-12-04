package app.rokupad.ecp

/**
 * "Is remote control allowed?" without pressing anything on the TV.
 * /query/icon is gated by the same TV setting as keypresses (ECP docs), so
 * reading one app icon answers the question silently.
 *
 * Returns Success / ControlBlocked / another failure, or null when the TV
 * gave no app list to test with.
 */
object ControlCheck {
    fun run(client: EcpClient): EcpResult? {
        val (r, apps) = client.apps()
        if (r !is EcpResult.Success) return if (r is EcpResult.ControlBlocked) r else null
        val first = apps?.firstOrNull() ?: return null
        return client.icon(first.id)
    }
}
