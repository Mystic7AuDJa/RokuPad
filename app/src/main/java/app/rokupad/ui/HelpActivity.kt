package app.rokupad.ui

import android.app.Activity
import android.os.Bundle
import app.rokupad.R

/** TV setup steps and the "Can't find my TV" checklist. */
class HelpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val section = intent.getStringExtra(EXTRA_SECTION) ?: SETUP
        val col = Views.page(this, if (section == NETWORK) "Can't find my TV" else "TV setup")
        if (section == NETWORK) {
            Views.body(col, getString(R.string.help_network).substringAfter("\n\n"), selectable = true)
            Views.heading(col, "Also check")
            Views.body(col, getString(R.string.help_setup).substringAfter("\n\n"), selectable = true)
        } else {
            Views.body(col, getString(R.string.help_setup).substringAfter("\n\n"), selectable = true)
            Views.heading(col, "Can't find my TV")
            Views.body(col, getString(R.string.help_network).substringAfter("\n\n"), selectable = true)
        }
        Views.heading(col, "Not supported")
        Views.body(col, "Private listening (headphones through the phone) and voice search need the official Roku app. RokuPad has no cloud, accounts or analytics; it only talks to your TV over Wi-Fi.", muted = true)
    }

    companion object {
        const val EXTRA_SECTION = "section"
        const val SETUP = "setup"
        const val NETWORK = "network"
    }
}
