package com.ginger.client.host.inproc

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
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
    private val onPauseGame: () -> Unit = {},
    private val onResumeGame: () -> Unit = {},
    private val gameView: () -> View? = { null },
    private val showLauncherButton: Boolean = true,
    private val openOnStart: Boolean = false,
) {
    private val main = Handler(Looper.getMainLooper())
    private val settingsRepo = SettingsRepository(activity)
    private val moduleStore = ModuleStore(activity)
    private var engine: Engine? = null
    private var root: FrameLayout? = null
    private var panel: View? = null
    private var ring: GuestRingMenu? = null
    private var launcher: View? = null
    private var launcherCard: View? = null
    private var launcherPill: View? = null
    private var blur: GameBlur? = null
    private var hudFps: TextView? = null
    private var launcherStats: TextView? = null
    private var ringShown = false
    private var panelSection = -1
    private var statsText: TextView? = null
    private var scriptText: TextView? = null
    private var moduleBox: LinearLayout? = null
    private var capLabel: TextView? = null
    private var scaleLabel: TextView? = null
    private var isOpen = false

    private val tick = object : Runnable {
        override fun run() {
            refreshStats()
            if (isOpen || ringShown || launcherShown()) main.postDelayed(this, 450)
        }
    }

    fun install() {
        if (root != null) return
        val overlay = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            isClickable = false
            isFocusable = false
        }
        // The app icon with no plate behind it: the launcher foreground is the ginger mark
        // on a transparent canvas, so it reads as a floating icon over the game.
        val button = ImageView(activity).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            contentDescription = "Ginger mod menu"
            alpha = 0.96f
            setOnClickListener { Log.i("GingerMod", "icon click"); toggle() }
            setOnLongClickListener { Log.i("GingerMod", "icon long click"); showRing(width / 2f, height / 2f); true }
        }
        if (showLauncherButton) {
            overlay.addView(button, FrameLayout.LayoutParams(dp(58), dp(58), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(14)
                marginEnd = dp(10)
            })
        }
        val hud = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(5), dp(10), dp(5))
            background = rounded(0xB8121316.toInt(), 14)
            setOnClickListener { showRing(width / 2f, height / 2f) }
        }
        hud.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        hud.addView(text("Ginger", 11f, Color.WHITE, bold = true).apply { setPadding(dp(6), 0, dp(8), 0) })
        hudFps = text("-- fps", 10f, 0xFFB8B9C2.toInt()).apply { setPadding(0, 0, dp(8), 0) }
        hud.addView(hudFps)
        hud.addView(text("hold", 9f, 0xFFE8803A.toInt(), bold = true))
        if (showLauncherButton) {
            overlay.addView(hud, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32), Gravity.TOP or Gravity.START).apply {
                topMargin = dp(16); marginStart = dp(14)
            })
        }
        ring = GuestRingMenu(
            activity,
            listOf(
                RingItem("Performance", "FPS + governor", 0xFFE8803A.toInt()),
                RingItem("Visuals", "shaders + scale", 0xFF4C8DFF.toInt()),
                RingItem("Luau", "modules", 0xFF3FD07E.toInt()),
                RingItem("Launcher", "pause + blur", 0xFFB58CFF.toInt()),
            ),
            onPick = { index ->
                hideRing()
                if (index == 3) showLauncher() else openPanel(index)
            },
            onDismiss = { hideRing() },
        ).apply { visibility = View.GONE }
        overlay.addView(ring, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel = buildPanel(-1).also {
            it.visibility = View.GONE
            overlay.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        launcher = buildLauncher().also {
            it.visibility = View.GONE
            overlay.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        blur = GameBlur(activity, overlay)
        anchor.addView(overlay)
        root = overlay
        if (openOnStart) main.post { openPanel(-1) } else main.post(tick)
    }

    fun isOpen(): Boolean = isOpen

    fun closeFromHost() = close()

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        blur?.hide()
        engine?.stop()
        engine = null
        root?.let { (it.parent as? ViewGroup)?.removeView(it) }
        root = null
        panel = null
    }

    private fun toggle() {
        if (isOpen) close() else openPanel(-1)
    }

    private fun launcherShown(): Boolean = launcher?.visibility == View.VISIBLE

    private fun restartTick() {
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun openPanel(section: Int) {
        hideLauncher()
        hideRing()
        ensureEngine()
        panelSection = section
        panel?.let { root?.removeView(it) }
        panel = buildPanel(section).also {
            root?.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        isOpen = true
        panel?.visibility = View.VISIBLE
        refreshStats()
        restartTick()
    }

    private fun close() {
        closePanelOnly()
        hideRing()
    }

    private fun closePanelOnly() {
        isOpen = false
        panel?.visibility = View.GONE
    }

    private fun showRing(anchorX: Float, anchorY: Float) {
        Log.i("GingerMod", "showRing")
        closePanelOnly()
        hideLauncher()
        ringShown = true
        ring?.visibility = View.VISIBLE
        ring?.open(anchorX, anchorY)
        restartTick()
    }

    private fun hideRing() {
        ringShown = false
        val r = ring ?: return
        r.close()
        main.postDelayed({ if (!ringShown) r.visibility = View.GONE }, 190)
    }

    private fun showLauncher() {
        closePanelOnly()
        hideRing()
        // Without this the toggles are wired to a null engine and silently do nothing.
        ensureEngine()
        launcherCard?.visibility = View.VISIBLE
        launcherPill?.visibility = View.GONE
        launcher?.visibility = View.VISIBLE
        onPauseGame()
        blur?.show(gameView(), 18f * activity.resources.displayMetrics.density)
        refreshStats()
        restartTick()
    }

    private fun hideLauncher() {
        if (!launcherShown()) return
        launcher?.visibility = View.GONE
        launcherPill?.visibility = View.GONE
        launcherCard?.visibility = View.VISIBLE
        blur?.hide()
        onResumeGame()
    }

    private fun minimiseLauncher() {
        launcherCard?.visibility = View.GONE
        launcherPill?.visibility = View.VISIBLE
    }

    private fun restoreLauncher() {
        launcherPill?.visibility = View.GONE
        launcherCard?.visibility = View.VISIBLE
    }

    private fun buildPanel(section: Int): View {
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
        scrim.addView(card, FrameLayout.LayoutParams(dp(340), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = dp(16); rightMargin = dp(16)
        })

        val label = when (section) {
            0 -> "Performance"
            1 -> "Visuals"
            2 -> "Luau modules"
            else -> "Ginger mod menu"
        }
        card.addView(row(
            text(label, 18f, Color.WHITE, bold = true),
            chip("host-side", ACCENT),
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
        val performance = section < 0 || section == 0
        val visuals = section < 0 || section == 1
        val modules = section < 0 || section == 2

        if (performance) {
            body.addView(section("Performance"))
            body.addView(toggle("FPS unlock", s.fpsUnlock) { v ->
                update { it.copy(fpsUnlock = v) }
                val cap = settingsRepo.settings.value.fpsCap
                engine?.setTargetFps(if (v) 0 else cap)
                engine?.setSetting("unlock_fps", if (v) 1.0 else 0.0)
            })
            body.addView(section("Frame cap"))
            capLabel = text("${s.fpsCap} fps", 12f, Color.WHITE)
            body.addView(row(capLabel!!))
            body.addView(SeekBar(activity).apply {
                max = Settings.FPS_CAP_MAX - Settings.FPS_CAP_MIN
                progress = (s.fpsCap - Settings.FPS_CAP_MIN).coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val cap = Settings.FPS_CAP_MIN + progress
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
            body.addView(Spinner(activity).apply {
                adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, qualities)
                setSelection(qualities.indexOf(s.quality).coerceAtLeast(0))
                setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        update { it.copy(quality = qualities[position]) }
                        engine?.setSetting("quality_tier", position.toDouble())
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                })
            })

            body.addView(section("Resolution scale"))
            scaleLabel = text("${(s.resolutionScale * 100).toInt()}%", 12f, Color.WHITE)
            body.addView(scaleLabel)
            body.addView(SeekBar(activity).apply {
                max = 50
                progress = ((s.resolutionScale - 0.5f) * 100).toInt().coerceIn(0, 50)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val scale = 0.5f + progress / 100f
                        scaleLabel?.text = "${(scale * 100).toInt()}%"
                        update { it.copy(resolutionScale = scale) }
                        engine?.setSetting("resolution_scale", scale.toDouble())
                    }

                    override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar?) = Unit
                })
            })
        }

        if (visuals) {
            body.addView(section("Visuals"))
            body.addView(toggle("Host shaders", s.shaders) { v ->
                update { it.copy(shaders = v) }
                engine?.setSetting("shaders", if (v) 1.0 else 0.0)
            })
            body.addView(toggle("Adaptive resolution", s.adaptive) { v ->
                update { it.copy(adaptive = v) }
                engine?.setSetting("adaptive_scale", if (v) 1.0 else 0.0)
            })
            body.addView(toggle("Thermal guard", s.thermalGuard) { v ->
                update { it.copy(thermalGuard = v) }
                engine?.setSetting("thermal_guard", if (v) 1.0 else 0.0)
            })
        }

        if (modules) {
            body.addView(section("Luau runtime"))
            body.addView(text("Runs in this Roblox process on Ginger's own Luau VM. Scripts can read stats, change the frame budget and log here; they do not touch Roblox's DataModel.", 11f, 0xFF9395A0.toInt()).apply {
                setPadding(0, 0, 0, dp(6))
            })
            scriptText = text("script output: waiting…", 10.5f, 0xFFB8B9C2.toInt(), mono = true).apply {
                setPadding(dp(8), dp(6), dp(8), dp(6))
                background = rounded(0xFF0C0D10.toInt(), 8)
            }
            body.addView(scriptText)
            body.addView(row(
                flatButton("Run sample script") { runSampleScript() },
                flatButton("Reload modules") { engine?.reload() },
            ))
            body.addView(section("Modules"))
            moduleBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            body.addView(moduleBox)
            populateModules()
        }

        body.addView(section("Actions"))
        body.addView(row(
            flatButton("Launch log") { close(); onOpenLog() },
            flatButton("Logcat") { close(); onOpenLogcat() },
        ))
        body.addView(row(
            flatButton("Open Roblox") { close(); onOpenRoblox() },
            flatButton("Exit host") { close(); onExit() },
        ))
        return scrim
    }

    private fun buildLauncher(): View {
        val scrim = FrameLayout(activity).apply {
            setBackgroundColor(0x33000000)
            isClickable = true
        }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = glass(0xE6121316.toInt(), 24)
            isClickable = true
        }
        scrim.addView(card, FrameLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            leftMargin = dp(18); rightMargin = dp(18)
        })
        launcherCard = card

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        header.addView(text("Ginger launcher", 20f, Color.WHITE, bold = true))
        header.addView(spacer())
        header.addView(chip("paused in place", 0xFFB58CFF.toInt()))
        header.addView(text("–", 18f, 0xFFB8B9C2.toInt()).apply {
            setPadding(dp(10), dp(2), dp(6), dp(2))
            contentDescription = "Minimise launcher"
            setOnClickListener { minimiseLauncher() }
        })
        card.addView(header)
        card.addView(text("Roblox stays on this screen. The game is paused behind a blurred copy of its own frame, so you can use launcher controls without losing the session.", 11f, 0xFF9395A0.toInt()).apply {
            setPadding(0, dp(2), 0, dp(12))
        })
        launcherStats = text("engine starting…", 11f, 0xFFB8B9C2.toInt()).apply { setPadding(0, 0, 0, dp(10)) }
        card.addView(launcherStats)
        card.addView(section("Quick performance"))
        val s = settingsRepo.settings.value
        card.addView(toggle("FPS unlock", s.fpsUnlock) { v ->
            update { it.copy(fpsUnlock = v) }
            val cap = settingsRepo.settings.value.fpsCap
            engine?.setTargetFps(if (v) 0 else cap)
            engine?.setSetting("unlock_fps", if (v) 1.0 else 0.0)
        })
        card.addView(toggle("Host shaders", s.shaders) { v ->
            update { it.copy(shaders = v) }
            engine?.setSetting("shaders", if (v) 1.0 else 0.0)
        })
        card.addView(toggle("Adaptive resolution", s.adaptive) { v ->
            update { it.copy(adaptive = v) }
            engine?.setSetting("adaptive_scale", if (v) 1.0 else 0.0)
        })
        card.addView(section("While Roblox is paused"))
        card.addView(row(
            flatButton("Launch log") { onOpenLog() },
            flatButton("Logcat") { onOpenLogcat() },
        ))
        card.addView(row(
            flatButton("Open Roblox") { onOpenRoblox() },
            flatButton("Exit host") { onExit() },
        ))
        card.addView(text("Resume game", 13f, 0xFF16100B.toInt(), bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(13), 0, dp(13))
            background = rounded(ACCENT, 12)
            isClickable = true
            setOnClickListener { hideLauncher() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        val pill = text("Click to continue", 12f, Color.WHITE, bold = true).apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = glass(0xF0121316.toInt(), 22)
            elevation = dp(6).toFloat()
            visibility = View.GONE
            contentDescription = "Restore Ginger launcher"
            isClickable = true
            setOnClickListener { restoreLauncher() }
        }
        scrim.addView(pill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(48)
        })
        launcherPill = pill

        attachDrag(header, card)
        attachDrag(pill, pill)
        return scrim
    }

    /** Drags [target] with translation, clamped so it cannot leave the overlay. */
    private fun attachDrag(handle: View, target: View) {
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = target.translationX; startY = target.translationY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val parent = (target.parent as? View) ?: return@setOnTouchListener false
                    val maxX = (parent.width - target.width) / 2f
                    val maxY = (parent.height - target.height) / 2f
                    target.translationX = (startX + event.rawX - downX).coerceIn(-maxX, maxX)
                    target.translationY = (startY + event.rawY - downY).coerceIn(-maxY, maxY)
                    true
                }
                else -> false
            }
        }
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

    /** Proves the VM is live: the log line and the cap change both come back from native. */
    private fun runSampleScript() {
        val e = engine ?: return
        e.runScript(
            "sample",
            "ginger.log(1, 'sample script running inside the Roblox process')\n" +
                "ginger.perf.set('fps_cap', 120)\n" +
                "ginger.log(1, 'fps cap set to 120 by Luau')\n",
        )
        main.postDelayed({ refreshStats() }, 220)
    }

    private fun ensureEngine() {
        if (engine != null) return
        val e = Engine()
        engine = e
        if (!e.available) {
            statsText?.text = "Native engine is not built in this APK. Settings still apply to the next launch."
            launcherStats?.text = "Native engine is not built in this APK. Settings still apply."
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
        if (e == null || !e.available) {
            hudFps?.text = "-- fps"
            launcherStats?.text = "Native engine not built in this APK. Settings still apply."
            return
        }
        val s = e.stats.value
        hudFps?.text = "${s.fps.toInt()} fps"
        val summary = buildString {
            append("FPS ").append(s.fps.toInt())
            append("  ·  frame ").append("%.1f".format(s.frameMs)).append(" ms")
            append("  ·  p95 ").append("%.1f".format(s.p95Ms)).append(" ms")
            append("\ncap ").append(s.fpsCap).append("  ·  scale ").append((s.resolutionScale * 100).toInt()).append("%")
            append("  ·  modules ").append(s.modulesEnabled)
            append("  ·  thermal ").append(s.thermal)
            if (s.jitterMs > 0.0 || s.smoothness > 0) {
                append("  ·  jitter ").append("%.2f".format(s.jitterMs)).append(" ms")
                append("  ·  smoothness ").append(s.smoothness).append("/100")
            }
            if (!s.attached) append("\nengine running; waiting for display frames")
        }
        statsText?.text = summary
        launcherStats?.text = summary
        val log = e.log.value.trim().lineSequence().toList().takeLast(8).joinToString("\n")
        scriptText?.text = if (log.isBlank()) "script output: no output yet" else log
    }

    private fun update(transform: (Settings) -> Settings) {
        settingsRepo.update(transform)
    }

    // ---------------------------------------------------------------- small view helpers

    private fun section(name: String): TextView = text(name, 11f, 0xFFE8803A.toInt(), bold = true).apply {
        setPadding(0, dp(14), 0, dp(6))
    }

    private fun chip(label: String, tint: Int): TextView = text(label, 10f, tint, bold = true).apply {
        setPadding(dp(8), dp(3), dp(8), dp(3))
        background = rounded((tint and 0x00FFFFFF) or 0x22000000, 8)
    }

    private fun toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(text(label, 12.5f, Color.WHITE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TogglePill(activity, ACCENT).apply {
            contentDescription = label
            setChecked(checked, false)
            onToggle = onChange
        })
        return row
    }

    private fun row(vararg views: View): LinearLayout {
        val r = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        views.forEachIndexed { index, v ->
            if (v.layoutParams == null) {
                v.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            r.addView(v)
            if (index != views.lastIndex) {
                (v.layoutParams as? LinearLayout.LayoutParams)?.marginEnd = dp(6)
            }
        }
        return r
    }

    private fun spacer(): View = View(activity).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    private fun flatButton(label: String, action: () -> Unit): TextView = text(label, 11.5f, Color.WHITE).apply {
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(9), dp(10), dp(9))
        background = rounded(0xFF23252B.toInt(), 8)
        isClickable = true
        setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false, mono: Boolean = false): TextView = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        if (mono) typeface = Typeface.MONOSPACE
    }

    private fun rounded(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun glass(color: Int, radius: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), 0x33FFFFFF)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), activity.resources.displayMetrics).toInt()

    private companion object {
        const val ACCENT = 0xFFE8803A.toInt()
    }
}

/**
 * A pill switch in Ginger's own style: no stock widget tint, 140 ms ease, accent track when on.
 * Announced as a switch so TalkBack still reports on/off.
 */
private class TogglePill(context: Context, private val accent: Int) : View(context) {
    var onToggle: ((Boolean) -> Unit)? = null
    private var checked = false
    private var position = 0f
    private var animator: ValueAnimator? = null

    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rect = RectF()
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    init {
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(dp(42f).toInt(), dp(24f).toInt())
        setOnClickListener { setChecked(!checked, true) }
    }

    fun setChecked(value: Boolean, animate: Boolean) {
        val from = position
        val to = if (value) 1f else 0f
        checked = value
        androidx.core.view.ViewCompat.setStateDescription(this, if (value) "On" else "Off")
        animator?.cancel()
        if (!animate) {
            position = to
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(from, to).apply {
            duration = 140
            addUpdateListener { position = it.animatedValue as Float; invalidate() }
            start()
        }
        onToggle?.invoke(value)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val w = width.toFloat()
        val radius = h / 2f
        track.color = blend(Color.rgb(44, 46, 54), accent, position)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, radius, radius, track)
        val margin = dp(3f)
        val knobRadius = radius - margin
        val cx = margin + knobRadius + (w - margin * 2 - knobRadius * 2) * position
        canvas.drawCircle(cx, h / 2f, knobRadius, knob)
    }

    private fun blend(from: Int, to: Int, t: Float): Int = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt(),
    )

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
