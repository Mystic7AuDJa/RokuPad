package app.rokupad.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.rokupad.R
import app.rokupad.ecp.EcpResult
import app.rokupad.ecp.RokuApp
import app.rokupad.queue.CommandQueue
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * App launcher (spec 10.2). If the TV does not answer /query/apps (404,
 * empty, or blocked), the grid is replaced by a calm message, not an error.
 */
class AppsActivity : Activity() {

    private val apps = ArrayList<RokuApp>()
    private val icons = ConcurrentHashMap<String, Bitmap>()
    private val loading = ConcurrentHashMap.newKeySet<String>()
    private var activeId: String? = null
    private lateinit var grid: GridView
    private lateinit var message: TextView
    private lateinit var adapter: BaseAdapter
    private var iconsAllowed = true

    private val poll = object : Runnable {
        override fun run() {
            loadActiveApp()
            rokuApp.mainHandler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val pad = Views.dp(this, 12)
        root.setPadding(pad, pad, pad, pad)
        setContentView(root)
        Ui.applySystemBarInsets(root)

        val title = TextView(this)
        title.text = "Apps on the TV"
        title.textSize = 22f
        title.setTextColor(getColor(R.color.text))
        root.addView(title)
        message = TextView(this)
        message.setTextColor(getColor(R.color.text_muted))
        message.text = "Loading…"
        message.setPadding(0, pad, 0, pad)
        root.addView(message)

        grid = GridView(this)
        grid.numColumns = GridView.AUTO_FIT
        grid.columnWidth = Views.dp(this, 104)
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.verticalSpacing = Views.dp(this, 8)
        grid.horizontalSpacing = Views.dp(this, 8)
        adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(p: Int) = apps[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup): View = tile(apps[p], convertView as LinearLayout?)
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, v, p, _ -> launch(apps[p], v) }
        root.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        loadApps()
    }

    override fun onResume() { super.onResume(); rokuApp.mainHandler.postDelayed(poll, 10_000) }
    override fun onPause() { super.onPause(); rokuApp.mainHandler.removeCallbacks(poll) }

    private fun tile(app: RokuApp, reuse: LinearLayout?): View {
        val box = reuse ?: LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Views.dp(context, 6), Views.dp(context, 6), Views.dp(context, 6), Views.dp(context, 6))
            background = getDrawable(R.drawable.key_bg)
            addView(ImageView(context).apply { adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Views.dp(context, 64)))
            addView(TextView(context).apply { gravity = Gravity.CENTER; maxLines = 2; textSize = 13f; setTextColor(getColor(R.color.key_text)) })
        }
        val img = box.getChildAt(0) as ImageView
        val label = box.getChildAt(1) as TextView
        label.text = if (app.id == activeId) "▶ ${app.name}" else app.name
        box.contentDescription = if (app.id == activeId) "${app.name}, now playing. Tap to open." else "Open ${app.name}"
        val bmp = icons[app.id]
        if (bmp != null) { img.setImageBitmap(bmp); img.visibility = View.VISIBLE } else {
            img.setImageDrawable(null); img.visibility = if (iconsAllowed) View.INVISIBLE else View.GONE
            loadIcon(app.id)
        }
        return box
    }

    private fun loadApps() {
        val app = rokuApp
        val client = app.currentClient() ?: run { message.text = "Pick a TV first."; return }
        app.background.execute {
            val (r, list) = client.apps()
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                if (r is EcpResult.Success && !list.isNullOrEmpty()) {
                    apps.clear(); apps.addAll(list.filter { it.type == null || it.type == "appl" || it.type == "menu" || it.type == "tvin" })
                    if (apps.isEmpty()) apps.addAll(list)
                    message.text = "${apps.size} apps. Tap one to open it on the TV."
                    adapter.notifyDataSetChanged()
                    loadActiveApp()
                } else {
                    grid.visibility = View.GONE
                    message.text = when {
                        r is EcpResult.ControlBlocked -> "The TV is not sharing its app list because remote control is blocked. See Help > TV setup."
                        r is EcpResult.HttpError && r.status == 404 -> "This TV does not offer an app list to phone apps. The remote and keyboard still work."
                        r is EcpResult.Unreachable -> Ui.describe(r)
                        else -> "The TV did not return an app list. The remote and keyboard still work."
                    }
                }
            }
        }
    }

    private fun loadActiveApp() {
        val app = rokuApp
        val client = app.currentClient() ?: return
        app.background.execute {
            val (_, active) = client.activeApp()
            runOnUiThread {
                val id = active?.id
                if (id != activeId) { activeId = id; adapter.notifyDataSetChanged() }
            }
        }
    }

    private fun iconFile(id: String) = File(File(cacheDir, "icons").apply { mkdirs() }, id.filter { it.isLetterOrDigit() || it == '_' } + ".img")

    private fun loadIcon(id: String) {
        if (!iconsAllowed || !loading.add(id)) return
        val app = rokuApp
        val client = app.currentClient() ?: return
        app.background.execute {
            val f = iconFile(id)
            var bmp: Bitmap? = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
            if (bmp == null) {
                val r = client.icon(id)
                if (r is EcpResult.Success) {
                    bmp = BitmapFactory.decodeByteArray(r.body, 0, r.body.size)
                    if (bmp != null) try { f.writeBytes(r.body) } catch (_: Exception) { }
                } else if (r is EcpResult.ControlBlocked || (r is EcpResult.HttpError && r.status == 404)) {
                    iconsAllowed = false // show names only
                }
            }
            runOnUiThread {
                if (bmp != null) icons[id] = bmp
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun launch(a: RokuApp, v: View) {
        Ui.tap(v, rokuApp.settings.haptics)
        rokuApp.queue.submit(CommandQueue.Command("launch ${a.id}", false) { it.launch(a.id) })
        Ui.toast(this, "Opening ${a.name}")
        rokuApp.mainHandler.postDelayed({ loadActiveApp() }, 2500)
    }
}
