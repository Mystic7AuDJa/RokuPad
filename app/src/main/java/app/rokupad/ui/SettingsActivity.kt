package app.rokupad.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.SeekBar
import app.rokupad.BuildInfo
import app.rokupad.R
import app.rokupad.ecp.RokuKey
import app.rokupad.tile.PowerTileService

class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = rokuApp.settings
        val col = Views.page(this, "Settings")

        Views.heading(col, "TV")
        Views.body(col, if (s.tvHost == null) "No TV saved." else "${s.tvName ?: "TV"} at ${s.tvHost} (serial ${s.tvSerial ?: "?"})", muted = true)
        val tvRow = Views.row(col)
        Views.button(tvRow, "Change TV") { startActivity(Intent(this, ConnectActivity::class.java)) }
        Views.button(tvRow, "Forget TV") {
            s.forgetTv(); rokuApp.invalidateClient(); Ui.toast(this, "TV forgotten"); recreate()
        }

        Views.heading(col, "Typing speed")
        val delayLabel = Views.body(col, delayText(s.keyDelayMs), muted = true)
        val seek = SeekBar(this)
        seek.max = 30 // 0..300 ms in 10 ms steps
        seek.progress = s.keyDelayMs / 10
        seek.contentDescription = "Delay between typed characters"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { s.keyDelayMs = p * 10; delayLabel.text = delayText(p * 10) }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        col.addView(seek)
        val clearLabel = Views.body(col, "Clear TV field sends ${s.clearCount} × Backspace", muted = true)
        val clearSeek = SeekBar(this)
        clearSeek.max = 100
        clearSeek.progress = s.clearCount
        clearSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) { s.clearCount = maxOf(1, p); clearLabel.text = "Clear TV field sends ${s.clearCount} × Backspace" }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        col.addView(clearSeek)

        Views.heading(col, "Phone")
        check(col, "Vibrate on button press", s.haptics) { s.haptics = it }
        check(col, "Keep the screen on while RokuPad is open", s.keepScreenOn) { s.keepScreenOn = it }
        check(col, "Phone volume buttons change TV volume (while RokuPad is open)", s.volumeKeys) { s.volumeKeys = it }

        Views.heading(col, "Power button")
        check(col, "Use the single Power toggle key instead of PowerOn/PowerOff (try this if the probe shows Power works better)", s.powerToggle) { s.powerToggle = it }
        if (Build.VERSION.SDK_INT >= 33) {
            Views.button(col, "Add power tile to Quick Settings") { addTile() }
        }

        Views.heading(col, "Inputs")
        Views.button(col, "Choose which inputs to show") { pickInputs() }

        Views.heading(col, "Network")
        check(col, "Send over Wi-Fi even when a VPN or mobile data is active", s.bindToWifi) { s.bindToWifi = it; rokuApp.invalidateClient() }
        check(col, "Debug: allow any IP address (not only home-network addresses)", s.allowAnyIp) { s.allowAnyIp = it; rokuApp.invalidateClient() }

        Views.heading(col, "Diagnostics")
        check(col, "Verbose logging (shows typed characters in the log; may include passwords)", s.verboseLog) {
            s.verboseLog = it; rokuApp.log.verbose = it
        }
        val r = Views.row(col)
        Views.button(r, "Diagnostics") { startActivity(Intent(this, DiagnosticsActivity::class.java)) }
        Views.button(r, "Help") { startActivity(Intent(this, HelpActivity::class.java)) }

        Views.body(col, "\nRokuPad ${BuildInfo.VERSION_NAME} (${BuildInfo.VERSION_CODE}). Local network only: no internet, accounts or analytics.", muted = true)
    }

    private fun delayText(ms: Int) = if (ms == 0) "No pause between typed characters (fastest)" else "$ms ms pause between typed characters"

    private fun check(col: LinearLayout, label: String, value: Boolean, onChange: (Boolean) -> Unit): CheckBox {
        val c = CheckBox(this)
        c.text = label
        c.isChecked = value
        c.minHeight = Views.dp(this, 48)
        c.setTextColor(getColor(R.color.text))
        c.setOnCheckedChangeListener { _, v -> onChange(v) }
        col.addView(c)
        return c
    }

    private fun pickInputs() {
        val s = rokuApp.settings
        val keys = RokuKey.INPUTS
        val labels = keys.map { MainActivity.inputLabel(it) }.toTypedArray()
        val checked = keys.map { it.ecpName !in s.hiddenInputs }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("Inputs to show")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Save") { _, _ ->
                s.hiddenInputs = keys.filterIndexed { i, _ -> !checked[i] }.map { it.ecpName }.toSet()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) return
        val sbm = getSystemService(StatusBarManager::class.java) ?: return
        sbm.requestAddTileService(
            ComponentName(this, PowerTileService::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_tile_power),
            mainExecutor
        ) { result -> runOnUiThread { Ui.toast(this, if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) "Tile added" else "Tile not added") } }
    }
}
