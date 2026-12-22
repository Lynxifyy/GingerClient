package com.ginger.client.host.inproc.launch

import android.animation.ValueAnimator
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
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * The launch log, as a screen: a filterable, structured log on one side and the result,
 * root cause, facts and actions on the other. Narrow screens stack the two.
 *
 * It only reads [LaunchLogStore] and reports user intent through the `on…` callbacks; it
 * knows nothing about how the launch runs, and it is independent of the loading screen.
 */
class LaunchLogScreen(context: Context, private val store: LaunchLogStore) : FrameLayout(context) {
    enum class Status { RUNNING, FAILED, READY }

    var onBack: () -> Unit = {}
    var onCopy: () -> Unit = {}
    var onShare: () -> Unit = {}
    var onSave: () -> Unit = {}
    var onLogcat: () -> Unit = {}
    var onOpenRoblox: () -> Unit = {}
    var onStay: () -> Unit = {}
    var onClose: () -> Unit = {}

    private val main = Handler(Looper.getMainLooper())
    private var status = Status.RUNNING
    private var endedAt = 0L
    private var progressPercent = 0
    private var minLevel = LogLevel.DEBUG
    private var wide = true
    private var firstLoad = true

    // ---- header ----
    private val titleView = label(context, "Launch log", 18f, LP.TEXT, LP.SANS_MEDIUM)
    private val subtitleView = label(context, "", 12f, LP.MID).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val chipBox = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(10), context.dp(5), context.dp(12), context.dp(5))
    }
    private val chipDot = View(context)
    private val chipText = label(context, "RUNNING", 10.5f, LP.EMBER_LIGHT, LP.SANS_MEDIUM, 0.12f)
    private val elapsedView = label(context, "0:00", 12f, LP.MID, LP.MONO)
    private var pulse: ValueAnimator? = null

    // ---- log card ----
    private val chipViews = LinkedHashMap<LogLevel, TextView>()
    private val countView = label(context, "0 lines", 11.5f, LP.LOW)
    private val list = ListView(context)
    private val adapter = LogAdapter()
    private val emptyView = label(context, "Waiting for the first log line…", 13f, LP.LOW).apply { gravity = Gravity.CENTER }
    private val logCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(context, LP.CARD, 14f, LP.BORDER)
    }

    // ---- summary ----
    private val statusBadge = ImageView(context)
    private val headline = label(context, "Launching Roblox", 18f, LP.TEXT, LP.SANS_MEDIUM)
    private val reasonView = label(context, "", 13f, LP.MID).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
    private val causeBlock = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
    private val causeText = label(context, "", 11f, LP.TEXT, LP.MONO).apply { setTextIsSelectable(true); setLineSpacing(0f, 1.2f) }
    private val causeToggle = label(context, "Show full trace", 12f, LP.EMBER_LIGHT, LP.SANS_MEDIUM)
    private var causeExpanded = false
    private val fallbackBar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        setPadding(context.dp(14), context.dp(8), context.dp(8), context.dp(8))
        background = roundRect(context, LP.alpha(LP.EMBER, 0.10f), 10f, LP.alpha(LP.EMBER, 0.35f))
    }
    private val fallbackText = label(context, "", 12.5f, LP.TEXT)
    private val factsBlock = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val stageValue = label(context, "—", 12f, LP.TEXT, LP.MONO)
    private val progressValue = label(context, "0%", 12f, LP.TEXT, LP.MONO)
    private val elapsedFact = label(context, "0:00", 12f, LP.TEXT, LP.MONO)
    private val extraFacts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val summaryCard = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(18), context.dp(18), context.dp(18), context.dp(18))
        background = roundRect(context, LP.CARD, 14f, LP.BORDER)
    }
    private val summaryScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }
    private val summaryCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private val body = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private val ticker = object : Runnable {
        override fun run() {
            updateElapsed()
            if (status == Status.RUNNING && isAttachedToWindow) main.postDelayed(this, 1000)
        }
    }
    private val storeListener: () -> Unit = { refresh() }

    init {
        setBackgroundColor(LP.BG)
        buildHeader()
        buildLogCard()
        buildSummary()
        content.addView(body, lp(MATCH, 0, 1f).apply { topMargin = context.dp(12) })
        addView(content, LayoutParams(MATCH, MATCH))
        val pad = context.dp(18)
        content.setPadding(pad, pad, pad, pad)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            content.setPadding(pad + i.left, pad + i.top, pad + i.right, pad + i.bottom)
            insets
        }
        applyStatusStyle()
        layoutForWidth(resources.displayMetrics.widthPixels, force = true)
        refresh()
    }

    // =========================================================== public API

    fun setHeader(title: String, subtitle: String) {
        titleView.text = title
        subtitleView.text = subtitle
    }

    /** Updates the result summary. [rootCause] is the multi-line report shown in the code block. */
    fun setStatus(next: Status, headlineText: String, reason: String?, rootCause: String?) {
        if (status == Status.RUNNING && next != Status.RUNNING) endedAt = System.currentTimeMillis()
        status = next
        headline.text = headlineText
        reasonView.text = reason.orEmpty()
        reasonView.visibility = if (reason.isNullOrBlank()) GONE else VISIBLE
        causeBlock.visibility = if (rootCause.isNullOrBlank()) GONE else VISIBLE
        causeText.text = rootCause.orEmpty()
        causeExpanded = false
        applyCauseExpansion()
        applyStatusStyle()
        if (isAttachedToWindow) { main.removeCallbacks(ticker); ticker.run() }
        updateElapsed()
    }

    fun setProgress(percent: Int) {
        progressPercent = percent.coerceIn(0, 100)
        progressValue.text = "$progressPercent%"
    }

    /** Extra rows in the facts list (device, Roblox version…). */
    fun setFacts(rows: List<Pair<String, String>>) {
        extraFacts.removeAllViews()
        rows.forEach { (k, v) -> extraFacts.addView(factRow(k, label(context, v, 12f, LP.TEXT, LP.MONO).apply { gravity = Gravity.END; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })) }
    }

    /** Shows the "Opening Roblox in Ns" bar; null hides it. */
    fun setFallback(secondsLeft: Int?) {
        fallbackBar.visibility = if (secondsLeft == null) GONE else VISIBLE
        if (secondsLeft != null) fallbackText.text = "Opening Roblox normally in ${secondsLeft}s"
    }

    fun refresh() {
        val atBottom = list.count == 0 || list.lastVisiblePosition >= list.count - 2
        adapter.data = store.snapshot().filter { it.level.ordinal >= minLevel.ordinal }
        adapter.notifyDataSetChanged()
        countView.text = "${adapter.count} ${if (adapter.count == 1) "line" else "lines"}"
        emptyView.visibility = if (adapter.count == 0) VISIBLE else GONE
        updateChipLabels()
        stageValue.text = store.lastTag() ?: "—"
        if ((atBottom || firstLoad) && adapter.count > 0) {
            firstLoad = false
            list.post { list.setSelection(adapter.count - 1) }
        }
    }

    // =========================================================== building

    private fun buildHeader() {
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(iconButton(context, Glyph.BACK, "Back", 40, LP.TEXT) { onBack() })
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(titleView)
        titles.addView(subtitleView, lp(WRAP, WRAP).apply { topMargin = context.dp(3) })
        bar.addView(titles, lp(0, WRAP, 1f).apply { marginStart = context.dp(8) })
        chipBox.addView(chipDot, lp(context.dp(7), context.dp(7)).apply { marginEnd = context.dp(8) })
        chipBox.addView(chipText)
        bar.addView(chipBox)
        bar.addView(elapsedView, lp(WRAP, WRAP).apply { marginStart = context.dp(14) })
        content.addView(bar, lp(MATCH, context.dp(44)))
    }

    private fun buildLogCard() {
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(12), context.dp(10), context.dp(14), context.dp(10))
        }
        listOf(
            LogLevel.DEBUG to "All",
            LogLevel.INFO to "Info",
            LogLevel.WARN to "Warnings",
            LogLevel.ERROR to "Errors",
        ).forEachIndexed { index, (level, caption) ->
            val chip = TextView(context).apply {
                this.text = caption
                textSize = 12f
                typeface = LP.SANS_MEDIUM
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(context.dp(12), context.dp(7), context.dp(12), context.dp(7))
                isClickable = true
                setOnClickListener { minLevel = level; refresh() }
            }
            chipViews[level] = chip
            toolbar.addView(chip, lp(WRAP, WRAP).apply { if (index > 0) marginStart = context.dp(6) })
        }
        toolbar.addView(View(context), lp(0, 1, 1f))
        toolbar.addView(countView)
        logCard.addView(toolbar, lp(MATCH, WRAP))
        logCard.addView(hairline(context))

        list.apply {
            adapter = this@LaunchLogScreen.adapter
            divider = null
            dividerHeight = 0
            selector = ColorDrawable(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
            overScrollMode = OVER_SCROLL_NEVER
            setPadding(0, context.dp(4), 0, context.dp(4))
            clipToPadding = false
            setOnItemLongClickListener { _, _, position, _ ->
                val e = this@LaunchLogScreen.adapter.data.getOrNull(position)
                if (e != null) {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("Launch log line", e.message))
                    Toast.makeText(context, "Line copied", Toast.LENGTH_SHORT).show()
                }
                true
            }
        }
        val holder = FrameLayout(context)
        holder.addView(list, LayoutParams(MATCH, MATCH))
        holder.addView(emptyView, LayoutParams(MATCH, MATCH))
        logCard.addView(holder, lp(MATCH, 0, 1f))
    }

    private fun buildSummary() {
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(statusBadge, lp(context.dp(46), context.dp(46)))
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(headline)
        texts.addView(reasonView, lp(MATCH, WRAP).apply { topMargin = context.dp(5) })
        top.addView(texts, lp(0, WRAP, 1f).apply { marginStart = context.dp(14) })
        summaryCard.addView(top, lp(MATCH, WRAP))

        causeBlock.addView(label(context, "ROOT CAUSE", 10f, LP.LOW, LP.SANS_MEDIUM, 0.16f), lp(WRAP, WRAP).apply { topMargin = context.dp(18) })
        val codeBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            background = roundRect(context, LP.FIELD, 9f, LP.BORDER)
        }
        codeBox.addView(causeText)
        causeBlock.addView(codeBox, lp(MATCH, WRAP).apply { topMargin = context.dp(8) })
        causeBlock.addView(causeToggle, lp(WRAP, WRAP).apply { topMargin = context.dp(10) })
        causeToggle.setOnClickListener { causeExpanded = !causeExpanded; applyCauseExpansion() }
        causeToggle.isClickable = true
        summaryCard.addView(causeBlock, lp(MATCH, WRAP))
        applyCauseExpansion()

        fallbackBar.addView(fallbackText, lp(0, WRAP, 1f))
        fallbackBar.addView(pillButton(context, "Stay", ButtonKind.GHOST, null, 32) { onStay() })
        summaryCard.addView(fallbackBar, lp(MATCH, WRAP).apply { topMargin = context.dp(16) })

        factsBlock.addView(label(context, "SESSION", 10f, LP.LOW, LP.SANS_MEDIUM, 0.16f), lp(WRAP, WRAP).apply { bottomMargin = context.dp(4) })
        factsBlock.addView(factRow("Stage", stageValue))
        factsBlock.addView(factRow("Progress", progressValue))
        factsBlock.addView(factRow("Elapsed", elapsedFact))
        factsBlock.addView(extraFacts)
        summaryCard.addView(factsBlock, lp(MATCH, WRAP).apply { topMargin = context.dp(18) })

        summaryScroll.addView(summaryCard, ViewGroup.LayoutParams(MATCH, WRAP))
        summaryCol.addView(summaryScroll, lp(MATCH, 0, 1f))

        val actions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        actions.addView(pillButton(context, "Open Roblox", ButtonKind.PRIMARY, Glyph.PLAY, 46) { onOpenRoblox() }, lp(MATCH, WRAP))
        val rowA = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rowA.addView(pillButton(context, "Copy", ButtonKind.SECONDARY, Glyph.COPY) { onCopy() }, lp(0, WRAP, 1f))
        rowA.addView(pillButton(context, "Share", ButtonKind.SECONDARY, Glyph.SHARE) { onShare() }, lp(0, WRAP, 1f).apply { marginStart = context.dp(8) })
        rowA.addView(pillButton(context, "Save", ButtonKind.SECONDARY, Glyph.SAVE) { onSave() }, lp(0, WRAP, 1f).apply { marginStart = context.dp(8) })
        actions.addView(rowA, lp(MATCH, WRAP).apply { topMargin = context.dp(10) })
        val rowB = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        rowB.addView(pillButton(context, "Logcat", ButtonKind.SECONDARY, Glyph.TERMINAL) { onLogcat() }, lp(0, WRAP, 1f))
        rowB.addView(pillButton(context, "Close", ButtonKind.GHOST, Glyph.CLOSE) { onClose() }, lp(0, WRAP, 1f).apply { marginStart = context.dp(8) })
        actions.addView(rowB, lp(MATCH, WRAP).apply { topMargin = context.dp(8) })
        summaryCol.addView(actions, lp(MATCH, WRAP).apply { topMargin = context.dp(12) })
    }

    private fun factRow(key: String, value: TextView): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, context.dp(7), 0, context.dp(7))
        addView(label(context, key, 12f, LP.LOW), lp(0, WRAP, 1f))
        addView(value, lp(WRAP, WRAP))
    }

    // =========================================================== styling and state

    private fun applyStatusStyle() {
        val (color, text, glyph) = when (status) {
            Status.RUNNING -> Triple(LP.EMBER_LIGHT, "RUNNING", Glyph.TERMINAL)
            Status.FAILED -> Triple(LP.RED, "FAILED", Glyph.ERROR)
            Status.READY -> Triple(LP.GREEN, "READY", Glyph.CHECK)
        }
        chipText.text = text
        chipText.setTextColor(color)
        chipBox.background = roundRect(context, LP.alpha(color, 0.12f), 20f, LP.alpha(color, 0.35f))
        chipDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        statusBadge.setImageDrawable(GlyphDrawable(glyph, color))
        val pad = context.dp(11)
        statusBadge.setPadding(pad, pad, pad, pad)
        statusBadge.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(LP.alpha(color, 0.12f)); setStroke(1, LP.alpha(color, 0.35f)) }
        pulse?.cancel()
        chipDot.alpha = 1f
        if (status == Status.RUNNING) {
            pulse = ValueAnimator.ofFloat(0.3f, 1f).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { chipDot.alpha = it.animatedValue as Float }
                start()
            }
        }
    }

    private fun updateChipLabels() {
        chipViews.forEach { (level, chip) ->
            val selected = level == minLevel
            val n = when (level) {
                LogLevel.WARN -> store.count(LogLevel.WARN)
                LogLevel.ERROR -> store.count(LogLevel.ERROR)
                else -> 0
            }
            val base = when (level) { LogLevel.DEBUG -> "All"; LogLevel.INFO -> "Info"; LogLevel.WARN -> "Warnings"; LogLevel.ERROR -> "Errors" }
            chip.text = if (n > 0) "$base  $n" else base
            val accent = if (level == LogLevel.ERROR && n > 0) LP.RED else if (level == LogLevel.WARN && n > 0) LP.AMBER else LP.EMBER_LIGHT
            chip.setTextColor(if (selected) accent else LP.MID)
            chip.background = roundRect(context, if (selected) LP.alpha(accent, 0.13f) else Color.TRANSPARENT, 9f, if (selected) LP.alpha(accent, 0.4f) else LP.BORDER)
        }
    }

    private fun applyCauseExpansion() {
        causeText.maxLines = if (causeExpanded) 60 else if (wide) 9 else 4
        causeText.ellipsize = if (causeExpanded) null else TextUtils.TruncateAt.END
        causeToggle.text = if (causeExpanded) "Show less" else "Show full trace"
    }

    private fun updateElapsed() {
        val end = if (status == Status.RUNNING || endedAt == 0L) System.currentTimeMillis() else endedAt
        val s = ((end - store.startedAt) / 1000).coerceAtLeast(0)
        val text = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        elapsedView.text = text
        elapsedFact.text = text
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutForWidth(w)
    }

    /** Wide screens get two panes; narrow ones stack the summary above the log. */
    private fun layoutForWidth(widthPx: Int, force: Boolean = false) {
        val next = widthPx / resources.displayMetrics.density >= 720f
        if (!force && next == wide) return
        wide = next
        body.orientation = if (next) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val gap = context.dp(14)
        if (next) {
            logCard.layoutParams = lp(0, MATCH, 1.65f)
            summaryCol.layoutParams = lp(0, MATCH, 1f).apply { marginStart = gap }
            summaryScroll.layoutParams = lp(MATCH, 0, 1f)
            factsBlock.visibility = VISIBLE
        } else {
            summaryCol.layoutParams = lp(MATCH, WRAP)
            logCard.layoutParams = lp(MATCH, 0, 1f).apply { topMargin = gap }
            summaryScroll.layoutParams = lp(MATCH, WRAP)
            factsBlock.visibility = GONE
        }
        // In the stacked layout the summary comes first.
        body.removeAllViews()
        if (next) { body.addView(logCard); body.addView(summaryCol) } else { body.addView(summaryCol); body.addView(logCard) }
        applyCauseExpansion()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        store.addListener(storeListener)
        refresh()
        applyStatusStyle()
        main.removeCallbacks(ticker)
        ticker.run()
    }

    override fun onDetachedFromWindow() {
        store.removeListener(storeListener)
        main.removeCallbacks(ticker)
        pulse?.cancel()
        super.onDetachedFromWindow()
    }

    // =========================================================== list

    private inner class LogAdapter : BaseAdapter() {
        var data: List<LaunchLogEntry> = emptyList()
        override fun getCount(): Int = data.size
        override fun getItem(position: Int): LaunchLogEntry = data[position]
        override fun getItemId(position: Int): Long = data[position].id.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LogRow) ?: LogRow(parent.context)
            val e = data[position]
            row.bind(e, store.time(e))
            return row
        }
    }
}

/** One log line: time, level dot, stage tag, message. Errors get a tinted band. */
private class LogRow(context: Context) : LinearLayout(context) {
    private val time = label(context, "", 11f, LP.LOW, LP.MONO)
    private val dot = View(context)
    private val tag = label(context, "", 10.5f, LP.MID, LP.MONO)
    private val message = TextView(context).apply { setLineSpacing(0f, 1.18f) }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.TOP
        setPadding(context.dp(14), context.dp(5), context.dp(14), context.dp(5))
        addView(time, lp(context.dp(62), WRAP).apply { topMargin = context.dp(2) })
        addView(dot, lp(context.dp(6), context.dp(6)).apply { topMargin = context.dp(6); marginEnd = context.dp(10); marginStart = context.dp(2) })
        addView(tag, lp(context.dp(34), WRAP).apply { topMargin = context.dp(2) })
        addView(message, lp(0, WRAP, 1f))
    }

    fun bind(e: LaunchLogEntry, timeText: String) {
        val color = when (e.level) {
            LogLevel.DEBUG -> LP.LOW
            LogLevel.INFO -> LP.BLUE
            LogLevel.WARN -> LP.AMBER
            LogLevel.ERROR -> LP.RED
        }
        time.text = if (e.trace) "" else timeText
        dot.visibility = if (e.trace) INVISIBLE else VISIBLE
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        tag.text = e.tag.orEmpty()
        tag.setTextColor(if (e.tag?.startsWith("C") == true) LP.EMBER_LIGHT else LP.MID)
        message.text = e.message
        message.typeface = if (e.trace) LP.MONO else LP.SANS
        message.textSize = if (e.trace) 11.5f else 13f
        message.setTextColor(
            when {
                e.trace -> LP.alpha(Color.parseColor("#FF9AA0"), 0.85f)
                e.level == LogLevel.ERROR -> Color.parseColor("#FF9AA0")
                e.level == LogLevel.WARN -> LP.AMBER
                e.level == LogLevel.DEBUG -> LP.LOW
                else -> LP.TEXT
            },
        )
        setBackgroundColor(if (e.level == LogLevel.ERROR) LP.alpha(LP.RED, 0.07f) else Color.TRANSPARENT)
    }
}
