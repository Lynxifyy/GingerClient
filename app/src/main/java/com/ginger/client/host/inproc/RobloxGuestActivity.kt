package com.ginger.client.host.inproc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ginger.client.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The no-root in-process entry point.
 *
 * It is a normal activity declared in Ginger's manifest, so Android gives it a
 * valid window token. The guest host then attaches Roblox's game activity to
 * that token with Roblox's dex, resources and Application.
 */
class RobloxGuestActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "ginger-guest-boot").apply { isDaemon = true } }
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)
    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var detail: TextView
    private lateinit var percent: TextView
    private lateinit var progress: ProgressBar
    private lateinit var fill: ClipDrawable
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var logPanel: LinearLayout
    private lateinit var actions: LinearLayout
    private var guest: RobloxGuest? = null
    private var pct = 0f
    private var failed = false
    private var placeId: Long? = null
    private var fallbackLeft = 0
    private var fallbackCancelled = false
    private lateinit var stayButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()
        setContentView(buildContent())
        placeId = intent.getLongExtra(EXTRA_PLACE_ID, -1L).takeIf { it > 0 }
        val place = placeId
        io.execute { boot(place) }
    }

    private fun buildContent(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(10, 11, 15)) }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(22), dp(22), dp(22))
        }
        root.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        logPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(Color.rgb(20, 22, 27), dp(14), Color.rgb(46, 49, 58))
            visibility = View.GONE
        }
        row.addView(logPanel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = dp(18) })
        logPanel.addView(TextView(this).apply {
            text = "Launch log"
            setTextColor(Color.WHITE)
            textSize = 14f
        })
        logScroll = ScrollView(this).apply { isFillViewport = true }
        logView = TextView(this).apply {
            setTextColor(Color.rgb(190, 195, 205))
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setLineSpacing(0f, 1.12f)
            setTextIsSelectable(true)
        }
        logScroll.addView(logView)
        logPanel.addView(logScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(10) })

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        row.addView(center, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val iconFrame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.argb(90, 255, 255, 255))
            }
        }
        center.addView(iconFrame, LinearLayout.LayoutParams(dp(220), dp(220)))
        iconFrame.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.argb(150, 245, 167, 66))
            }
        }, FrameLayout.LayoutParams(dp(204), dp(204), Gravity.CENTER))
        val mark = ContextCompat.getDrawable(this, R.drawable.ginger_mark)
        val base = tinted(mark, Color.WHITE, 80)
        iconFrame.addView(ImageView(this).apply {
            setImageDrawable(base)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val fillDrawable = tinted(mark, Color.rgb(245, 167, 66), 255)
        fill = ClipDrawable(fillDrawable, Gravity.BOTTOM, ClipDrawable.VERTICAL)
        iconFrame.addView(ImageView(this).apply {
            setImageDrawable(fill)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        percent = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 26f
            gravity = Gravity.CENTER
            text = "0%"
        }
        iconFrame.addView(percent, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        title = TextView(this).apply {
            text = "Launching Roblox"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
        }
        center.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        status = TextView(this).apply {
            setTextColor(Color.rgb(180, 185, 195))
            textSize = 13f
            gravity = Gravity.CENTER
            text = "Starting in-process Roblox host…"
        }
        center.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        detail = TextView(this).apply {
            setTextColor(Color.rgb(120, 126, 138))
            textSize = 10f
            gravity = Gravity.CENTER
            text = "No root · no Shizuku · debug host"
        }
        center.addView(detail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(245, 167, 66))
        }
        center.addView(progress, LinearLayout.LayoutParams(dp(280), dp(6)).apply { topMargin = dp(18) })
        actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        actions.addView(Button(this).apply {
            setText("Copy log")
            setOnClickListener {
                cancelFallback(null)
                val clipboard = getSystemService(android.content.ClipboardManager::class.java)
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Ginger launch log", logView.text))
                Toast.makeText(this@RobloxGuestActivity, "Launch log copied", Toast.LENGTH_SHORT).show()
            }
        })
        actions.addView(Button(this).apply {
            setText("Logcat")
            setOnClickListener { cancelFallback(null); appendLogcat() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        actions.addView(Button(this).apply {
            setText("Open Roblox")
            setOnClickListener { openRobloxNormally() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        stayButton = Button(this).apply {
            setText("Stay")
            visibility = View.GONE
            setOnClickListener { cancelFallback("Auto-open cancelled") }
        }
        actions.addView(stayButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        actions.addView(Button(this).apply {
            setText("Stop")
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        center.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        return root
    }

    private fun boot(placeId: Long?) {
        step("Reading installed Roblox package", 0.02f)
        val pkg = RobloxPackage.find(this)
        if (pkg == null) {
            fail("Roblox is not installed (com.roblox.client).")
            return
        }
        val prepared = RobloxNativeLoader.prepare(this, pkg) { step(it, null) }
        if (prepared.main == null || prepared.loader == null) {
            fail("C3 failed: ${prepared.errors.firstOrNull() ?: "libroblox.so is missing"}")
            return
        }
        step("Preparing Roblox application", 0.30f)
        main.post {
            val g = RobloxGuest(
                host = this,
                pkg = pkg,
                prepared = prepared,
                onStep = { step(it, null) },
                onGate = { name, text -> showGate(name, text) },
            )
            guest = g
            runCatching { g.attach(placeId) }.onFailure { fail("C5 failed: ${it.summary()}", it) }
        }
    }

    private fun step(text: String, value: Float?) {
        if (value != null) pct = value.coerceIn(0f, 1f)
        Log.i("GingerRoblox", text)
        stage(text)
        main.post {
            status.text = text
            progress.progress = (pct * 100).toInt()
            percent.text = "${(pct * 100).toInt()}%"
            fill.level = (pct * 10000).toInt()
            log(text, pct)
        }
    }

    private fun showGate(name: String, text: String) {
        Log.i("GingerRoblox", "$name: $text")
        main.post {
            status.text = "$name: $text"
            log("$name: $text", pct)
            Toast.makeText(this, "$name: $text", Toast.LENGTH_LONG).show()
            if (name == "C6" && text.startsWith("frame captured")) {
                runCatching { File(filesDir, "inproc-stage.txt").delete() }
                pct = 1f
                progress.progress = 100
                percent.text = "100%"
                fill.level = 10000
                status.text = "In-process Roblox frame captured. Back or Stop to exit."
                detail.text = "C5 + C6 passed"
            }
        }
    }

    private fun fail(reason: String, error: Throwable? = null) {
        failed = true
        val trace = error?.fullReport()
        Log.e("GingerRoblox", "launch failed: $reason", error?.unwrapped())
        runCatching { File(filesDir, "inproc-stage.txt").delete() }
        runCatching {
            File(filesDir, "last-launch-error.txt").writeText(
                buildString {
                    appendLine("GingerClient in-process launch failed ${time.format(Date())}")
                    appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine(reason)
                    if (trace != null) appendLine(trace)
                },
            )
        }
        main.post {
            if (::title.isInitialized) title.text = "Launch failed"
            if (::status.isInitialized) status.text = reason
            if (::detail.isInitialized) detail.text = "Copy this log before closing"
            if (::logPanel.isInitialized) logPanel.visibility = View.VISIBLE
            if (::actions.isInitialized) actions.visibility = View.VISIBLE
            log("ERROR: $reason", pct, true)
            trace?.lineSequence()?.forEach { log(it, pct, true) }
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            startFallbackCountdown()
        }
    }

    /**
     * The in-process host is experimental. When it fails, open the installed Roblox the
     * normal way after a short countdown so the launch still ends in Roblox. Any tap on
     * Copy log / Logcat / Stay cancels the countdown so the log can be read.
     */
    private fun startFallbackCountdown() {
        if (!intent.getBooleanExtra(EXTRA_AUTO_FALLBACK, true) || fallbackCancelled || isFinishing) return
        if (!::stayButton.isInitialized) return
        fallbackLeft = FALLBACK_SECONDS
        stayButton.visibility = View.VISIBLE
        val tick = object : Runnable {
            override fun run() {
                if (fallbackCancelled || isFinishing) return
                if (fallbackLeft <= 0) { openRobloxNormally(); return }
                if (::detail.isInitialized) detail.text = "Opening Roblox normally in ${fallbackLeft}s · tap Stay to read the log"
                fallbackLeft--
                main.postDelayed(this, 1000)
            }
        }
        main.post(tick)
    }

    private fun cancelFallback(message: String?) {
        if (fallbackCancelled) return
        fallbackCancelled = true
        if (::stayButton.isInitialized) stayButton.visibility = View.GONE
        if (message != null && ::detail.isInitialized) detail.text = message
    }

    /** Launch the installed Roblox app through its normal entry point (deep link when a place is set). */
    private fun openRobloxNormally() {
        cancelFallback(null)
        // The guest changed ActivityThread's bound identity; put it back before starting
        // another activity from this process.
        runCatching { guest?.destroy() }
        guest = null
        val place = placeId
        val link = place?.let {
            Intent(Intent.ACTION_VIEW, Uri.parse("roblox://placeId=$it")).setPackage(RobloxPackage.PACKAGE)
                .takeIf { i -> i.resolveActivity(packageManager) != null }
        }
        val launch = link ?: packageManager.getLaunchIntentForPackage(RobloxPackage.PACKAGE)
        if (launch == null) {
            Toast.makeText(this, "Roblox launch intent unavailable", Toast.LENGTH_LONG).show()
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { startActivity(launch) }
            .onSuccess { finish() }
            .onFailure { Toast.makeText(this, "Could not start Roblox: ${it.summary()}", Toast.LENGTH_LONG).show() }
    }

    private fun appendLogcat() {
        io.execute {
            val text = runCatching {
                val process = ProcessBuilder("logcat", "-d", "-t", "400")
                    .redirectErrorStream(true)
                    .start()
                process.inputStream.bufferedReader().readText().takeLast(16000)
                    .ifBlank { "(logcat returned nothing: this device hides it from apps. Use: adb logcat -s GingerRoblox AndroidRuntime DEBUG libc)" }
            }.getOrElse { "logcat unavailable: ${it.summary()}" }
            main.post {
                logView.append("\n--- logcat (own UID only) ---\n$text\n")
                logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
            }
        }
    }

    private fun stage(text: String) {
        runCatching { File(filesDir, "inproc-stage.txt").writeText(text) }
    }

    private fun log(text: String, value: Float, error: Boolean = false) {
        if (!::logView.isInitialized) return
        val p = "${(value * 100).toInt().coerceIn(0, 100).toString().padStart(3)}%"
        logView.append("${time.format(Date())}  $p  $text\n")
        if (error) logView.setTextColor(Color.rgb(255, 120, 120))
        logView.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun tinted(source: Drawable?, color: Int, alpha: Int): Drawable? {
        val d = source?.constantState?.newDrawable(resources)?.mutate() ?: return null
        DrawableCompat.setTint(d, color)
        d.alpha = alpha
        return d
    }

    private fun rounded(color: Int, radius: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radius.toFloat()
        setColor(color)
        setStroke(1, stroke)
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
        guest?.resume()
    }

    override fun onPause() {
        guest?.pause()
        super.onPause()
    }

    override fun onStop() {
        guest?.stop()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onDestroy() {
        guest?.destroy()
        guest = null
        io.shutdownNow()
        if (!failed) runCatching { File(filesDir, "inproc-stage.txt").delete() }
        super.onDestroy()
    }

    override fun onBackPressed() {
        finish()
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val EXTRA_PLACE_ID = "ginger.roblox.place"
        const val EXTRA_AUTO_FALLBACK = "ginger.roblox.autofallback"
        private const val FALLBACK_SECONDS = 10

        fun intent(context: Context, placeId: Long?): Intent =
            Intent(context, RobloxGuestActivity::class.java).apply {
                putExtra(EXTRA_PLACE_ID, placeId ?: -1L)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        fun start(context: Context, placeId: Long?): Boolean =
            runCatching { context.startActivity(intent(context, placeId)); true }.getOrDefault(false)
    }
}
