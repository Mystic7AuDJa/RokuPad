package app.rokupad.ecp

/**
 * Decides whether a failed keypress means "the TV is blocking remote apps".
 *
 * Roku documents no single status code for this. Reports seen while writing
 * the spec: 403 with an empty body, 401, and a 200-less reply whose body says
 * "ECP command not allowed in Limited mode". So we look at all of them.
 */
object ControlBlockedDetector {
    private val BODY_MARKERS = listOf("not allowed", "limited mode")

    fun isBlocked(path: String, status: Int, body: String): Boolean {
        if (status in 200..299) return false
        val gated = isGatedPath(path)
        if (gated && (status == 401 || status == 403)) return true
        val lower = body.lowercase()
        return BODY_MARKERS.any { lower.contains(it) }
    }

    /** Endpoints the TV setting controls, per the ECP docs. */
    fun isGatedPath(path: String): Boolean {
        val p = path.trimStart('/')
        return p.startsWith("keypress/") || p.startsWith("keydown/") || p.startsWith("keyup/") ||
            p.startsWith("query/icon/") || p.startsWith("query/tv-")
    }

    /**
     * The third rule from the spec: device-info answered fine, yet a keypress
     * failed with a non-2xx code. Callers use this after a failed key when the
     * last device-info read succeeded.
     */
    fun blockedAfterGoodDeviceInfo(deviceInfoOk: Boolean, keyStatus: Int): Boolean =
        deviceInfoOk && keyStatus !in 200..299 && keyStatus != 404
}
