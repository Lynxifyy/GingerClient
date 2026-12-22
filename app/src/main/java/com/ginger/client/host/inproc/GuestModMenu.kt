package com.ginger.client.host.inproc

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Switch
import android.widget.TextView
import com.ginger.client.R
import com.ginger.client.core.Engine
import com.ginger.client.data.ModuleStore
import com.ginger.client.data.Settings
import com.ginger.client.data.SettingsRepository

/**
 * Floating host-side control panel drawn over the hosted Roblox window.
 *
 * It deliberately lives in Ginger's view tree, not inside Roblox's render tree. The controls
 * drive Ginger's own native governor, module runtime, and settings. They do not reach into the
 * Roblox DataModel and do not inject Luau into Roblox.
 */
class GuestModMenu(
    private val activity: Activity,
    private val anchor: ViewGroup,
    private val onOpenLog: () -> Unit,
    private val onOpenLogcat: () -> Unit,
    private val onOpenRoblox: () -> Unit,
    private val onExit: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val settingsRepo = SettingsRepository(activity)
    private val moduleStore = ModuleStore(activity)
    private var engine: Engine? = null
    private var root: FrameLayout? = null
    private var panel: View? = null
    private var statsText: TextView? = null
    private var moduleBox: LinearLayout? = null
    private var frameLabel: TextView? = null
    private var capLabel: TextView? = null
    private var isOpen = false

    private val tick = object : Runnable {
        override fun run() {
            refreshStats()
            if (isOpen) main.postDelayed(this, 450)
        }
    }

    fun install() {
        if (root != null) return
        val overlay = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            isClickable = false
            isFocusable = false
        }
        val button = ImageView(activity).apply {
            setImageResource(R.drawable.ginger_silhouette)
            setColorFilter(ACCENT)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Ginger mod menu"
            alpha = 0.92f
            setOnClickListener { toggle() }
        }
        overlay.addView(button, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(16)
            marginEnd = dp(14)
        })
        panel = buildPanel().also {
            it.visibility = View.GONE
            overlay.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        anchor.addView(overlay)
        root = overlay
        main.post(tick)
    }

    fun isOpen(): Boolean = isOpen

    fun closeFromHost() = close()

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        engine?.stop()
        engine = null
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        root = null
        panel = null
    }

    private fun toggle() {
        isOpen = !isOpen
        panel?.visibility = if (isOpen) View.VISIBLE else View.GONE
        if (isOpen) {
            ensureEngine()
            refreshStats()
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    private fun close() {
        isOpen = false
        panel?.visibility = View.GONE
    }

    private fun buildPanel(): View {
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(0x99000000.toInt())
            isClickable = true
            setOnClickListener { close() }
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xF0121316.toInt(), 18)
            setPadding(dp(18), dp(16), dp(18), dp(14))
            isClickable = true
        }
        val cardLp = FrameLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = dp(16); rightMargin = dp(16)
        }
        scrim.addView(card, cardLp)

        card.addView(row(
            text("Ginger mod menu", 18f, Color.WHITE, bold = true),
            text("host-side", 11f, ACCENT, bold = true).apply { setPadding(dp(8), dp(2), dp(8), dp(2)); background = rounded(0x22E8803A, 8) },
            spacer(),
            text("Close", 12f, 0xFFB8B9C2.toInt()).apply { setPadding(dp(8), dp(6), dp(8), dp(6)); setOnClickListener { close() } },
        ))
        card.addView(text("Controls Ginger's own engine, governor and Luau sandbox. Nothing is injected into Roblox.", 11f, 0xFF9395A0.toInt()).apply {
            setPadding(0, dp(6), 0, dp(10))
        })
        statsText = text("engine starting…", 11f, 0xFFB8B9C2.toInt()).apply { setPadding(0, 0, 0, dp(10)) }
        card.addView(statsText)

        val scroll = ScrollView(activity).apply { isFillViewport = false }
        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        card.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(370)))

        val s = settingsRepo.settings.value
        body.addView(section("Performance"))
        body.addView(toggle("FPS unlock", s.fpsUnlock) { v ->
            update { it.copy(fpsUnlock = v) }
            engine?.setTargetFps(if (v) 0 else s.fpsCap)
            engine?.setSetting("unlock_fps", if (v) 1.0 else 0.0)
        })
        body.addView(toggle("Adaptive resolution", s.adaptive) { v ->
            update { it.copy(adaptive = v) }
            engine?.setSetting("adaptive_scale", if (v) 1.0 else 0.0)
        })
        body.addView(toggle("Thermal guard", s.thermalGuard) { v ->
            update { it.copy(thermalGuard = v) }
            engine?.setSetting("thermal_guard", if (v) 1.0 else 0.0)
        })
        body.addView(toggle("Host shaders", s.shaders) { v ->
            update { it.copy(shaders = v) }
            engine?.setSetting("shaders", if (v) 1.0 else 0.0)
        })

        body.addView(section("Frame cap"))
        capLabel = text("${s.fpsCap} fps", 12f, Color.WHITE)
        body.addView(row(capLabel!!))
        body.addView(SeekBar(activity).apply {
            max = 114
            progress = (s.fpsCap - 30).coerceIn(0, 114)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val cap = 30 + progress
                    capLabel?.text = "$cap fps"
                    update { it.copy(fpsCap = cap) }
                    engine?.setTargetFps(cap)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        })

        body.addView(section("Quality"))
        val qualities = listOf("Potato", "Low", "Balanced", "Ultra")
        val quality = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, qualities)
            setSelection(qualities.indexOf(s.quality).coerceAtLeast(0))
            setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    update { it.copy(quality = qualities[position]) }
                    engine?.setSetting("quality_tier", position.toDouble())
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            })
        }
        body.addView(quality)

        body.addView(section("Resolution scale"))
        frameLabel = text("${(s.resolutionScale * 100).toInt()}%", 12f, Color.WHITE)
        body.addView(frameLabel)
        body.addView(SeekBar(activity).apply {
            max = 50
            progress = ((s.resolutionScale - 0.5f) * 100).toInt().coerceIn(0, 50)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val scale = 0.5f + progress / 100f
                    frameLabel?.text = "${(scale * 100).toInt()}%"
                    update { it.copy(resolutionScale = scale) }
                    engine?.setSetting("resolution_scale", scale.toDouble())
                }
                override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: SeekBar?) = Unit
            })
        })

        body.addView(section("Luau modules"))
        moduleBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        body.addView(moduleBox)
        populateModules()

        body.addView(section("Actions"))
        body.addView(row(
            smallButton("Launch log") { close(); onOpenLog() },
            smallButton("Logcat") { close(); onOpenLogcat() },
        ))
        body.addView(row(
            smallButton("Open Roblox") { close(); onOpenRoblox() },
            smallButton("Exit host") { close(); onExit() },
        ))
        return scrim
    }

    private fun populateModules() {
        val box = moduleBox ?: return
        box.removeAllViews()
        val s = settingsRepo.settings.value
        val mods = runCatching { moduleStore.all() }.getOrDefault(emptyList()).take(10)
        if (mods.isEmpty()) {
            box.addView(text("No modules installed", 11f, 0xFF9395A0.toInt()))
            return
        }
        mods.forEach { mod ->
            box.addView(toggle(mod.name, s.luauMods && mod.defaultEnabled) { v ->
                engine?.setModule(mod.id, v)
            })
        }
    }

    private fun ensureEngine() {
        if (engine != null) return
        val e = Engine()
        engine = e
        if (!e.available) {
            statsText?.text = "Native engine is not built in this APK. Settings still apply to the next launch."
            return
        }
        e.start()
        val s = settingsRepo.settings.value
        e.setTargetFps(s.effectiveCap)
        e.setSetting("resolution_scale", s.resolutionScale.toDouble())
        e.setSetting("quality_tier", s.qualityTier.toDouble())
        e.setSetting("thermal_guard", if (s.thermalGuard) 1.0 else 0.0)
        e.setSetting("shaders", if (s.shaders) 1.0 else 0.0)
        e.setSetting("adaptive_scale", if (s.adaptive) 1.0 else 0.0)
        e.setSetting("unlock_fps", if (s.fpsUnlock) 1.0 else 0.0)
        val mods = runCatching { moduleStore.all() }.getOrDefault(emptyList())
        mods.forEach { e.loadModule(moduleStore.manifestJson(it), it.source) }
        main.postDelayed({
            mods.forEach { e.setModule(it.id, s.luauMods && it.defaultEnabled) }
        }, 80)
    }

    private fun refreshStats() {
        val e = engine
        if (e == null || !e.available) return
        val s = e.stats.value
        statsText?.text = buildString {
            append("FPS ").append(s.fps.toInt())
            append("  ·  frame ").append("%.1f".format(s.frameMs)).append(" ms")
            append("  ·  p95 ").append("%.1f".format(s.p95Ms)).append(" ms")
            append("\ncap ").append(s.fpsCap).append("  ·  scale ").append((s.resolutionScale * 100).toInt()).append("%")
            append("  ·  modules ").append(s.modulesEnabled)
            append("  ·  thermal ").append(s.thermal)
            if (!s.attached) append("\nengine running; waiting for display frames")
        }
    }

    private fun update(transform: (Settings) -> Settings) {
        settingsRepo.update(transform)
    }

    // ---------------------------------------------------------------- small view helpers

    private fun section(name: String): TextView = text(name, 11f, 0xFFE8803A.toInt(), bold = true).apply {
        setPadding(0, dp(14), 0, dp(6))
    }

    private fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        row.addView(text(label, 12.5f, Color.WHITE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Switch(activity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
        return row
    }

    private fun row(vararg views: View): LinearLayout {
        val r = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        views.forEach { v ->
            if (v is TextView && v.text == "host-side") {
                r.addView(v)
            } else if (v is TextView && v.text == "Close") {
                r.addView(v)
            } else {
                r.addView(v)
            }
        }
        return r
    }

    private fun spacer(): View = View(activity).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    private fun smallButton(label: String, action: () -> Unit): Button = Button(activity).apply {
        text = label
        textSize = 11f
        setTextColor(Color.WHITE)
        background = rounded(0xFF23252B.toInt(), 8)
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), activity.resources.displayMetrics).toInt()

    private companion object {
        const val ACCENT = 0xFFE8803A.toInt()
    }
}
