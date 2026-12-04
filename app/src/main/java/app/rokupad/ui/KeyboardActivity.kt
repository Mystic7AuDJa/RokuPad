package app.rokupad.ui

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.RokuKey
import app.rokupad.keyboard.KeyAction
import app.rokupad.keyboard.KeyboardSender
import app.rokupad.keyboard.TextDiff
import app.rokupad.queue.CommandQueue

/**
 * Type on the phone, text appears on the TV (spec 9.4).
 *
 * Live mode mirrors every change in the box as it happens. Send-line mode
 * types a whole line when you tap Send. The TV has no "is a keyboard open?"
 * query, so a text field must already be focused on the TV.
 */
class KeyboardActivity : Activity(), CommandQueue.Listener {

    private lateinit var sender: KeyboardSender
    private lateinit var live: EditText
    private lateinit var line: EditText
    private lateinit var status: TextView
    private var lastLive = ""
    private var suppress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = rokuApp
        sender = KeyboardSender(app.queue) { app.settings.keyDelayMs.toLong() }
        val col = Views.page(this, "Type on the TV")
        Views.body(col, "First open a text box on the TV (for example Home > Search). Some apps draw their own keyboard and ignore typing from phones; use the TV's on-screen keyboard there.", muted = true)

        Views.heading(col, "Live typing")
        Views.body(col, "Every letter you type is sent straight away. Deleting sends Backspace. Edits in the middle of the text are re-typed from that point.", muted = true)
        live = EditText(this)
        live.hint = "Type here"
        // TYPE_CLASS_TEXT is required for the other bits to count. No suggestions and the
        // "visible password" variation stop autocorrect from rewriting words behind our back.
        live.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        live.imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        live.isSingleLine = true
        col.addView(live)
        live.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                if (suppress) return
                if (hasComposing(s)) return // wait until the keyboard commits the word
                mirror(s.toString())
            }
        })
        live.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEND || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                flushLive(); sender.send(listOf(KeyAction.Enter)); true
            } else false
        }

        val r1 = Views.row(col)
        Views.button(r1, "⌫ Backspace") { sender.send(listOf(KeyAction.Backspace(1))) }
        Views.button(r1, "Enter", accent = true) { flushLive(); sender.send(listOf(KeyAction.Enter)) }
        val r2 = Views.row(col)
        Views.button(r2, "Clear TV field") {
            sender.clearField(app.settings.clearCount)
            resetLive()
        }
        Views.button(r2, "Reset box") { resetLive() }

        Views.heading(col, "Send a whole line")
        line = EditText(this)
        line.hint = "Type, then tap Send"
        line.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        col.addView(line)
        val clearFirst = CheckBox(this)
        clearFirst.text = "Clear the TV field first (${app.settings.clearCount} × Backspace)"
        col.addView(clearFirst)
        val enterAfter = CheckBox(this)
        enterAfter.text = "Press Enter after sending"
        enterAfter.isChecked = app.settings.enterAfterSend
        enterAfter.setOnCheckedChangeListener { _, c -> app.settings.enterAfterSend = c }
        col.addView(enterAfter)
        Views.button(col, "Send", accent = true) {
            val text = line.text.toString()
            val actions = ArrayList<KeyAction>()
            if (clearFirst.isChecked) actions.add(KeyAction.Backspace(app.settings.clearCount))
            actions.addAll(TextDiff.typeActions(text))
            if (enterAfter.isChecked) actions.add(KeyAction.Enter)
            if (actions.isNotEmpty()) sender.send(actions)
            line.setText("")
        }

        Views.heading(col, "Voice search key")
        Views.body(col, "This presses the remote's voice/search button on the TV. It does not send text.", muted = true)
        Views.button(col, "Press Search (voice)") {
            app.queue.submit(CommandQueue.Command("Search", false) { it.keypress(RokuKey.SEARCH) })
        }

        status = Views.body(col, "", muted = true)
        status.setPadding(0, Views.dp(this, 12), 0, 0)
        Views.body(col, "Typing speed is in Settings. If letters go missing or arrive out of order, raise the delay.", muted = true)
    }

    override fun onResume() {
        super.onResume()
        rokuApp.queue.listener = this
        Ui.keepScreenOn(this, rokuApp.settings.keepScreenOn)
    }

    override fun onPause() {
        super.onPause()
        if (rokuApp.queue.listener === this) rokuApp.queue.listener = null
    }

    private fun hasComposing(s: Spanned): Boolean {
        for (span in s.getSpans(0, s.length, Any::class.java)) {
            if ((s.getSpanFlags(span) and Spanned.SPAN_COMPOSING) != 0) return true
        }
        return false
    }

    private fun mirror(now: String) {
        val actions = TextDiff.diff(lastLive, now)
        if (TextDiff.isMiddleEdit(lastLive, now)) status.text = "Edits in the middle are re-typed from the change."
        lastLive = now
        if (actions.isNotEmpty()) sender.send(actions)
    }

    /** Sends anything still held in a composing span before Enter. */
    private fun flushLive() {
        val now = live.text.toString()
        if (now != lastLive) mirror(now)
    }

    private fun resetLive() {
        suppress = true
        live.setText("")
        suppress = false
        lastLive = ""
    }

    override fun onResult(command: CommandQueue.Command, result: EcpResult) {
        status.text = when (result) {
            is EcpResult.Success -> "Last sent: ${if (rokuApp.settings.verboseLog) command.label else command.label.replace(Regex("Lit_.*"), "a character")}"
            else -> "${Ui.describe(result)} (${command.label.replace(Regex("Lit_.*"), "character")})"
        }
    }
}
