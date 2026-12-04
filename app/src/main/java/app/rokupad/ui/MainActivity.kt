package app.rokupad.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import app.rokupad.R
import app.rokupad.ecp.ControlCheck
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.PowerLogic
import app.rokupad.ecp.RokuKey
import app.rokupad.queue.CommandQueue

/** The remote control screen. */
class MainActivity : Activity(), CommandQueue.Listener {

    private lateinit var status: TextView
    private lateinit var hint: TextView
    private lateinit var blocked: View
    private lateinit var blockedDetail: TextView

    /** Last power-mode read from device-info ("PowerOn", "DisplayOff", "Ready", ...). */
    @Volatile private var powerMode: String? = null
    private var rediscovering = false
    private var lastFailureAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        Ui.applySystemBarInsets(findViewById(R.id.root))
        status = findViewById(R.id.tvStatus)
        hint = findViewById(R.id.tvHint)
        blocked = findViewById(R.id.blockedOverlay)
        blockedDetail = findViewById(R.id.blockedDetail)

        bindKey(R.id.kHome, RokuKey.HOME)
        bindKey(R.id.kBack, RokuKey.BACK)
        bindKey(R.id.kUp, RokuKey.UP, repeat = true)
        bindKey(R.id.kDown, RokuKey.DOWN, repeat = true)
        bindKey(R.id.kLeft, RokuKey.LEFT, repeat = true)
        bindKey(R.id.kRight, RokuKey.RIGHT, repeat = true)
        bindKey(R.id.kOk, RokuKey.SELECT)
        bindKey(R.id.kReplay, RokuKey.INSTANT_REPLAY)
        bindKey(R.id.kInfo, RokuKey.INFO)
        bindKey(R.id.kRev, RokuKey.REV)
        bindKey(R.id.kPlay, RokuKey.PLAY)
        bindKey(R.id.kFwd, RokuKey.FWD)
        bindKey(R.id.kVolUp, RokuKey.VOLUME_UP, repeat = true)
        bindKey(R.id.kVolDown, RokuKey.VOLUME_DOWN, repeat = true)
        bindKey(R.id.kMute, RokuKey.VOLUME_MUTE)
        bindKey(R.id.kChUp, RokuKey.CHANNEL_UP)
        bindKey(R.id.kChDown, RokuKey.CHANNEL_DOWN)

        val power = findViewById<Button>(R.id.kPower)
        power.setOnClickListener { v -> haptic(v); sendPower(primary = true) }
        power.setOnLongClickListener { v -> haptic(v); sendPower(primary = false); true }

        findViewById<Button>(R.id.kInput).setOnClickListener { showInputs() }
        findViewById<Button>(R.id.kKeyboard).setOnClickListener { startActivity(Intent(this, KeyboardActivity::class.java)) }
        findViewById<Button>(R.id.kApps).setOnClickListener { startActivity(Intent(this, AppsActivity::class.java)) }
        findViewById<Button>(R.id.kSettings).setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        findViewById<Button>(R.id.btnTv).setOnClickListener { startActivity(Intent(this, ConnectActivity::class.java)) }
        status.setOnClickListener { showStatusDetails() }
        hint.setOnClickListener { startActivity(Intent(this, HelpActivity::class.java).putExtra(HelpActivity.EXTRA_SECTION, HelpActivity.NETWORK)) }

        findViewById<Button>(R.id.blockedRetry).setOnClickListener { blocked.visibility = View.GONE; refreshDeviceInfo(checkControl = true) }
        findViewById<Button>(R.id.blockedDiag).setOnClickListener { startActivity(Intent(this, DiagnosticsActivity::class.java)) }
        findViewById<Button>(R.id.blockedClose).setOnClickListener { blocked.visibility = View.GONE }
    }

    override fun onResume() {
        super.onResume()
        val app = rokuApp
        app.queue.listener = this
        Ui.keepScreenOn(this, app.settings.keepScreenOn)
        if (app.settings.tvHost == null) {
            status.text = "No TV selected"
            startActivity(Intent(this, ConnectActivity::class.java))
        } else {
            status.text = app.settings.tvName ?: app.settings.tvHost
            refreshDeviceInfo(checkControl = false)
        }
    }

    override fun onPause() {
        super.onPause()
        if (rokuApp.queue.listener === this) rokuApp.queue.listener = null
    }

    private fun haptic(v: View) = Ui.tap(v, rokuApp.settings.haptics)

    /** Normal keys send one keypress; D-pad and volume keep sending while held. */
    private fun bindKey(id: Int, key: RokuKey, repeat: Boolean = false) {
        val b = findViewById<Button>(id)
        if (!repeat) {
            b.setOnClickListener { v -> haptic(v); send(key) }
            return
        }
        val repeater = object : Runnable {
            override fun run() {
                send(key, droppable = true)
                rokuApp.mainHandler.postDelayed(this, REPEAT_MS)
            }
        }
        // A finger press sends on touch-down and repeats while held. Any other
        // click (TalkBack, Switch Access, Voice Access, a keyboard) arrives as a
        // plain click and sends once. touchSent stops the click that follows our
        // own touch from sending a second time.
        var touchSent = false
        b.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    haptic(v)
                    touchSent = true
                    send(key)
                    rokuApp.mainHandler.postDelayed(repeater, FIRST_REPEAT_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    rokuApp.mainHandler.removeCallbacks(repeater)
                    if (ev.actionMasked == MotionEvent.ACTION_UP) v.performClick() else touchSent = false
                }
            }
            true
        }
        b.setOnClickListener { v ->
            if (touchSent) touchSent = false else { haptic(v); send(key) }
        }
    }

    private fun send(key: RokuKey, droppable: Boolean = false) {
        rokuApp.queue.submit(CommandQueue.Command(key.ecpName, droppable = droppable) { it.keypress(key) })
    }

    private fun sendPower(primary: Boolean) {
        val toggle = rokuApp.settings.powerToggle
        val key = if (primary) PowerLogic.primaryKey(powerMode, toggle) else PowerLogic.alternateKey(powerMode, toggle)
        Ui.toast(this, "Sending ${key.ecpName}")
        rokuApp.queue.submit(CommandQueue.Command(key.ecpName, droppable = false) { it.keypress(key) })
        // Read power-mode again a little later so the next press does the right thing.
        rokuApp.mainHandler.postDelayed({ refreshDeviceInfo(checkControl = false) }, 4000)
    }

    override fun onResult(command: CommandQueue.Command, result: EcpResult) {
        when (result) {
            is EcpResult.Success -> {
                if (hint.visibility == View.VISIBLE) hint.visibility = View.GONE
                if (command.label == "PowerOn") hint.visibility = View.GONE
            }
            is EcpResult.ControlBlocked -> showBlocked(result)
            is EcpResult.Unreachable -> {
                val msg = Ui.describe(result) + if (command.label == "PowerOn")
                    " If the TV is in standby, it may need Fast TV Start switched on, or the physical remote." else ""
                showHint(msg)
                maybeRediscover()
            }
            is EcpResult.HttpError -> showHint("${command.label}: " + Ui.describe(result) +
                if (result.status == 404 && command.label.startsWith("Power")) " This TV may not support that power key." else "")
        }
    }

    private fun showHint(msg: String) {
        hint.text = msg + "  Tap for help."
        hint.visibility = View.VISIBLE
    }

    private fun showBlocked(r: EcpResult.ControlBlocked) {
        blockedDetail.text = "Details for QA: HTTP ${r.status}" + if (r.bodySnippet.isNotEmpty()) ", body: ${r.bodySnippet}" else ", empty body"
        blocked.visibility = View.VISIBLE
    }

    /** Re-reads device-info: name, power-mode, and optionally re-tests control access with a harmless key. */
    private fun refreshDeviceInfo(checkControl: Boolean) {
        val app = rokuApp
        val client = app.currentClient() ?: return
        app.background.execute {
            val (r, info) = client.deviceInfo()
            app.mainHandler.post {
                if (isFinishing) return@post
                if (info != null) {
                    powerMode = info.powerMode
                    if (app.settings.tvSerial != null && info.serialNumber != null &&
                        !info.serialNumber.equals(app.settings.tvSerial, ignoreCase = true)) {
                        askSwitchTv(info.displayName, info.serialNumber)
                    }
                    val mode = when {
                        info.powerMode == null -> ""
                        info.isPoweredOn == true -> ""
                        else -> " (standby)"
                    }
                    status.text = (app.settings.tvName ?: info.displayName) + mode
                    if (app.phoneAndTvOnDifferentSubnets()) showHint("Phone and TV seem to be on different subnets. Roku usually only accepts commands from the same subnet.")
                    else if (hint.text.startsWith("TV not") || hint.text.startsWith("The TV did")) hint.visibility = View.GONE
                } else {
                    status.text = (app.settings.tvName ?: client.host) + " (not answering)"
                    showHint(Ui.describe(r))
                    maybeRediscover()
                }
            }
            if (checkControl && info != null) {
                // Check without pressing anything on the TV: app icons are behind the same
                // setting as keypresses (per the ECP docs), so fetch one icon.
                val check = ControlCheck.run(client)
                app.mainHandler.post {
                    when (check) {
                        is EcpResult.ControlBlocked -> showBlocked(check)
                        is EcpResult.Success -> Ui.toast(this, "Remote control is allowed")
                        null -> Ui.toast(this, "Could not check without pressing a key. Try a button.")
                        else -> showHint(Ui.describe(check))
                    }
                }
            }
        }
    }

    private fun askSwitchTv(name: String, serial: String) {
        AlertDialog.Builder(this)
            .setTitle("A different TV answered")
            .setMessage("The device at this address is \"$name\" (serial $serial), not the TV you saved. Use this TV from now on?")
            .setPositiveButton("Use this TV") { _, _ ->
                val app = rokuApp
                app.settings.tvSerial = serial
                app.settings.tvName = name
                status.text = name
            }
            .setNegativeButton("Find my TV") { _, _ -> startActivity(Intent(this, ConnectActivity::class.java)) }
            .show()
    }

    /** One background search by serial per failure burst (spec 8.2). */
    private fun maybeRediscover() {
        val now = System.currentTimeMillis()
        if (rediscovering || now - lastFailureAt < 15_000) return
        lastFailureAt = now
        rediscovering = true
        val app = rokuApp
        app.background.execute {
            val found = app.rediscoverSavedTv()
            app.mainHandler.post {
                rediscovering = false
                if (found != null && !isFinishing) {
                    hint.visibility = View.GONE
                    status.text = found.info.displayName
                    Ui.toast(this, "Found the TV at ${found.host}")
                }
            }
        }
    }

    private fun showInputs() {
        val hidden = rokuApp.settings.hiddenInputs
        val inputs = RokuKey.INPUTS.filter { it.ecpName !in hidden }
        val labels = inputs.map { inputLabel(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Switch input")
            .setItems(labels) { _, which -> send(inputs[which]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showStatusDetails() {
        val s = rokuApp.settings
        val msg = if (s.tvHost == null) "No TV saved yet." else
            "Name: ${s.tvName ?: "?"}\nAddress: ${s.tvHost}:${s.tvPort}\nSerial: ${s.tvSerial ?: "?"}\nPower mode: ${powerMode ?: "unknown"}\nPhone address: ${rokuApp.wifi.ownIpv4()?.first ?: "not on Wi-Fi"}"
        AlertDialog.Builder(this)
            .setTitle("TV")
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .setNeutralButton("Check control access") { _, _ -> refreshDeviceInfo(checkControl = true) }
            .show()
    }

    /** Phone volume buttons control the TV while RokuPad is open (Settings can turn this off). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (rokuApp.settings.volumeKeys && rokuApp.settings.tvHost != null) {
            val key = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> RokuKey.VOLUME_UP
                KeyEvent.KEYCODE_VOLUME_DOWN -> RokuKey.VOLUME_DOWN
                else -> null
            }
            if (key != null) {
                send(key, droppable = event.repeatCount > 0)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (rokuApp.settings.volumeKeys && rokuApp.settings.tvHost != null &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) return true
        return super.onKeyUp(keyCode, event)
    }

    companion object {
        private const val FIRST_REPEAT_MS = 400L
        private const val REPEAT_MS = 150L

        fun inputLabel(k: RokuKey): String = when (k) {
            RokuKey.INPUT_TUNER -> "Antenna TV (Tuner)"
            RokuKey.INPUT_HDMI1 -> "HDMI 1"
            RokuKey.INPUT_HDMI2 -> "HDMI 2"
            RokuKey.INPUT_HDMI3 -> "HDMI 3"
            RokuKey.INPUT_HDMI4 -> "HDMI 4"
            RokuKey.INPUT_AV1 -> "AV"
            else -> k.ecpName
        }
    }
}
