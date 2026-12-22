package com.ginger.client.host.inproc.launch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A compact, live logcat panel that floats over whatever screen is showing.
 *
 * It streams `logcat -v threadtime` for this app's own UID (the only thing an unprivileged
 * app may read). Some devices block even that; if nothing arrives within a few seconds the
 * panel says so and shows [fallback] lines (the launch log) instead of staying blank.
 *
 * Independent of the loading screen and the log screen: it needs only a Context.
 */
class MiniLogcat(
    context: Context,
    private val fallback: () -> List<String> = { emptyList() },
) : FrameLayout(context) {

    var onClose: () -> Unit = {}
    val isOpen: Boolean get() = visibility == VISIBLE

    private class Line(val time: String, val level: Char, val tag: String, val msg: String, val raw: String)

    private val main = Handler(Looper.getMainLooper())
    private val buffer = ArrayList<Line>()
    private val pending = ConcurrentLinkedQueue<Line>()
    @Volatile private var running = false
    @Volatile private var received = 0
    private var process: Process? = null
    private var paused = false
    private var follow = true
    private var expanded = false
    private var minLevel = 'I'
    private var query = ""
    private var usingFallback = false
    private var dirty = false

    private val adapter = LcAdapter()
    private val list = ListView(context)
    private val levelChips = LinkedHashMap<Char, TextView>()
    private val liveDot = View(context)
    private val liveText = label(context, "LIVE", 10f, LP.GREEN, LP.SANS_MEDIUM, 0.14f)
    private val countText = label(context, "0 lines", 11f, LP.LOW)
    private val followChip = TextView(context)
    private val notice = label(context, "", 12f, LP.LOW).apply { gravity = Gravity.CENTER; setPadding(context.dp(20), 0, context.dp(20), 0) }
    private val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private lateinit var pauseButton: ImageView
    private lateinit var expandButton: ImageView

    private val flush = object : Runnable {
        override fun run() {
            if (!running && pending.isEmpty() && !dirty) return
            drain()
            main.postDelayed(this, 250)
        }
    }

    init {
        visibility = GONE
        buildPanel()
        addView(panel, LayoutParams(context.dp(560), context.dp(340), Gravity.BOTTOM or Gravity.END).apply {
            setMargins(context.dp(14), context.dp(14), context.dp(14), context.dp(14))
        })
        styleChips()
        styleFollow()
    }

    // =========================================================== lifecycle

    fun open() {
        if (isOpen) return
        visibility = VISIBLE
        applyPanelSize()
        start()
    }

    fun close() {
        if (!isOpen) return
        stop()
        visibility = GONE
        onClose()
    }

    private fun start() {
        if (running) return
        running = true
        received = 0
        usingFallback = false
        setLive(true)
        notice.text = "Waiting for logcat…"
        notice.visibility = VISIBLE
        Thread({
            var p: Process? = null
            try {
                p = ProcessBuilder("logcat", "-v", "threadtime", "-T", "300").redirectErrorStream(true).start()
                process = p
                p.inputStream.bufferedReader().use { reader ->
                    while (running) {
                        val raw = reader.readLine() ?: break
                        parse(raw)?.let { pending.add(it); received++ }
                    }
                }
            } catch (ignored: Throwable) {
                // Handled by the "nothing arrived" check below.
            } finally {
                runCatching { p?.destroy() }
                process = null
            }
        }, "ginger-minilogcat").apply { isDaemon = true; start() }
        main.removeCallbacks(flush)
        main.post(flush)
        main.postDelayed({ if (running && received == 0) showFallback() }, 2500)
    }

    private fun stop() {
        running = false
        runCatching { process?.destroy() }
        main.removeCallbacks(flush)
        setLive(false)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun showFallback() {
        usingFallback = true
        val lines = fallback()
        buffer.clear()
        if (lines.isEmpty()) {
            notice.text = "No logcat output. This device hides logcat from apps.\nOn a computer: adb logcat -s GingerRoblox AndroidRuntime DEBUG"
        } else {
            lines.forEach { buffer.add(Line("", 'I', "launch", it, it)) }
            notice.text = ""
        }
        setLive(false, "LAUNCH LOG")
        dirty = true
        drain()
    }

    // =========================================================== data

    private fun parse(raw: String): Line? {
        if (raw.isBlank() || raw.startsWith("---")) return null
        val m = THREADTIME.matchEntire(raw) ?: return Line("", 'I', "", raw, raw)
        return Line(m.groupValues[1], m.groupValues[2][0], m.groupValues[3].trim(), m.groupValues[4], raw)
    }

    private fun drain() {
        if (!paused) {
            var n = 0
            while (n < 600) {
                val l = pending.poll() ?: break
                buffer.add(l)
                n++
            }
            if (n > 0) dirty = true
            if (buffer.size > MAX_LINES) buffer.subList(0, buffer.size - MAX_LINES).clear()
        } else if (pending.size > 5000) {
            repeat(pending.size - 5000) { pending.poll() }
        }
        if (!dirty) return
        dirty = false
        adapter.rows = visible()
        adapter.notifyDataSetChanged()
        countText.text = "${adapter.count} / ${buffer.size} lines"
        if (adapter.count > 0) notice.visibility = GONE
        else if (buffer.isNotEmpty()) { notice.text = "No lines match the filter"; notice.visibility = VISIBLE }
        if (follow && adapter.count > 0) list.setSelection(adapter.count - 1)
    }

    private fun visible(): List<Line> {
        val floor = rank(minLevel)
        val q = query.trim()
        return buffer.filter { rank(it.level) >= floor && (q.isEmpty() || it.tag.contains(q, true) || it.msg.contains(q, true)) }
    }

    private fun rank(level: Char): Int = when (level) { 'V' -> 0; 'D' -> 1; 'I' -> 2; 'W' -> 3; else -> 4 }

    private fun levelColor(level: Char): Int = when (level) {
        'V' -> LP.LOW
        'D' -> LP.BLUE
        'I' -> LP.GREEN
        'W' -> LP.AMBER
        else -> LP.RED
    }

    // =========================================================== building

    private fun buildPanel() {
        panel.background = roundRect(context, Color.parseColor("#101114"), 14f, LP.BORDER_HI)
        panel.elevation = context.dpf(18f)

        // header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14), context.dp(6), context.dp(6), context.dp(6))
        }
        header.addView(ImageView(context).apply { setImageDrawable(GlyphDrawable(Glyph.TERMINAL, LP.EMBER_LIGHT)) }, lp(context.dp(18), context.dp(18)))
        header.addView(label(context, "Logcat", 13.5f, LP.TEXT, LP.SANS_MEDIUM), lp(WRAP, WRAP).apply { marginStart = context.dp(10) })
        val live = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(3), context.dp(9), context.dp(3))
            background = roundRect(context, LP.alpha(Color.WHITE, 0.05f), 12f)
        }
        live.addView(liveDot, lp(context.dp(6), context.dp(6)).apply { marginEnd = context.dp(6) })
        live.addView(liveText)
        header.addView(live, lp(WRAP, WRAP).apply { marginStart = context.dp(10) })
        header.addView(View(context), lp(0, 1, 1f))
        pauseButton = iconButton(context, Glyph.PAUSE, "Pause", 34) { togglePause() }
        header.addView(pauseButton)
        header.addView(iconButton(context, Glyph.TRASH, "Clear", 34) { buffer.clear(); pending.clear(); dirty = true; drain() })
        header.addView(iconButton(context, Glyph.COPY, "Copy visible lines", 34) { copyVisible() })
        expandButton = iconButton(context, Glyph.EXPAND, "Expand", 34) { toggleExpand() }
        header.addView(expandButton)
        header.addView(iconButton(context, Glyph.CLOSE, "Close", 34, LP.TEXT) { close() })
        panel.addView(header, lp(MATCH, WRAP))
        panel.addView(hairline(context))

        // filters
        val filters = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(10), context.dp(8), context.dp(10), context.dp(8))
        }
        listOf('V', 'D', 'I', 'W', 'E').forEachIndexed { i, level ->
            val chip = TextView(context).apply {
                text = level.toString()
                textSize = 11f
                typeface = LP.MONO
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                contentDescription = "Minimum level $level"
                setOnClickListener { minLevel = level; styleChips(); dirty = true; drain() }
            }
            levelChips[level] = chip
            filters.addView(chip, lp(context.dp(28), context.dp(28)).apply { if (i > 0) marginStart = context.dp(4) })
        }
        val search = EditText(context).apply {
            hint = "Filter by tag or text"
            setHintTextColor(LP.LOW)
            setTextColor(LP.TEXT)
            textSize = 12f
            typeface = LP.MONO
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = roundRect(context, LP.FIELD, 8f, LP.BORDER)
            setPadding(context.dp(10), 0, context.dp(10), 0)
            doAfterTextChanged { query = it?.toString().orEmpty(); dirty = true; drain() }
        }
        filters.addView(search, lp(0, context.dp(30), 1f).apply { marginStart = context.dp(10) })
        panel.addView(filters, lp(MATCH, WRAP))
        panel.addView(hairline(context))

        // list
        list.apply {
            adapter = this@MiniLogcat.adapter
            divider = null
            dividerHeight = 0
            selector = ColorDrawable(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
            overScrollMode = OVER_SCROLL_NEVER
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, scrollState: Int) {
                    if (scrollState == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                        val atEnd = view.count == 0 || view.lastVisiblePosition >= view.count - 2
                        if (atEnd != follow) { follow = atEnd; styleFollow() }
                    }
                }
                override fun onScroll(view: AbsListView, first: Int, visibleCount: Int, total: Int) {}
            })
        }
        val holder = FrameLayout(context)
        holder.addView(list, LayoutParams(MATCH, MATCH))
        holder.addView(notice, LayoutParams(MATCH, MATCH))
        panel.addView(holder, lp(MATCH, 0, 1f))

        // footer
        panel.addView(hairline(context))
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(14), context.dp(6), context.dp(10), context.dp(6))
        }
        footer.addView(countText, lp(0, WRAP, 1f))
        followChip.apply {
            textSize = 11f
            typeface = LP.SANS_MEDIUM
            includeFontPadding = false
            setPadding(context.dp(10), context.dp(5), context.dp(10), context.dp(5))
            isClickable = true
            setOnClickListener {
                follow = !follow
                styleFollow()
                if (follow && adapter.count > 0) list.setSelection(adapter.count - 1)
            }
        }
        footer.addView(followChip)
        panel.addView(footer, lp(MATCH, WRAP))
    }

    private fun styleChips() {
        levelChips.forEach { (level, chip) ->
            val on = level == minLevel
            val color = levelColor(level)
            chip.setTextColor(if (on) color else LP.MID)
            chip.background = roundRect(context, if (on) LP.alpha(color, 0.14f) else Color.TRANSPARENT, 8f, if (on) LP.alpha(color, 0.45f) else LP.BORDER)
        }
    }

    private fun styleFollow() {
        followChip.text = if (follow) "Following" else "Paused scroll"
        followChip.setTextColor(if (follow) LP.EMBER_LIGHT else LP.MID)
        followChip.background = roundRect(context, if (follow) LP.alpha(LP.EMBER, 0.12f) else Color.TRANSPARENT, 8f, if (follow) LP.alpha(LP.EMBER, 0.4f) else LP.BORDER)
    }

    private fun setLive(live: Boolean, text: String? = null) {
        val color = when {
            paused -> LP.AMBER
            live -> LP.GREEN
            else -> LP.LOW
        }
        liveText.text = text ?: if (paused) "PAUSED" else if (live) "LIVE" else "STOPPED"
        liveText.setTextColor(color)
        liveDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
    }

    private fun togglePause() {
        paused = !paused
        pauseButton.setImageDrawable(GlyphDrawable(if (paused) Glyph.PLAY else Glyph.PAUSE, LP.MID))
        pauseButton.contentDescription = if (paused) "Resume" else "Pause"
        setLive(running && !usingFallback)
        if (!paused) { dirty = true; drain() }
    }

    private fun toggleExpand() {
        expanded = !expanded
        expandButton.setImageDrawable(GlyphDrawable(if (expanded) Glyph.COLLAPSE else Glyph.EXPAND, LP.MID))
        expandButton.contentDescription = if (expanded) "Collapse" else "Expand"
        applyPanelSize()
    }

    private fun copyVisible() {
        val text = visible().joinToString("\n") { it.raw }
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("Logcat", text))
        Toast.makeText(context, "Copied ${adapter.count} lines", Toast.LENGTH_SHORT).show()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyPanelSize()
    }

    /** Compact: a corner card. Expanded: nearly full screen. Always inside the screen. */
    private fun applyPanelSize() {
        val margin = context.dp(14)
        val availW = (width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - margin * 2
        val availH = (height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) - margin * 2
        val params = panel.layoutParams as LayoutParams
        params.width = if (expanded) availW else minOf(context.dp(560), availW)
        params.height = if (expanded) availH else minOf(context.dp(340), availH)
        panel.layoutParams = params
    }

    // =========================================================== list

    private inner class LcAdapter : BaseAdapter() {
        var rows: List<Line> = emptyList()
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LcRow) ?: LcRow(parent.context)
            val l = rows[position]
            row.bind(l.time, l.level, l.tag, l.msg, levelColor(l.level))
            return row
        }
    }

    private companion object {
        const val MAX_LINES = 2000
        val THREADTIME = Regex("^\\d\\d-\\d\\d\\s+(\\d\\d:\\d\\d:\\d\\d)\\.\\d+\\s+\\d+\\s+\\d+\\s+([VDIWEFA])\\s+(.+?)\\s*:\\s?(.*)$")
    }
}

private class LcRow(context: Context) : LinearLayout(context) {
    private val time = label(context, "", 10.5f, LP.LOW, LP.MONO)
    private val badge = TextView(context).apply {
        textSize = 9.5f
        typeface = LP.MONO
        gravity = Gravity.CENTER
        includeFontPadding = false
    }
    private val tag = label(context, "", 10.5f, LP.MID, LP.MONO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val msg = label(context, "", 11.5f, LP.TEXT, LP.MONO).apply { setLineSpacing(0f, 1.12f) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        setPadding(context.dp(12), context.dp(3), context.dp(12), context.dp(3))
        addView(time, lp(context.dp(56), WRAP).apply { topMargin = context.dp(1) })
        addView(badge, lp(context.dp(15), context.dp(15)).apply { marginEnd = context.dp(8) })
        addView(tag, lp(context.dp(78), WRAP).apply { topMargin = context.dp(1) })
        addView(msg, lp(0, WRAP, 1f))
    }

    fun bind(timeText: String, level: Char, tagText: String, message: String, color: Int) {
        time.text = timeText
        badge.text = level.toString()
        badge.setTextColor(color)
        badge.background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = context.dpf(4f); setColor(LP.alpha(color, 0.16f)) }
        tag.text = tagText
        msg.text = message
        msg.setTextColor(if (level == 'E' || level == 'F') Color.parseColor("#FF9AA0") else if (level == 'W') LP.AMBER else LP.TEXT)
    }
}
