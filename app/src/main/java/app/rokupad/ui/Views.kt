package app.rokupad.ui

import android.app.Activity
import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.rokupad.R

/** Tiny helpers for building the simpler screens in code instead of XML. */
object Views {
    fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    /** A scrolling column with standard padding, set as the activity content, insets handled. */
    fun page(activity: Activity, title: String): LinearLayout {
        val scroll = ScrollView(activity)
        scroll.isFillViewport = true
        val col = LinearLayout(activity)
        col.orientation = LinearLayout.VERTICAL
        val pad = dp(activity, 16)
        col.setPadding(pad, pad, pad, pad)
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        activity.setContentView(scroll)
        Ui.applySystemBarInsets(scroll)
        val t = TextView(activity)
        t.text = title
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        t.setTextColor(activity.getColor(R.color.text))
        t.setPadding(0, 0, 0, dp(activity, 8))
        t.isFocusable = true
        col.addView(t)
        return col
    }

    fun heading(parent: LinearLayout, text: String): TextView {
        val t = TextView(parent.context)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        t.setTextColor(parent.context.getColor(R.color.text))
        t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        t.setPadding(0, dp(parent.context, 16), 0, dp(parent.context, 4))
        parent.addView(t)
        return t
    }

    fun body(parent: LinearLayout, text: CharSequence, muted: Boolean = false, selectable: Boolean = false): TextView {
        val t = TextView(parent.context)
        t.text = text
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (muted) 13f else 15f)
        t.setTextColor(parent.context.getColor(if (muted) R.color.text_muted else R.color.text))
        t.setLineSpacing(dp(parent.context, 3).toFloat(), 1f)
        t.setTextIsSelectable(selectable)
        parent.addView(t)
        return t
    }

    fun button(parent: ViewGroup, text: String, accent: Boolean = false, onClick: (View) -> Unit): Button {
        val ctx = parent.context
        val b = Button(ctx, null, 0, if (accent) R.style.Key_Accent else R.style.Key)
        b.text = text
        b.isAllCaps = false
        b.setOnClickListener(onClick)
        val lp = if (parent is LinearLayout && parent.orientation == LinearLayout.HORIZONTAL)
            LinearLayout.LayoutParams(0, dp(ctx, 52), 1f)
        else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 52))
        val m = dp(ctx, 3)
        lp.setMargins(m, m, m, m)
        parent.addView(b, lp)
        return b
    }

    fun row(parent: LinearLayout): LinearLayout {
        val r = LinearLayout(parent.context)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        parent.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return r
    }
}
