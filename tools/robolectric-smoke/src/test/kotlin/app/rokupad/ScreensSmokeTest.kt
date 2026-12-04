package app.rokupad

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import app.rokupad.ui.AppsActivity
import app.rokupad.ui.ConnectActivity
import app.rokupad.ui.DiagnosticsActivity
import app.rokupad.ui.HelpActivity
import app.rokupad.ui.KeyboardActivity
import app.rokupad.ui.MainActivity
import app.rokupad.ui.SettingsActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35]) // Application comes from the manifest
class ScreensSmokeTest {
    private lateinit var proc: Process
    private lateinit var log: File
    private var port = 0

    @Before fun startMock() {
        val dir = File.createTempFile("smoke", "").also { it.delete(); it.mkdirs() }
        log = File(dir, "req.log"); val ready = File(dir, "ready")
        proc = ProcessBuilder("python3", "tools/mock-ecp/mock_ecp.py", "--port", "0", "--no-ssdp", "--quiet",
            "--log", log.path, "--ready-file", ready.path).redirectErrorStream(true).start()
        val end = System.currentTimeMillis() + 10_000
        while (!(ready.exists() && ready.length() > 0)) { check(System.currentTimeMillis() < end); Thread.sleep(50) }
        port = ready.readText().trim().split(" ")[0].toInt()
        val app = RuntimeEnvironment.getApplication() as RokuPadApp
        app.settings.allowAnyIp = true      // 127.0.0.1 is not a home-network address
        app.settings.bindToWifi = false     // no Wi-Fi network on the JVM
        app.settings.tvHost = "127.0.0.1"; app.settings.tvPort = port
        app.settings.tvSerial = "X00000ROKUPAD"; app.settings.tvName = "Living Room TV"
        app.invalidateClient()
    }

    @After fun stop() { proc.destroy(); proc.waitFor(5, TimeUnit.SECONDS) }

    private fun posts() = if (log.exists()) log.readLines().filter { it.startsWith("POST") || it.startsWith("BLOCKED") } else emptyList()

    private fun waitFor(desc: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 8000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < end) { "timed out waiting for $desc; log=${log.takeIf { it.exists() }?.readText()}" }
            Thread.sleep(50)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun all(v: View): List<View> = if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else listOf(v)
    private fun Activity.button(text: String): Button = all(window.decorView).filterIsInstance<Button>().first { it.text.toString() == text }

    @Test fun remoteScreenSendsKeysAndShowsTvName() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.findViewById<View>(R.id.kHome).performClick()
        a.findViewById<View>(R.id.kUp).performClick()
        a.findViewById<View>(R.id.kOk).performClick()
        a.findViewById<View>(R.id.kVolUp).performClick()
        waitFor("4 keys") { posts().size >= 4 }
        assertEquals(listOf("POST keypress/Home", "POST keypress/Up", "POST keypress/Select", "POST keypress/VolumeUp"), posts())
        waitFor("status shows TV") { a.findViewById<TextView>(R.id.tvStatus).text.contains("Living Room TV") }
    }

    @Test fun fingerTapOnRepeatKeySendsOnce() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val down = a.findViewById<View>(R.id.kDown)
        val t = android.os.SystemClock.uptimeMillis()
        down.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 5f, 5f, 0))
        down.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 80, android.view.MotionEvent.ACTION_UP, 5f, 5f, 0))
        waitFor("one Down") { posts().isNotEmpty() }
        Thread.sleep(700); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("POST keypress/Down"), posts())
    }

    @Test fun keyboardMirrorsTypingAsLitRequests() {
        val a = Robolectric.buildActivity(KeyboardActivity::class.java).setup().get()
        val box = all(a.window.decorView).filterIsInstance<EditText>().first()
        box.setText("hi")
        box.setText("hi!")
        box.setText("hi")
        waitFor("typing") { posts().size >= 4 }
        assertEquals(listOf("POST keypress/Lit_h", "POST keypress/Lit_i", "POST keypress/Lit_%21", "POST keypress/Backspace"), posts())
    }

    @Test fun limitedModeShowsBlockedOverlay() {
        proc.destroy(); proc.waitFor(5, TimeUnit.SECONDS)
        val dir = log.parentFile; val ready = File(dir, "ready2")
        proc = ProcessBuilder("python3", "tools/mock-ecp/mock_ecp.py", "--port", "0", "--no-ssdp", "--quiet", "--limited",
            "--log", log.path, "--ready-file", ready.path).redirectErrorStream(true).start()
        val end = System.currentTimeMillis() + 10_000
        while (!(ready.exists() && ready.length() > 0)) { check(System.currentTimeMillis() < end); Thread.sleep(50) }
        val app = RuntimeEnvironment.getApplication() as RokuPadApp
        app.settings.tvPort = ready.readText().trim().split(" ")[0].toInt(); app.invalidateClient()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.findViewById<View>(R.id.kHome).performClick()
        waitFor("overlay") { a.findViewById<View>(R.id.blockedOverlay).visibility == View.VISIBLE }
    }

    @Test fun appsScreenListsAppsAndLaunches() {
        val a = Robolectric.buildActivity(AppsActivity::class.java).setup().get()
        waitFor("apps grid") { all(a.window.decorView).any { it is TextView && it.text.toString() == "Netflix" } }
        val netflix = all(a.window.decorView).first { it is TextView && it.text.toString() == "Netflix" }
        var v: View? = netflix
        while (v != null && !v.hasOnClickListeners() && (v.parent as? View)?.let { it !is android.widget.AdapterView<*> } == true) v = v.parent as? View
        val grid = all(a.window.decorView).filterIsInstance<android.widget.GridView>().first()
        val pos = (0 until grid.adapter.count).first { grid.adapter.getItem(it).toString().contains("Netflix") || (grid.adapter.getItem(it) as? app.rokupad.ecp.RokuApp)?.name == "Netflix" }
        grid.performItemClick(grid.getChildAt(pos) ?: netflix, pos, grid.adapter.getItemId(pos))
        waitFor("launch") { posts().contains("POST launch/12") }
    }

    @Test fun otherScreensOpen() {
        for (cls in listOf(SettingsActivity::class.java, DiagnosticsActivity::class.java, HelpActivity::class.java)) {
            val a = Robolectric.buildActivity(cls).setup().get()
            assertTrue(cls.simpleName, all(a.window.decorView).size > 3)
        }
        val help = Robolectric.buildActivity(HelpActivity::class.java, Intent().putExtra(HelpActivity.EXTRA_SECTION, HelpActivity.NETWORK)).setup().get()
        assertTrue(all(help.window.decorView).any { it is TextView && it.text.toString() == "Can't find my TV" })
        val c = Robolectric.buildActivity(ConnectActivity::class.java).setup().get()
        val field = all(c.window.decorView).filterIsInstance<EditText>().first()
        field.setText("8.8.8.8")
        c.button("Connect").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("connect refuses public IP", posts().isEmpty())
    }
}
