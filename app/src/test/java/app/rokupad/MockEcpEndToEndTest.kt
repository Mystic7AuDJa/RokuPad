package app.rokupad

import app.rokupad.discovery.SsdpDiscoverer
import app.rokupad.discovery.TvCandidate
import app.rokupad.discovery.TvIdentityResolver
import app.rokupad.ecp.ControlCheck
import app.rokupad.ecp.EcpClient
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.HttpUrlConnectionTransport
import app.rokupad.ecp.PowerLogic
import app.rokupad.ecp.RokuKey
import app.rokupad.keyboard.KeyboardSender
import app.rokupad.keyboard.TextDiff
import app.rokupad.queue.CommandQueue
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Runs the real ECP client, SSDP discoverer and typing pipeline against
 * tools/mock-ecp/mock_ecp.py on 127.0.0.1. Skipped when python3 is missing.
 */
class MockEcpEndToEndTest {
    private var proc: Process? = null
    private lateinit var log: File
    private var httpPort = 0
    private var ssdpPort = 0

    private fun start(vararg extra: String) {
        assumeTrue("python3 not available", pythonAvailable())
        val script = File(Fixtures.dir().parentFile, "mock_ecp.py")
        val dir = createTempDirCompat()
        log = File(dir, "requests.log")
        val ready = File(dir, "ready")
        val cmd = mutableListOf("python3", script.path, "--port", "0", "--ssdp-port", "0", "--quiet",
            "--log", log.path, "--ready-file", ready.path)
        cmd.addAll(extra)
        proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val deadline = System.currentTimeMillis() + 10_000
        while (!(ready.exists() && ready.length() > 0)) {
            check(System.currentTimeMillis() < deadline) { "mock did not start" }
            check(proc!!.isAlive) { "mock exited: " + proc!!.inputStream.bufferedReader().readText() }
            Thread.sleep(50)
        }
        val parts = ready.readText().trim().split(" ")
        httpPort = parts[0].toInt(); ssdpPort = parts.getOrNull(1)?.toInt() ?: 0
    }

    @After fun stop() { proc?.destroy(); proc?.waitFor(5, TimeUnit.SECONDS) }

    private fun client(readTimeout: Int = 3000) = EcpClient("127.0.0.1", httpPort,
        HttpUrlConnectionTransport { u: URL -> u.openConnection() }, allowLoopback = true,
        keyReadTimeoutMs = readTimeout, queryTimeoutMs = readTimeout)

    private fun requests(): List<String> = if (log.exists()) log.readLines().filter { it.isNotBlank() } else emptyList()

    @Test fun ssdpDiscoveryFindsMockAndSerialMatches() {
        start("--serial", "X0TEST42")
        val hits = SsdpDiscoverer(groupAddress = "127.0.0.1", groupPort = ssdpPort, listenMs = 800).discover()
        assertEquals(1, hits.size)
        assertEquals("127.0.0.1", hits[0].host); assertEquals(httpPort, hits[0].port); assertEquals("X0TEST42", hits[0].serial)
        val info = client().deviceInfo().second
        assertNotNull(info)
        val cand = TvCandidate(hits[0].host, hits[0].port, info!!)
        assertEquals(cand, TvIdentityResolver.match("x0test42", listOf(cand)))
    }

    @Test fun queriesParse() {
        start()
        val c = client()
        val (r, info) = c.deviceInfo()
        assertTrue(r is EcpResult.Success); assertEquals("LC-43LBU591U", info!!.modelName); assertTrue(c.lastDeviceInfoOk)
        assertEquals(6, c.apps().second!!.size)
        assertEquals("Roku", c.activeApp().second!!.name)
        assertTrue(c.icon("12") is EcpResult.Success)
        assertTrue(ControlCheck.run(c) is EcpResult.Success)
    }

    @Test fun typingArrivesInOrderAsLitRequests() {
        start()
        val c = client()
        val q = CommandQueue({ c }, Executor { it.run() })
        val actions = TextDiff.diff("", "hi @+ €") + TextDiff.diff("hi @+ €", "hi @+ ") + listOf(app.rokupad.keyboard.KeyAction.Enter)
        val cmds = KeyboardSender.toCommands(actions, 0)
        val latch = CountDownLatch(cmds.size)
        val failures = ArrayList<String>()
        q.listener = object : CommandQueue.Listener {
            override fun onResult(command: CommandQueue.Command, result: EcpResult) {
                if (result !is EcpResult.Success) synchronized(failures) { failures.add("${command.label}: $result") }
                latch.countDown()
            }
        }
        q.submitAll(cmds)
        assertTrue(latch.await(15, TimeUnit.SECONDS))
        q.shutdown()
        assertEquals(emptyList<String>(), failures)
        assertEquals(listOf("POST keypress/Lit_h", "POST keypress/Lit_i", "POST keypress/Lit_%20", "POST keypress/Lit_%40",
            "POST keypress/Lit_%2B", "POST keypress/Lit_%20", "POST keypress/Lit_%E2%82%AC", "POST keypress/Backspace",
            "POST keypress/Enter"), requests())
    }

    @Test fun limitedModeIsReportedAsControlBlocked() {
        start("--limited")
        val c = client()
        val r = c.keypress(RokuKey.HOME)
        assertTrue("got $r", r is EcpResult.ControlBlocked)
        assertTrue(c.deviceInfo().first is EcpResult.Success) // queries still work
        assertTrue(ControlCheck.run(c) is EcpResult.ControlBlocked) // silent check agrees
        assertEquals(listOf("BLOCKED keypress/Home"), requests().filter { it.startsWith("BLOCKED") || it.startsWith("POST") })
    }

    @Test fun limited401IsAlsoBlocked() {
        start("--limited-401")
        assertTrue(client().keypress(RokuKey.UP) is EcpResult.ControlBlocked)
    }

    @Test fun noAppsGives404SoTheScreenCanHide() {
        start("--no-apps")
        val (r, apps) = client().apps()
        assertTrue(r is EcpResult.HttpError && r.status == 404); assertEquals(null, apps)
    }

    @Test fun slowTvTimesOut() {
        start("--slow-ms", "1500")
        val r = client(readTimeout = 500).keypress(RokuKey.HOME)
        assertTrue("got $r", r is EcpResult.Unreachable && r.kind == EcpResult.Kind.TIMEOUT)
    }

    @Test fun droppedConnectionIsReportedAndNextKeyStillWorks() {
        start("--drop-every", "2")
        val c = client()
        assertTrue(c.keypress(RokuKey.UP) is EcpResult.Success)
        assertTrue(c.keypress(RokuKey.DOWN) is EcpResult.Unreachable)
        assertTrue(c.keypress(RokuKey.LEFT) is EcpResult.Success)
    }

    @Test fun powerFollowsDeviceInfo() {
        start("--standby")
        val c = client()
        val key = PowerLogic.primaryKey(c.deviceInfo().second?.powerMode, false)
        assertEquals(RokuKey.POWER_ON, key)
        assertTrue(c.keypress(key) is EcpResult.Success)
        assertEquals("PowerOn", c.deviceInfo().second?.powerMode)
        assertEquals(RokuKey.POWER_OFF, PowerLogic.primaryKey(c.deviceInfo().second?.powerMode, false))
    }

    @Test fun publicAddressIsRefusedWithoutSending() {
        val c = EcpClient("8.8.8.8", 8060, HttpUrlConnectionTransport { error("must not connect") })
        val r = c.keypress(RokuKey.HOME)
        assertTrue(r is EcpResult.Unreachable && r.kind == EcpResult.Kind.NOT_PRIVATE_ADDRESS)
    }

    companion object {
        fun pythonAvailable(): Boolean = try {
            ProcessBuilder("python3", "--version").redirectErrorStream(true).start().waitFor(5, TimeUnit.SECONDS)
        } catch (e: Exception) { false }

        fun createTempDirCompat(): File {
            val f = File.createTempFile("mockecp", "")
            f.delete(); f.mkdirs(); f.deleteOnExit()
            return f
        }
    }
}
