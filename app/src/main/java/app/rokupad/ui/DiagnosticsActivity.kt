package app.rokupad.ui

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import app.rokupad.BuildInfo
import app.rokupad.ecp.ControlCheck
import app.rokupad.ecp.EcpResult

/**
 * Copyable text for QA reports: phone and TV facts plus the last requests
 * with their real status codes and bodies. Typed characters are hidden
 * unless verbose logging is on.
 */
class DiagnosticsActivity : Activity() {
    private lateinit var out: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Views.page(this, "Diagnostics")
        val r = Views.row(col)
        Views.button(r, "Copy", accent = true) { Ui.copy(this, "RokuPad diagnostics", out.text.toString()); Ui.toast(this, "Copied") }
        Views.button(r, "Refresh") { render() }
        val r2 = Views.row(col)
        Views.button(r2, "Check control access") { checkControl() }
        Views.button(r2, "Clear log") { rokuApp.log.clear(); render() }
        out = Views.body(col, "", muted = false, selectable = true)
        out.typeface = android.graphics.Typeface.MONOSPACE
        out.textSize = 12f
        render()
    }

    private fun render() {
        val app = rokuApp
        val s = app.settings
        val own = app.wifi.ownIpv4()
        val head = buildString {
            appendLine("RokuPad ${BuildInfo.VERSION_NAME} (${BuildInfo.VERSION_CODE})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Phone IP: ${own?.let { "${it.first}/${it.second}" } ?: "not on Wi-Fi"}   VPN: ${app.wifi.vpnActive()}")
            appendLine("TV: ${s.tvName ?: "-"}  ${s.tvHost ?: "-"}:${s.tvPort}  serial ${s.tvSerial ?: "-"}")
            appendLine("Same /24: ${if (s.tvHost == null || own == null) "?" else !app.phoneAndTvOnDifferentSubnets()}")
            appendLine("Key delay ${s.keyDelayMs} ms, bind Wi-Fi ${s.bindToWifi}, verbose ${s.verboseLog}, queue depth ${app.queue.depth}, dropped repeats ${app.queue.droppedCount}")
            appendLine("---- last requests (newest last) ----")
        }
        out.text = head + app.log.snapshot().joinToString("\n")
    }

    private fun checkControl() {
        val app = rokuApp
        val c = app.currentClient() ?: run { Ui.toast(this, "No TV saved"); return }
        app.background.execute {
            val (r, info) = c.deviceInfo()
            if (info != null) {
                app.log.add("device-info: vendor=${info.vendorName} model=${info.modelName} os=${info.softwareVersion} power=${info.powerMode} tv=${info.isTv} private-listening=${info.supportsPrivateListening}")
            }
            val check = if (r is EcpResult.Success) ControlCheck.run(c) else r
            app.log.add("Control check: " + when (check) {
                null -> "inconclusive (no app list to test with)"
                is EcpResult.Success -> "allowed"
                else -> Ui.describe(check)
            })
            runOnUiThread { render() }
        }
    }
}
