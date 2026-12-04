package app.rokupad.keyboard

/** What the TV must do so its text field matches the phone's text box. */
sealed class KeyAction {
    /** Type these characters (sent one Lit_ per code point). */
    data class Type(val text: String) : KeyAction()
    /** Press Backspace this many times. */
    data class Backspace(val count: Int) : KeyAction()
    /** Press Enter (used for a typed newline). */
    object Enter : KeyAction() { override fun toString() = "Enter" }
}

/**
 * Compares the old and new contents of the phone's text box and works out
 * which keys reproduce the change on the TV.
 *
 * The TV's text field only has a cursor at the end, so an edit in the middle
 * becomes "backspace to the edit point, then retype the rest". Newlines map
 * to Enter; tabs are dropped.
 */
object TextDiff {

    fun diff(old: String, new: String): List<KeyAction> {
        if (old == new) return emptyList()
        val a = clean(old)
        val b = clean(new)
        // Longest common prefix, by code point so surrogate pairs are never split.
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (i > 0 && i < a.length && Character.isLowSurrogate(a[i])) i--
        if (i > 0 && i < b.length && Character.isLowSurrogate(b[i])) i--
        val removed = a.substring(i)
        val added = b.substring(i)
        val out = ArrayList<KeyAction>()
        val removedCount = removed.codePointCount(0, removed.length)
        if (removedCount > 0) out.add(KeyAction.Backspace(removedCount))
        out.addAll(typeActions(added))
        return out
    }

    /** Actions to type [text] as-is (send-line mode). */
    fun typeActions(text: String): List<KeyAction> {
        val out = ArrayList<KeyAction>()
        val buf = StringBuilder()
        for (ch in clean(text)) {
            if (ch == '\n') {
                if (buf.isNotEmpty()) { out.add(KeyAction.Type(buf.toString())); buf.setLength(0) }
                out.add(KeyAction.Enter)
            } else buf.append(ch)
        }
        if (buf.isNotEmpty()) out.add(KeyAction.Type(buf.toString()))
        return out
    }

    /** True when the edit was not a pure append/delete at the end (UI shows a hint). */
    fun isMiddleEdit(old: String, new: String): Boolean {
        val a = clean(old); val b = clean(new)
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return i < a.length && i < b.length
    }

    private fun clean(s: String): String = s.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "")
}
