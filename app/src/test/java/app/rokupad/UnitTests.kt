package app.rokupad

import app.rokupad.discovery.SsdpResponseParser
import app.rokupad.discovery.SubnetScanner
import app.rokupad.discovery.TvCandidate
import app.rokupad.discovery.TvIdentityResolver
import app.rokupad.ecp.ControlBlockedDetector
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.EcpXml
import app.rokupad.ecp.LanAddress
import app.rokupad.ecp.PowerLogic
import app.rokupad.ecp.RokuKey
import app.rokupad.keyboard.KeyAction
import app.rokupad.keyboard.KeyboardSender
import app.rokupad.keyboard.LitEncoder
import app.rokupad.keyboard.TextDiff
import app.rokupad.queue.CommandQueue
import app.rokupad.util.RingLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class LitEncoderTest {
    @Test fun lettersAndDigitsPassThrough() = assertEquals(listOf("a", "Z", "0", "9"), LitEncoder.encodeEach("aZ09"))
    @Test fun unreservedPunctuationPassThrough() = assertEquals(listOf("-", ".", "_", "~"), LitEncoder.encodeEach("-._~"))
    @Test fun spaceIsPercent20NeverPlus() = assertEquals(listOf("%20"), LitEncoder.encodeEach(" "))
    @Test fun plusIsEncoded() = assertEquals(listOf("%2B"), LitEncoder.encodeEach("+"))
    @Test fun starIsEncodedUnlikeUrlEncoder() = assertEquals(listOf("%2A"), LitEncoder.encodeEach("*"))
    @Test fun atSign() = assertEquals(listOf("%40"), LitEncoder.encodeEach("@"))
    @Test fun slashAndPercentAndQuestion() = assertEquals(listOf("%2F", "%25", "%3F", "%23", "%26"), LitEncoder.encodeEach("/%?#&"))
    @Test fun euroMatchesRokuDocExample() = assertEquals(listOf("%E2%82%AC"), LitEncoder.encodeEach("€"))
    @Test fun accentedLetter() = assertEquals(listOf("%C3%A9"), LitEncoder.encodeEach("é"))
    @Test fun emojiSurrogatePairIsOneCodePoint() {
        val out = LitEncoder.encodeEach("a😀b")
        assertEquals(listOf("a", "%F0%9F%98%80", "b"), out)
    }
    @Test fun emptyString() = assertEquals(emptyList<String>(), LitEncoder.encodeEach(""))
    @Test fun differsFromUrlEncoderOnSpaceAndStar() {
        assertEquals("+", java.net.URLEncoder.encode(" ", "UTF-8")) // the trap this encoder avoids
        assertEquals("%20%2A", LitEncoder.percentEncode(" *"))
    }
}

class TextDiffTest {
    @Test fun appendTypesNewChars() = assertEquals(listOf(KeyAction.Type("lo")), TextDiff.diff("hel", "hello"))
    @Test fun deleteSendsBackspaces() = assertEquals(listOf(KeyAction.Backspace(2)), TextDiff.diff("hello", "hel"))
    @Test fun noChangeNoActions() = assertEquals(emptyList<KeyAction>(), TextDiff.diff("same", "same"))
    @Test fun replaceTail() = assertEquals(listOf(KeyAction.Backspace(2), KeyAction.Type("p")), TextDiff.diff("cat", "cp"))
    @Test fun middleEditRetypesFromChangePoint() {
        // "hello" -> "hallo": TV cursor is at the end, so delete "ello" and type "allo"
        assertEquals(listOf(KeyAction.Backspace(4), KeyAction.Type("allo")), TextDiff.diff("hello", "hallo"))
        assertTrue(TextDiff.isMiddleEdit("hello", "hallo"))
        assertFalse(TextDiff.isMiddleEdit("hel", "hello"))
    }
    @Test fun autocorrectWordReplacement() =
        assertEquals(listOf(KeyAction.Backspace(2), KeyAction.Type("he ")), TextDiff.diff("teh", "the ")) // keeps the shared "t"
    @Test fun multiCharPaste() = assertEquals(listOf(KeyAction.Type("pasted text")), TextDiff.diff("", "pasted text"))
    @Test fun clearAll() = assertEquals(listOf(KeyAction.Backspace(5)), TextDiff.diff("hello", ""))
    @Test fun newlineBecomesEnterAndTabDropped() =
        assertEquals(listOf(KeyAction.Type("ab"), KeyAction.Enter, KeyAction.Type("c")), TextDiff.typeActions("a\tb\nc"))
    @Test fun emojiDeletedCountsAsOneBackspace() =
        assertEquals(listOf(KeyAction.Backspace(1)), TextDiff.diff("a😀", "a"))
    @Test fun neverSplitsSurrogatePair() {
        // two different emoji sharing the same high surrogate
        val a = "x😀"; val b = "x😁"
        assertEquals(listOf(KeyAction.Backspace(1), KeyAction.Type("😁")), TextDiff.diff(a, b))
    }
}

class SsdpResponseParserTest {
    private val reply = "HTTP/1.1 200 OK\r\nCache-Control: max-age=3600\r\nST: roku:ecp\r\nLOCATION: http://192.168.1.50:8060/\r\nUSN: uuid:roku:ecp:X00000123456\r\nServer: Roku/9.3.0 UPnP/1.0 Roku/9.3.0\r\n\r\n"

    @Test fun parsesLocationHostPortSerial() {
        val h = SsdpResponseParser.parse(reply)!!
        assertEquals("http://192.168.1.50:8060/", h.location)
        assertEquals("192.168.1.50", h.host)
        assertEquals(8060, h.port)
        assertEquals("X00000123456", h.serial)
    }
    @Test fun headersAreCaseInsensitive() {
        val h = SsdpResponseParser.parse("HTTP/1.1 200 OK\nst: ROKU:ECP\nlocation: http://10.0.0.7:8060\nusn: uuid:roku:ecp:ABC\n\n")!!
        assertEquals("10.0.0.7", h.host); assertEquals("ABC", h.serial)
    }
    @Test fun missingLocationIsRejected() = assertNull(SsdpResponseParser.parse("HTTP/1.1 200 OK\r\nST: roku:ecp\r\n\r\n"))
    @Test fun nonRokuIsRejected() = assertNull(SsdpResponseParser.parse("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\nLOCATION: http://192.168.1.1:1900/x.xml\r\n\r\n"))
    @Test fun junkIsRejected() { assertNull(SsdpResponseParser.parse("garbage")); assertNull(SsdpResponseParser.parse("")) }
    @Test fun notifyAccepted() = assertNotNull(SsdpResponseParser.parse("NOTIFY * HTTP/1.1\r\nNT: roku:ecp\r\nLocation: http://192.168.1.9:8060/\r\nUSN: uuid:roku:ecp:Z1\r\n\r\n"))
    @Test fun missingUsnGivesNullSerial() = assertNull(SsdpResponseParser.parse("HTTP/1.1 200 OK\r\nST: roku:ecp\r\nLOCATION: http://192.168.1.50:8060/\r\n\r\n")!!.serial)
    @Test fun searchMessageHasRequiredHeaders() {
        val m = SsdpResponseParser.searchMessage("239.255.255.250", 1900)
        assertTrue(m.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(m.contains("HOST: 239.255.255.250:1900\r\n")); assertTrue(m.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(m.contains("ST: roku:ecp\r\n")); assertTrue(m.contains("MX: 2\r\n")); assertTrue(m.endsWith("\r\n\r\n"))
    }
}

object Fixtures {
    fun dir(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            val f = File(d, "tools/mock-ecp/fixtures")
            if (f.isDirectory) return f
            d = d.parentFile
        }
        error("tools/mock-ecp/fixtures not found above ${System.getProperty("user.dir")}")
    }
    fun bytes(name: String) = File(dir(), name).readBytes()
}

class EcpXmlTest {
    @Test fun deviceInfoFixture() {
        val d = EcpXml.parseDeviceInfo(Fixtures.bytes("device-info.xml"))!!
        assertEquals("X00000ROKUPAD", d.serialNumber); assertEquals("Sharp", d.vendorName)
        assertEquals("LC-43LBU591U", d.modelName); assertEquals("PowerOn", d.powerMode)
        assertTrue(d.isTv); assertEquals(true, d.isPoweredOn); assertEquals("Living Room TV", d.displayName)
        assertEquals(true, d.supportsPrivateListening)
    }
    @Test fun deviceInfoMissingAndExtraFields() {
        val d = EcpXml.parseDeviceInfo("<device-info><serial-number>S1</serial-number><brand-new-field>x</brand-new-field></device-info>".toByteArray())!!
        assertEquals("S1", d.serialNumber); assertNull(d.modelName); assertNull(d.powerMode); assertNull(d.isPoweredOn)
        assertFalse(d.isTv); assertEquals("x", d.raw["brand-new-field"]); assertEquals("S1", d.displayName)
    }
    @Test fun deviceInfoGarbage() {
        assertNull(EcpXml.parseDeviceInfo(ByteArray(0)))
        assertNull(EcpXml.parseDeviceInfo("not xml".toByteArray()))
        assertNull(EcpXml.parseDeviceInfo("<apps/>".toByteArray()))
    }
    @Test fun doctypeIsRefused() {
        val evil = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><device-info><serial-number>&e;</serial-number></device-info>"
        val d = EcpXml.parseDeviceInfo(evil.toByteArray())
        assertTrue(d == null || d.serialNumber.isNullOrEmpty() || !d.serialNumber!!.contains("root"))
    }
    @Test fun appsFixtureWithEscapedName() {
        val apps = EcpXml.parseApps(Fixtures.bytes("apps.xml"))!!
        assertEquals(6, apps.size)
        assertEquals("12", apps[2].id); assertEquals("Netflix", apps[2].name); assertEquals("appl", apps[2].type)
        assertEquals("Plex - Free Movies & TV", apps[5].name)
    }
    @Test fun emptyAppsAndWrongRoot() {
        assertEquals(0, EcpXml.parseApps("<apps></apps>".toByteArray())!!.size)
        assertNull(EcpXml.parseApps("<html>404</html>".toByteArray()))
        assertNull(EcpXml.parseApps(ByteArray(0)))
    }
    @Test fun activeAppHomeScreen() {
        val a = EcpXml.parseActiveApp(Fixtures.bytes("active-app.xml"))!!
        assertNull(a.id); assertEquals("Roku", a.name)
    }
    @Test fun activeAppWithIdAndScreensaver() {
        val a = EcpXml.parseActiveApp("<active-app><app id=\"12\" type=\"appl\" version=\"1\">Netflix</app><screensaver id=\"55545\">Default</screensaver></active-app>".toByteArray())!!
        assertEquals("12", a.id); assertEquals("Netflix", a.name); assertEquals("Default", a.screensaver)
    }
}

class ControlBlockedDetectorTest {
    @Test fun forbiddenOnKeypress() = assertTrue(ControlBlockedDetector.isBlocked("keypress/Home", 403, ""))
    @Test fun unauthorizedOnKeypress() = assertTrue(ControlBlockedDetector.isBlocked("keypress/Home", 401, ""))
    @Test fun limitedModeBody() = assertTrue(ControlBlockedDetector.isBlocked("launch/12", 400, "ECP command not allowed in Limited mode"))
    @Test fun notAllowedBodyCaseInsensitive() = assertTrue(ControlBlockedDetector.isBlocked("keypress/Up", 500, "Command NOT ALLOWED"))
    @Test fun successIsNeverBlocked() = assertFalse(ControlBlockedDetector.isBlocked("keypress/Home", 200, "not allowed"))
    @Test fun forbiddenOnUngatedQueryIsNotBlocked() = assertFalse(ControlBlockedDetector.isBlocked("query/apps", 403, ""))
    @Test fun iconIsGated() = assertTrue(ControlBlockedDetector.isBlocked("query/icon/12", 403, ""))
    @Test fun plain404NotBlocked() = assertFalse(ControlBlockedDetector.isBlocked("keypress/Foo", 404, ""))
    @Test fun thirdRule() {
        assertTrue(ControlBlockedDetector.blockedAfterGoodDeviceInfo(true, 500))
        assertFalse(ControlBlockedDetector.blockedAfterGoodDeviceInfo(false, 500))
        assertFalse(ControlBlockedDetector.blockedAfterGoodDeviceInfo(true, 404))
    }
}

class RokuKeyTest {
    @Test fun documentedSpellings() {
        val documented = listOf("Home", "Rev", "Fwd", "Play", "Select", "Left", "Right", "Down", "Up", "Back", "InstantReplay",
            "Info", "Backspace", "Search", "Enter", "FindRemote", "VolumeUp", "VolumeDown", "VolumeMute", "PowerOff",
            "ChannelUp", "ChannelDown", "InputTuner", "InputHDMI1", "InputHDMI2", "InputHDMI3", "InputHDMI4", "InputAV1")
        for (n in documented) assertEquals(n, RokuKey.Source.DOCUMENTED, RokuKey.fromEcpName(n)?.source)
    }
    @Test fun libraryOnlyKeysAreTagged() {
        for (n in listOf("Power", "PowerOn", "Sleep")) assertEquals(n, RokuKey.Source.LIBRARY_ONLY, RokuKey.fromEcpName(n)?.source)
    }
    @Test fun matchesRokuecpKeyTable() {
        // values of VALID_REMOTE_KEYS in rokuecp const.py (MIT), copied as data for this check
        val rokuecp = setOf("Home", "Rev", "Fwd", "Play", "Select", "Left", "Right", "Down", "Up", "Back", "InstantReplay", "Info",
            "Backspace", "Search", "Enter", "FindRemote", "VolumeDown", "VolumeUp", "VolumeMute", "Sleep", "ChannelUp", "ChannelDown",
            "InputTuner", "InputHDMI1", "InputHDMI2", "InputHDMI3", "InputHDMI4", "InputAV1", "Power", "PowerOff", "PowerOn")
        assertEquals(rokuecp, RokuKey.values().map { it.ecpName }.toSet())
    }
    @Test fun pathsAreKeypress() = assertEquals("keypress/VolumeUp", RokuKey.VOLUME_UP.path)
}

class LanAddressTest {
    @Test fun privateRanges() {
        for (ip in listOf("10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.1.50", "169.254.3.4")) assertTrue(ip, LanAddress.isPrivate(ip))
        for (ip in listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "192.169.0.1", "127.0.0.1", "1.2.3", "a.b.c.d", "256.1.1.1", "")) assertFalse(ip, LanAddress.isPrivate(ip))
        assertTrue(LanAddress.isPrivate("127.0.0.1", allowLoopback = true))
    }
    @Test fun subnet() {
        assertTrue(LanAddress.sameSlash24("192.168.1.5", "192.168.1.200"))
        assertFalse(LanAddress.sameSlash24("192.168.1.5", "192.168.2.5"))
        assertEquals("192.168.1.", LanAddress.slash24Prefix("192.168.1.77"))
    }
    @Test fun location() {
        assertEquals("192.168.1.50", LanAddress.hostFromLocation("http://192.168.1.50:8060/"))
        assertEquals(8060, LanAddress.portFromLocation("http://192.168.1.50:8060/"))
        assertEquals(8061, LanAddress.portFromLocation("http://192.168.1.50:8061"))
        assertEquals(8060, LanAddress.portFromLocation("http://192.168.1.50/"))
        assertNull(LanAddress.hostFromLocation("nonsense"))
    }
}

class PowerLogicTest {
    @Test fun onSendsPowerOff() = assertEquals(RokuKey.POWER_OFF, PowerLogic.primaryKey("PowerOn", false))
    @Test fun standbySendsPowerOn() {
        assertEquals(RokuKey.POWER_ON, PowerLogic.primaryKey("Ready", false))
        assertEquals(RokuKey.POWER_ON, PowerLogic.primaryKey("DisplayOff", false))
        assertEquals(RokuKey.POWER_ON, PowerLogic.primaryKey(null, false))
    }
    @Test fun alternateIsTheOther() {
        assertEquals(RokuKey.POWER_ON, PowerLogic.alternateKey("PowerOn", false))
        assertEquals(RokuKey.POWER_OFF, PowerLogic.alternateKey("Ready", false))
    }
    @Test fun toggleMode() = assertEquals(RokuKey.POWER, PowerLogic.primaryKey("PowerOn", true))
}

class QueueAndSenderTest {
    private val direct = Executor { it.run() }
    // A client whose transport is never used: the test commands do not call it.
    private val fakeClient = app.rokupad.ecp.EcpClient("192.168.0.2", 8060,
        app.rokupad.ecp.HttpUrlConnectionTransport { error("no network in unit tests") })

    @Test fun keyboardCommandsInOrder() {
        val cmds = KeyboardSender.toCommands(listOf(KeyAction.Backspace(2), KeyAction.Type("hi +"), KeyAction.Enter), 0)
        assertEquals(listOf("Backspace", "Backspace", "Lit_h", "Lit_i", "Lit_%20", "Lit_%2B", "Enter"), cmds.map { it.label })
        assertTrue(cmds.none { it.droppable })
    }

    @Test fun queueRunsStrictlyInOrderAndNeverDropsTyping() {
        val seen = Collections.synchronizedList(ArrayList<String>())
        val q = CommandQueue({ fakeClient }, direct)
        val done = CountDownLatch(50)
        q.listener = object : CommandQueue.Listener {
            override fun onResult(command: CommandQueue.Command, result: EcpResult) { seen.add(command.label); done.countDown() }
        }
        for (i in 0 until 50) q.submit(CommandQueue.Command("c$i", droppable = false) { EcpResult.Success(200, ByteArray(0)) })
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals((0 until 50).map { "c$it" }, seen)
        q.shutdown()
    }

    @Test fun repeatsAreCoalescedWhenBacklogged() {
        val gate = CountDownLatch(1)
        val q = CommandQueue({ fakeClient }, direct, coalesceDepth = 5)
        val started = CountDownLatch(1)
        // first command blocks the worker so the backlog builds up
        q.submit(CommandQueue.Command("block", false) { started.countDown(); gate.await(); EcpResult.Success(200, ByteArray(0)) })
        assertTrue(started.await(2, TimeUnit.SECONDS))
        var accepted = 0
        for (i in 0 until 20) if (q.submit(CommandQueue.Command("Up", droppable = true) { EcpResult.Success(200, ByteArray(0)) })) accepted++
        val typingAccepted = q.submit(CommandQueue.Command("Lit_a", droppable = false) { EcpResult.Success(200, ByteArray(0)) })
        gate.countDown()
        assertEquals(5, accepted) // pending 1 (in flight) + 5 waiting, then repeats are skipped
        assertTrue(typingAccepted)
        assertTrue(q.droppedCount >= 14)
        q.shutdown()
    }

    @Test fun noClientGivesUnreachable() {
        val q = CommandQueue({ null }, direct)
        val latch = CountDownLatch(1)
        var r: EcpResult? = null
        q.listener = object : CommandQueue.Listener { override fun onResult(command: CommandQueue.Command, result: EcpResult) { r = result; latch.countDown() } }
        q.submit(CommandQueue.Command("Home", false) { error("must not run") })
        assertTrue(latch.await(2, TimeUnit.SECONDS))
        assertTrue(r is EcpResult.Unreachable)
        q.shutdown()
    }
}

class MiscTest {
    @Test fun ringLogRedactsTypedText() {
        val log = RingLog(10)
        log.add("POST /keypress/Lit_p -> 200")
        assertTrue(log.snapshot().last().endsWith("POST /keypress/Lit_• -> 200"))
        log.verbose = true
        log.add("POST /keypress/Lit_%40 -> 200")
        assertTrue(log.snapshot().last().contains("Lit_%40"))
    }
    @Test fun ringLogCapacity() {
        val log = RingLog(3); for (i in 0 until 10) log.add("line $i")
        assertEquals(3, log.snapshot().size); assertTrue(log.snapshot().last().endsWith("line 9"))
    }
    @Test fun subnetScannerFindsOpenHostsInOrder() {
        val open = setOf("192.168.1.77", "192.168.1.5")
        val s = SubnetScanner(workers = 8) { ip, _, _ -> ip in open }
        var last = 0
        val hits = s.scan("192.168.1.23", onProgress = { d, _ -> last = maxOf(last, d) })
        assertEquals(listOf("192.168.1.5", "192.168.1.77"), hits)
        assertEquals(253, last) // 254 minus the phone itself
    }
    @Test fun identityBySerial() {
        val d1 = EcpXml.parseDeviceInfo("<device-info><serial-number>AAA</serial-number></device-info>".toByteArray())!!
        val d2 = EcpXml.parseDeviceInfo("<device-info><serial-number>BBB</serial-number></device-info>".toByteArray())!!
        val c = listOf(TvCandidate("192.168.1.2", 8060, d1), TvCandidate("192.168.1.3", 8060, d2))
        assertEquals("192.168.1.3", TvIdentityResolver.match("bbb", c)?.host)
        assertNull(TvIdentityResolver.match("CCC", c))
        assertTrue(TvIdentityResolver.isDifferentTv("AAA", d2))
        assertFalse(TvIdentityResolver.isDifferentTv("AAA", d1))
    }
}
