package app.rokupad.keyboard

/**
 * Turns typed text into the part after "Lit_" in POST /keypress/Lit_<x>.
 *
 * Rule (spec 9.2): one request per Unicode code point; encode the code point
 * as UTF-8; percent-encode every byte except unreserved ASCII
 * (A-Z a-z 0-9 - . _ ~).
 *
 * This is deliberately not java.net.URLEncoder: that one is for HTML forms,
 * so it turns a space into "+" and leaves "*" alone. Roku's documented
 * example is Lit_%E2%82%AC for the euro sign, which this matches.
 */
object LitEncoder {
    private const val HEX = "0123456789ABCDEF"

    private fun isUnreserved(b: Int): Boolean =
        (b in 'A'.code..'Z'.code) || (b in 'a'.code..'z'.code) || (b in '0'.code..'9'.code) ||
            b == '-'.code || b == '.'.code || b == '_'.code || b == '~'.code

    /** Percent-encodes a whole string (used for path segments such as app ids). */
    fun percentEncode(s: String): String {
        val sb = StringBuilder()
        for (byte in s.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            if (isUnreserved(b)) sb.append(b.toChar())
            else sb.append('%').append(HEX[b shr 4]).append(HEX[b and 0x0F])
        }
        return sb.toString()
    }

    /** Splits text into code points, so an emoji (a surrogate pair) stays one item. */
    fun codePoints(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val n = Character.charCount(cp)
            out.add(text.substring(i, i + n))
            i += n
        }
        return out
    }

    /** One encoded Lit_ value per code point. */
    fun encodeEach(text: String): List<String> = codePoints(text).map { percentEncode(it) }
}
