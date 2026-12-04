package app.rokupad.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last [capacity] request lines for the Diagnostics screen, so a
 * QA report can include the real status codes and bodies the TV sent.
 *
 * Typed text can contain passwords, so the character after "Lit_" is hidden
 * unless verbose logging is switched on in Settings.
 */
class RingLog(private val capacity: Int = 300) {
    @Volatile var verbose: Boolean = false
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun add(line: String) {
        val stamped = synchronized(fmt) { fmt.format(Date()) } + "  " + redact(line)
        synchronized(lines) {
            lines.addLast(stamped)
            while (lines.size > capacity) lines.removeFirst()
        }
    }

    fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

    fun clear() = synchronized(lines) { lines.clear() }

    fun redact(line: String): String = if (verbose) line else LIT.replace(line, "Lit_•")

    companion object {
        private val LIT = Regex("Lit_[^\\s/]+")
    }
}
