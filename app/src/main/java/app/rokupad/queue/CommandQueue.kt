package app.rokupad.queue

import app.rokupad.ecp.EcpClient
import app.rokupad.ecp.EcpResult
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * One background thread that sends every ECP POST in strict order and waits
 * for each answer before sending the next. Order matters for typing: "hi"
 * must arrive as Lit_h then Lit_i.
 *
 * While a D-pad or volume button is held, repeats can pile up faster than
 * the TV answers. When more than [coalesceDepth] commands are waiting,
 * new droppable commands are skipped. Typing is never dropped.
 */
class CommandQueue(
    private val clientProvider: () -> EcpClient?,
    private val callbackExecutor: Executor,
    private val coalesceDepth: Int = 5,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) }
) {
    class Command(
        val label: String,
        val droppable: Boolean,
        val delayAfterMs: Long = 0,
        val action: (EcpClient) -> EcpResult
    )

    interface Listener {
        fun onResult(command: Command, result: EcpResult)
    }

    @Volatile var listener: Listener? = null

    private val pending = AtomicInteger(0)
    private val dropped = AtomicInteger(0)
    private val generation = AtomicInteger(0)
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "rokupad-ecp-queue").apply { isDaemon = true }
    }

    val depth: Int get() = pending.get()
    val droppedCount: Int get() = dropped.get()

    /** Returns false when the command was dropped by coalescing. */
    fun submit(command: Command): Boolean {
        if (command.droppable && pending.get() > coalesceDepth) {
            dropped.incrementAndGet()
            return false
        }
        pending.incrementAndGet()
        val gen = generation.get()
        worker.execute {
            try {
                if (gen != generation.get()) return@execute // cleared while waiting
                val client = clientProvider()
                val result = if (client == null) {
                    EcpResult.Unreachable(EcpResult.Kind.OTHER, "No TV selected")
                } else {
                    command.action(client)
                }
                val l = listener
                if (l != null) callbackExecutor.execute { l.onResult(command, result) }
                if (command.delayAfterMs > 0) sleeper(command.delayAfterMs)
            } finally {
                pending.decrementAndGet()
            }
        }
        return true
    }

    fun submitAll(commands: List<Command>) { for (c in commands) submit(c) }

    /** Drops everything still waiting (in-flight request finishes). */
    fun clearPending() { generation.incrementAndGet() }

    fun shutdown() {
        worker.shutdown()
        worker.awaitTermination(2, TimeUnit.SECONDS)
    }
}
