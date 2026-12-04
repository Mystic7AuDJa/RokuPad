package app.rokupad.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import app.rokupad.RokuPadApp
import app.rokupad.ecp.EcpResult

val Activity.rokuApp: RokuPadApp get() = application as RokuPadApp

object Ui {
    /**
     * targetSdk 36 forces edge-to-edge drawing on Android 15+, so the app's
     * content would slide under the status and navigation bars. This pads the
     * root view by the system-bar (and keyboard) insets, using only platform APIs.
     */
    fun applySystemBarInsets(root: View) {
        val baseL = root.paddingLeft; val baseT = root.paddingTop
        val baseR = root.paddingRight; val baseB = root.paddingBottom
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(baseL + bars.left, baseT + bars.top, baseR + bars.right, baseB + maxOf(bars.bottom, ime.bottom))
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(baseL + insets.systemWindowInsetLeft, baseT + insets.systemWindowInsetTop,
                    baseR + insets.systemWindowInsetRight, baseB + insets.systemWindowInsetBottom)
            }
            insets
        }
        root.requestApplyInsets()
    }

    fun keepScreenOn(activity: Activity, on: Boolean) {
        if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun tap(view: View, enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    fun copy(ctx: Context, label: String, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    /** One friendly sentence per failure type (spec 12.2). Never a stack trace. */
    fun describe(r: EcpResult): String = when (r) {
        is EcpResult.Success -> "OK"
        is EcpResult.ControlBlocked -> "Your TV is blocking remote apps (HTTP ${r.status})."
        is EcpResult.HttpError -> "The TV answered with HTTP ${r.status}."
        is EcpResult.Unreachable -> when (r.kind) {
            EcpResult.Kind.REFUSED -> "The TV did not accept the connection on port 8060. Check it is on, on the same Wi-Fi, and that remote control is allowed."
            EcpResult.Kind.TIMEOUT -> "TV not reachable (timed out). It may be off, in deep standby, or on another network."
            EcpResult.Kind.NO_ROUTE -> "TV not reachable (no route). Check the phone is on the same Wi-Fi as the TV."
            EcpResult.Kind.NOT_PRIVATE_ADDRESS -> "That is not a home-network address. RokuPad only talks to private addresses like 192.168.x.x."
            EcpResult.Kind.OTHER -> "TV not reachable: ${r.message}"
        }
    }
}
