package app.rokupad.ecp

/**
 * Every key RokuPad can send with POST /keypress/<ecpName>.
 *
 * The list is the union of the keys in Roku's ECP documentation and the
 * key table in the rokuecp Python library (const.py, MIT licence). Each key
 * says where it came from, because a few of them are only known from the
 * library and have not been proven on the real TV yet.
 */
enum class RokuKey(val ecpName: String, val source: Source, val repeatable: Boolean = false) {
    // Standard keys (Roku ECP documentation)
    HOME("Home", Source.DOCUMENTED),
    REV("Rev", Source.DOCUMENTED, repeatable = true),
    FWD("Fwd", Source.DOCUMENTED, repeatable = true),
    PLAY("Play", Source.DOCUMENTED),
    SELECT("Select", Source.DOCUMENTED),
    LEFT("Left", Source.DOCUMENTED, repeatable = true),
    RIGHT("Right", Source.DOCUMENTED, repeatable = true),
    DOWN("Down", Source.DOCUMENTED, repeatable = true),
    UP("Up", Source.DOCUMENTED, repeatable = true),
    BACK("Back", Source.DOCUMENTED),
    INSTANT_REPLAY("InstantReplay", Source.DOCUMENTED),
    INFO("Info", Source.DOCUMENTED),
    BACKSPACE("Backspace", Source.DOCUMENTED),
    SEARCH("Search", Source.DOCUMENTED),
    ENTER("Enter", Source.DOCUMENTED),
    FIND_REMOTE("FindRemote", Source.DOCUMENTED),

    // Roku TV keys (documented for Roku TVs)
    VOLUME_UP("VolumeUp", Source.DOCUMENTED, repeatable = true),
    VOLUME_DOWN("VolumeDown", Source.DOCUMENTED, repeatable = true),
    VOLUME_MUTE("VolumeMute", Source.DOCUMENTED),
    POWER_OFF("PowerOff", Source.DOCUMENTED),
    CHANNEL_UP("ChannelUp", Source.DOCUMENTED, repeatable = true),
    CHANNEL_DOWN("ChannelDown", Source.DOCUMENTED, repeatable = true),
    INPUT_TUNER("InputTuner", Source.DOCUMENTED),
    INPUT_HDMI1("InputHDMI1", Source.DOCUMENTED),
    INPUT_HDMI2("InputHDMI2", Source.DOCUMENTED),
    INPUT_HDMI3("InputHDMI3", Source.DOCUMENTED),
    INPUT_HDMI4("InputHDMI4", Source.DOCUMENTED),
    INPUT_AV1("InputAV1", Source.DOCUMENTED),

    // Only known from the rokuecp key table; the M0 probe decides if the TV honours them.
    POWER("Power", Source.LIBRARY_ONLY),
    POWER_ON("PowerOn", Source.LIBRARY_ONLY),
    SLEEP("Sleep", Source.LIBRARY_ONLY);

    enum class Source { DOCUMENTED, LIBRARY_ONLY }

    val path: String get() = "keypress/$ecpName"

    companion object {
        val INPUTS: List<RokuKey> = listOf(INPUT_TUNER, INPUT_HDMI1, INPUT_HDMI2, INPUT_HDMI3, INPUT_HDMI4, INPUT_AV1)

        fun fromEcpName(name: String): RokuKey? = values().firstOrNull { it.ecpName == name }
    }
}
