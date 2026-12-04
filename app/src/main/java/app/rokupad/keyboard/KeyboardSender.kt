package app.rokupad.keyboard

import app.rokupad.ecp.RokuKey
import app.rokupad.queue.CommandQueue

/**
 * Turns KeyActions into queued ECP commands: one Lit_ request per code
 * point, Backspace and Enter as normal keys. Nothing here is droppable.
 */
class KeyboardSender(private val queue: CommandQueue, private val delayMs: () -> Long) {

    fun send(actions: List<KeyAction>) {
        queue.submitAll(toCommands(actions, delayMs()))
    }

    fun clearField(count: Int) = send(listOf(KeyAction.Backspace(count)))

    companion object {
        /** Pure so the order can be unit-tested. Labels are what the Diagnostics log shows. */
        fun toCommands(actions: List<KeyAction>, delay: Long): List<CommandQueue.Command> {
            val out = ArrayList<CommandQueue.Command>()
            for (a in actions) when (a) {
                is KeyAction.Type -> for (enc in LitEncoder.encodeEach(a.text)) {
                    out.add(CommandQueue.Command("Lit_$enc", droppable = false, delayAfterMs = delay) { it.literal(enc) })
                }
                is KeyAction.Backspace -> repeat(a.count) {
                    out.add(CommandQueue.Command("Backspace", droppable = false, delayAfterMs = delay) { it.keypress(RokuKey.BACKSPACE) })
                }
                KeyAction.Enter -> out.add(CommandQueue.Command("Enter", droppable = false, delayAfterMs = delay) { it.keypress(RokuKey.ENTER) })
            }
            return out
        }
    }
}
