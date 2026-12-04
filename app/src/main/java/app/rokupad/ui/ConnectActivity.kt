package app.rokupad.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import app.rokupad.discovery.SsdpDiscoverer
import app.rokupad.discovery.SubnetScanner
import app.rokupad.discovery.TvCandidate
import app.rokupad.ecp.LanAddress

/**
 * Find the TV: SSDP discovery runs on open, the /24 scan is one tap away,
 * and manual IP entry is always visible (spec 8.3).
 */
class ConnectActivity : Activity() {

    private val found = ArrayList<TvCandidate>()
    private lateinit var listAdapter: ArrayAdapter<TvCandidate>
    private lateinit var info: TextView
    private lateinit var progress: ProgressBar
    private var ssdp: SsdpDiscoverer? = null
    private var scanner: SubnetScanner? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = Views.page(this, "Find your TV")
        val app = rokuApp

        Views.heading(col, "Type the TV's IP address")
        val ipRow = Views.row(col)
        val ip = EditText(this)
        ip.hint = "e.g. 192.168.1.50"
        ip.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        ip.imeOptions = EditorInfo.IME_ACTION_GO
        ip.setText(app.settings.tvHost ?: "")
        ipRow.addView(ip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        Views.button(ipRow, "Connect", accent = true) { connectManual(ip.text.toString()) }
        ip.setOnEditorActionListener { _, _, _ -> connectManual(ip.text.toString()); true }
        Views.body(col, "Find it on the TV under Settings > Network > About, or in your router's device list.", muted = true)

        Views.heading(col, "TVs found on this network")
        info = Views.body(col, "Searching…", muted = true)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progress.isIndeterminate = true
        col.addView(progress)

        val list = ListView(this)
        listAdapter = object : ArrayAdapter<TvCandidate>(this, android.R.layout.simple_list_item_2, android.R.id.text1, found) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val v = super.getView(position, convertView, parent)
                val c = found[position]
                v.findViewById<TextView>(android.R.id.text1).text = c.info.displayName
                v.findViewById<TextView>(android.R.id.text2).text =
                    "${c.host}  ·  ${listOfNotNull(c.info.vendorName, c.info.modelName).joinToString(" ")}  ·  serial ${c.serial ?: "?"}"
                return v
            }
        }
        list.adapter = listAdapter
        list.setOnItemClickListener { _, _, pos, _ -> choose(found[pos]) }
        col.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(this, 220)))

        val r = Views.row(col)
        Views.button(r, "Search again") { startSsdp() }
        Views.button(r, "Scan subnet") { startScan() }
        Views.button(col, "Can't find my TV?") {
            startActivity(Intent(this, HelpActivity::class.java).putExtra(HelpActivity.EXTRA_SECTION, HelpActivity.NETWORK))
        }
        Views.button(col, "TV setup: allow remote apps") {
            startActivity(Intent(this, HelpActivity::class.java).putExtra(HelpActivity.EXTRA_SECTION, HelpActivity.SETUP))
        }

        if (app.wifi.vpnActive()) Views.body(col, "A VPN is active. If nothing is found, pause it or enter the IP.", muted = true)
        startSsdp()
    }

    override fun onStop() {
        super.onStop()
        ssdp?.cancel(); scanner?.cancel()
    }

    private fun addCandidate(c: TvCandidate) {
        if (found.any { it.host == c.host || (c.serial != null && it.serial == c.serial) }) return
        found.add(c)
        listAdapter.notifyDataSetChanged()
    }


    private fun startSsdp() {
        val app = rokuApp
        ssdp?.cancel()
        val d = app.newSsdp().also { ssdp = it }
        info.text = "Searching with SSDP (about 3 seconds)…"
        progress.isIndeterminate = true
        progress.visibility = android.view.View.VISIBLE
        app.background.execute {
            val hits = try {
                d.discover(beforeSend = { app.wifi.acquireMulticast() }, afterDone = { app.wifi.releaseMulticast() })
            } catch (e: Exception) {
                app.log.add("SSDP error: ${e.javaClass.simpleName} ${e.message ?: ""}")
                emptyList()
            }
            app.log.add("SSDP replies: ${hits.size}")
            val cands = hits.mapNotNull { app.probe(it.host, it.port).second }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                cands.forEach { addCandidate(it) }
                progress.visibility = android.view.View.GONE
                info.text = if (found.isEmpty()) "Nothing answered the SSDP search. Try Scan subnet, or type the IP." else "Tap your TV."
            }
        }
    }

    private fun startScan() {
        val app = rokuApp
        val own = app.wifi.ownIpv4()
        if (own == null) { info.text = "The phone does not seem to be on Wi-Fi."; return }
        scanner?.cancel()
        val s = app.newScanner().also { scanner = it }
        progress.isIndeterminate = false
        progress.max = 253
        progress.progress = 0
        progress.visibility = android.view.View.VISIBLE
        info.text = "Scanning ${LanAddress.slash24Prefix(own.first)}1-254 on port 8060" +
            if (own.second < 24) " (your network is bigger than /24; only your own /24 is scanned)" else ""
        app.background.execute {
            s.scan(own.first, onProgress = { done, total -> runOnUiThread { progress.max = total; progress.progress = done } },
                onOpen = { host -> app.background.execute { app.probe(host).second?.let { c -> runOnUiThread { addCandidate(c) } } } })
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                progress.visibility = android.view.View.GONE
                info.text = if (found.isEmpty()) "No Roku answered on port 8060 in this subnet." else "Tap your TV."
            }
        }
    }

    private fun connectManual(text: String) {
        val app = rokuApp
        val host = text.trim()
        if (LanAddress.parseIpv4(host) == null) { info.text = "That is not an IPv4 address like 192.168.1.50."; return }
        if (!app.settings.allowAnyIp && !LanAddress.isPrivate(host)) {
            info.text = "$host is not a home-network address (10.x, 172.16-31.x, 192.168.x)."; return
        }
        info.text = "Checking $host…"
        app.background.execute {
            val (r, cand) = app.probe(host)
            runOnUiThread {
                if (cand != null) choose(cand)
                else info.text = "No Roku answered at $host. " + Ui.describe(r)
            }
        }
    }

    private fun choose(c: TvCandidate) {
        rokuApp.saveTv(c)
        Ui.toast(this, "Connected to ${c.info.displayName}")
        finish()
    }
}
