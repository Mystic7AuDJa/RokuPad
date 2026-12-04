package app.rokupad

import android.app.Application
import android.os.Handler
import android.os.Looper
import app.rokupad.discovery.SsdpDiscoverer
import app.rokupad.discovery.SubnetScanner
import app.rokupad.discovery.TvCandidate
import app.rokupad.discovery.TvIdentityResolver
import app.rokupad.ecp.EcpClient
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.HttpUrlConnectionTransport
import app.rokupad.ecp.LanAddress
import app.rokupad.queue.CommandQueue
import app.rokupad.settings.SettingsStore
import app.rokupad.util.RingLog
import app.rokupad.util.WifiHelper
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * App-wide state: the saved TV, the ECP client for it, the ordered command
 * queue and the diagnostics log. Activities come and go; this stays.
 */
class RokuPadApp : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var log: RingLog
        private set
    lateinit var wifi: WifiHelper
        private set
    lateinit var queue: CommandQueue
        private set

    val mainHandler = Handler(Looper.getMainLooper())
    val uiExecutor: Executor = Executor { mainHandler.post(it) }

    /** Discovery, queries and icon loads run here, never on the command queue. */
    val background: ExecutorService = Executors.newFixedThreadPool(3) { r -> Thread(r, "rokupad-bg").apply { isDaemon = true } }

    @Volatile private var client: EcpClient? = null

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        log = RingLog()
        log.verbose = settings.verboseLog
        wifi = WifiHelper(this)
        queue = CommandQueue({ currentClient() }, uiExecutor)
        log.add("RokuPad ${BuildInfo.VERSION_NAME} started")
    }

    /** Client for the saved TV, rebuilt when settings change. */
    fun currentClient(): EcpClient? {
        val host = settings.tvHost ?: return null
        val c = client
        if (c != null && c.host == host && c.port == settings.tvPort) return c
        return newClient(host, settings.tvPort).also { client = it }
    }

    fun invalidateClient() { client = null }

    fun newClient(host: String, port: Int = 8060): EcpClient {
        val transport = HttpUrlConnectionTransport { url: URL ->
            val net = if (settings.bindToWifi) wifi.lanNetwork() else null
            net?.openConnection(url) ?: url.openConnection()
        }
        return EcpClient(host, port, transport, log, allowAnyHost = settings.allowAnyIp)
    }

    fun saveTv(c: TvCandidate) {
        settings.tvHost = c.host
        settings.tvPort = c.port
        settings.tvSerial = c.info.serialNumber
        settings.tvName = c.info.displayName
        settings.tvLastSeen = System.currentTimeMillis()
        invalidateClient()
        log.add("Saved TV ${c.info.displayName} serial=${c.info.serialNumber ?: "?"} at ${c.host}:${c.port}")
    }

    /** GET device-info from a host and return it as a candidate if it is a Roku. */
    fun probe(host: String, port: Int = 8060): Pair<EcpResult, TvCandidate?> {
        val c = newClient(host, port)
        val (r, info) = c.deviceInfo()
        val cand = if (info != null && TvIdentityResolver.looksLikeRoku(info)) TvCandidate(host, port, info) else null
        return r to cand
    }

    fun newSsdp(): SsdpDiscoverer = SsdpDiscoverer(socketFactory = {
        val s = DatagramSocket(null as java.net.SocketAddress?)
        s.reuseAddress = true
        s.bind(InetSocketAddress(0))
        if (settings.bindToWifi) wifi.lanNetwork()?.let { n -> try { n.bindSocket(s) } catch (_: Exception) { } }
        s
    })

    fun newScanner(): SubnetScanner = SubnetScanner()

    /**
     * The saved TV did not answer. Look for it by serial (SSDP first), and if
     * it moved to a new IP, switch silently. Blocking; call off the main thread.
     */
    fun rediscoverSavedTv(): TvCandidate? {
        val serial = settings.tvSerial ?: return null
        log.add("Rediscovering TV serial=$serial")
        val hits = try {
            newSsdp().discover(beforeSend = { wifi.acquireMulticast() }, afterDone = { wifi.releaseMulticast() })
        } catch (e: Exception) {
            log.add("SSDP failed: ${e.javaClass.simpleName} ${e.message ?: ""}"); emptyList()
        }
        val candidates = hits.filter { it.serial == null || it.serial.equals(serial, true) }
            .mapNotNull { probe(it.host, it.port).second }
        val match = TvIdentityResolver.match(serial, candidates)
        if (match != null) {
            if (match.host != settings.tvHost) log.add("TV moved: ${settings.tvHost} -> ${match.host}")
            saveTv(match)
        } else log.add("Saved TV not found by SSDP")
        return match
    }

    fun phoneAndTvOnDifferentSubnets(): Boolean {
        val tv = settings.tvHost ?: return false
        val own = wifi.ownIpv4()?.first ?: return false
        return !LanAddress.sameSlash24(tv, own)
    }
}
