package app.rokupad.discovery

import app.rokupad.ecp.LanAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fallback when SSDP finds nothing (multicast blocked by a mesh router, for
 * example): try a TCP connect to port 8060 on every address of the phone's
 * own /24. Hosts that accept are then checked with /query/device-info by the
 * caller. Always limited to one /24 (254 addresses), on purpose.
 */
class SubnetScanner(
    private val port: Int = 8060,
    private val connectTimeoutMs: Int = 200,
    private val workers: Int = 32,
    private val connector: (String, Int, Int) -> Boolean = ::tcpOpen
) {
    private val cancelled = AtomicBoolean(false)

    fun cancel() = cancelled.set(true)

    /**
     * @param ownIp the phone's Wi-Fi IPv4 address
     * @param onProgress (done, total), called from worker threads
     * @return addresses that accepted a connection on [port], in address order
     */
    fun scan(ownIp: String, onProgress: (Int, Int) -> Unit = { _, _ -> }, onOpen: (String) -> Unit = {}): List<String> {
        cancelled.set(false)
        val prefix = LanAddress.slash24Prefix(ownIp) ?: return emptyList()
        val targets = (1..254).map { "$prefix$it" }.filter { it != ownIp }
        val open = java.util.Collections.synchronizedList(ArrayList<String>())
        val done = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(workers)
        try {
            for (ip in targets) pool.execute {
                if (!cancelled.get()) {
                    if (connector(ip, port, connectTimeoutMs)) { open.add(ip); onOpen(ip) }
                }
                onProgress(done.incrementAndGet(), targets.size)
            }
        } finally {
            pool.shutdown()
            pool.awaitTermination(60, TimeUnit.SECONDS)
        }
        return open.sortedWith(Comparator { a, b -> lastOctet(a) - lastOctet(b) })
    }

    private fun lastOctet(ip: String): Int = ip.substringAfterLast('.').toIntOrNull() ?: 0

    companion object {
        fun tcpOpen(ip: String, port: Int, timeoutMs: Int): Boolean = try {
            Socket().use { it.connect(InetSocketAddress(ip, port), timeoutMs); true }
        } catch (e: Exception) {
            false
        }
    }
}
