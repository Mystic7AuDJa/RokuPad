package app.rokupad.settings

import android.content.Context
import android.content.SharedPreferences

/** Everything RokuPad remembers, in one SharedPreferences file. Nothing sensitive is stored. */
class SettingsStore(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("rokupad", Context.MODE_PRIVATE)

    var tvSerial: String?
        get() = p.getString("tv_serial", null)
        set(v) = p.edit().putString("tv_serial", v).apply()
    var tvName: String?
        get() = p.getString("tv_name", null)
        set(v) = p.edit().putString("tv_name", v).apply()
    var tvHost: String?
        get() = p.getString("tv_host", null)
        set(v) = p.edit().putString("tv_host", v).apply()
    var tvPort: Int
        get() = p.getInt("tv_port", 8060)
        set(v) = p.edit().putInt("tv_port", v).apply()
    var tvLastSeen: Long
        get() = p.getLong("tv_last_seen", 0L)
        set(v) = p.edit().putLong("tv_last_seen", v).apply()

    /** Pause between typed characters, 0-300 ms. */
    var keyDelayMs: Int
        get() = p.getInt("key_delay_ms", 0)
        set(v) = p.edit().putInt("key_delay_ms", v.coerceIn(0, 300)).apply()
    var haptics: Boolean
        get() = p.getBoolean("haptics", true)
        set(v) = p.edit().putBoolean("haptics", v).apply()
    var keepScreenOn: Boolean
        get() = p.getBoolean("keep_screen_on", false)
        set(v) = p.edit().putBoolean("keep_screen_on", v).apply()
    var volumeKeys: Boolean
        get() = p.getBoolean("volume_keys", true)
        set(v) = p.edit().putBoolean("volume_keys", v).apply()
    var verboseLog: Boolean
        get() = p.getBoolean("verbose_log", false)
        set(v) = p.edit().putBoolean("verbose_log", v).apply()
    var allowAnyIp: Boolean
        get() = p.getBoolean("allow_any_ip", false)
        set(v) = p.edit().putBoolean("allow_any_ip", v).apply()
    var bindToWifi: Boolean
        get() = p.getBoolean("bind_wifi", true)
        set(v) = p.edit().putBoolean("bind_wifi", v).apply()
    var powerToggle: Boolean
        get() = p.getBoolean("power_toggle", false)
        set(v) = p.edit().putBoolean("power_toggle", v).apply()
    var clearCount: Int
        get() = p.getInt("clear_count", 30)
        set(v) = p.edit().putInt("clear_count", v.coerceIn(1, 200)).apply()
    var enterAfterSend: Boolean
        get() = p.getBoolean("enter_after_send", true)
        set(v) = p.edit().putBoolean("enter_after_send", v).apply()
    var hiddenInputs: Set<String>
        get() = p.getStringSet("hidden_inputs", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("hidden_inputs", HashSet(v)).apply()

    fun forgetTv() {
        p.edit().remove("tv_serial").remove("tv_name").remove("tv_host").remove("tv_port").remove("tv_last_seen").apply()
    }
}
