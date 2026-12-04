package app.rokupad.ecp

/**
 * Which key the Power button sends (spec 6.2). device-info's power-mode says
 * whether the TV is on. On -> PowerOff. Standby or unknown -> PowerOn, which
 * only works if the TV keeps its network awake in standby (Fast TV Start).
 * Long-press sends the other one, and [preferToggle] switches both to the
 * single "Power" toggle key if the M0 probe shows that works better.
 */
object PowerLogic {
    fun primaryKey(powerMode: String?, preferToggle: Boolean): RokuKey {
        if (preferToggle) return RokuKey.POWER
        return if (powerMode.equals("PowerOn", ignoreCase = true)) RokuKey.POWER_OFF else RokuKey.POWER_ON
    }

    fun alternateKey(powerMode: String?, preferToggle: Boolean): RokuKey {
        if (preferToggle) return RokuKey.POWER_OFF
        return if (primaryKey(powerMode, false) == RokuKey.POWER_OFF) RokuKey.POWER_ON else RokuKey.POWER_OFF
    }
}
