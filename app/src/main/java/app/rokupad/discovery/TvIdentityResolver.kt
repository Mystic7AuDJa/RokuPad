package app.rokupad.discovery

import app.rokupad.ecp.DeviceInfo

/** A Roku we have confirmed by reading its device-info. */
data class TvCandidate(val host: String, val port: Int, val info: DeviceInfo) {
    val serial: String? get() = info.serialNumber
}

/**
 * The TV is remembered by serial number, because its IP address can change
 * whenever the router hands out addresses (DHCP). These helpers decide which
 * candidate is "our" TV.
 */
object TvIdentityResolver {

    /** The candidate whose serial matches the stored one, if any. */
    fun match(storedSerial: String?, candidates: List<TvCandidate>): TvCandidate? {
        if (storedSerial.isNullOrBlank()) return null
        return candidates.firstOrNull { it.serial.equals(storedSerial, ignoreCase = true) }
    }

    /** Whether the device at the stored IP is a different TV than the one we saved. */
    fun isDifferentTv(storedSerial: String?, info: DeviceInfo): Boolean {
        val s = info.serialNumber ?: return false
        return !storedSerial.isNullOrBlank() && !s.equals(storedSerial, ignoreCase = true)
    }

    /** Only Roku devices are worth listing (vendor or model mentions Roku, or the device reports ECP-only fields). */
    fun looksLikeRoku(info: DeviceInfo): Boolean {
        val vendor = info.vendorName.orEmpty()
        val model = info.modelName.orEmpty()
        return vendor.contains("Roku", true) || model.contains("Roku", true) ||
            info.raw.containsKey("software-build") || info.raw.containsKey("power-mode") || info.isTv
    }
}
