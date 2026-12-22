package com.ginger.client.host.inproc

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ginger.client.host.inproc.launch.GingerFillView
import com.ginger.client.host.inproc.launch.LP
import com.ginger.client.host.inproc.launch.LaunchLogScreen
import com.ginger.client.host.inproc.launch.LaunchLogStore
import com.ginger.client.host.inproc.launch.LaunchLoadingScreen
import com.ginger.client.host.inproc.launch.LaunchText
import com.ginger.client.host.inproc.launch.LogLevel
import com.ginger.client.host.inproc.launch.MiniLogcat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The no-root in-process entry point.
 *
 * It is a normal activity declared in Ginger's manifest, so Android gives it a valid
 * window token. The guest host then attaches Roblox's game activity to that token with
 * Roblox's dex, resources and Application.
 *
 * This class only coordinates. What the user sees lives in `host.inproc.launch`:
 *  - [LaunchLoadingScreen]  the outlined ginger that fills as the launch progresses
 *  - [LaunchLogScreen]      the structured log, result summary and actions
 *  - [MiniLogcat]           a floating live logcat panel
 */
class RobloxGuestActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "ginger-guest-boot").apply { isDaemon = true } }
    private val stamp = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val store = LaunchLogStore()
    private lateinit var loading: LaunchLoadingScreen
    private lateinit var logScreen: LaunchLogScreen
    private lateinit var mini: MiniLogcat

    private var guest: RobloxGuest? = null
    private var modMenu: GuestModMenu? = null
    @Volatile private var pct = 0f
    private var failed = false
    private var logVisible = false
    private var placeId: Long? = null
    private var pkg: RobloxPackage? = null
    private var fallbackLeft = 0
    private var fallbackCancelled = false
    private var lastBackAt = 0L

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
        val root = FrameLayout(this).apply { setBackgroundColor(LP.BG_DEEP) }

        loading = LaunchLoadingScreen(this).apply {
            onOpenLog = { showLog(true) }
            onOpenLogcat = { mini.open() }
            onOpenRoblox = { openRobloxNormally() }
        }

        logScreen = LaunchLogScreen(this, store).apply {
            visibility = View.GONE
            setHeader("Launch log", "Roblox · in-process host")
            setStatus(LaunchLogScreen.Status.RUNNING, "Launching Roblox", "Starting the in-process host…", null)
            setFacts(deviceFacts(null))
            onBack = { showLog(false) }
            onCopy = { cancelFallback(); copyLog() }
            onShare = { cancelFallback(); shareLog() }
            onSave = { cancelFallback(); saveLog() }
            onLogcat = { cancelFallback(); mini.open() }
            onOpenRoblox = { openRobloxNormally() }
            onStay = { cancelFallback() }
            onClose = { finish() }
        }

        mini = MiniLogcat(this) {
            store.snapshot().map { e -> "${store.time(e)}  ${e.tag.orEmpty().padEnd(4)}  ${e.message}" }
        }

        root.addView(loading, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(logScreen, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(mini, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        return root
    }

    // ------------------------------------------------------------------ boot

    private fun boot(placeId: Long?) {
        step("Reading installed Roblox package", 0.02f)
        val found = RobloxPackage.find(this)
        if (found == null) {
            fail("Roblox is not installed (com.roblox.client).")
            return
        }
        pkg = found
        main.post {
            logScreen.setHeader("Launch log", found.label)
            logScreen.setFacts(deviceFacts(found))
        }
        val prepared = RobloxNativeLoader.prepare(this, found) { step(it, null) }
        if (prepared.main == null || prepared.loader == null) {
            fail("C3 failed: ${prepared.errors.firstOrNull() ?: "libroblox.so is missing"}")
            return
        }
        RobloxAssets.ensure(this, found) { step(it, null) }
        runCatching { RobloxClientSettings.install(this, com.ginger.client.data.SettingsRepository(this).settings.value) }
            .onFailure { Log.w("GingerRoblox", "ClientSettings write failed: ${it.message}") }
        step("Preparing Roblox application", 0.30f)
        main.post {
            val g = RobloxGuest(
                host = this,
                pkg = found,
                prepared = prepared,
                onStep = { step(it, null) },
                onGate = { name, text -> showGate(name, text) },
            )
            guest = g
            runCatching { g.attach(placeId) }
                .onSuccess { installModMenu(g) }
                .onFailure { fail("C5 failed: ${it.summary()}", it) }
        }
    }

    private fun installModMenu(g: RobloxGuest) {
        if (!com.ginger.client.data.SettingsRepository(this).settings.value.modMenu) return
        val decor = g.decorView()
        val anchor = (decor as? android.view.ViewGroup)
            ?: findViewById<android.view.ViewGroup>(android.R.id.content)
            ?: return
        modMenu = GuestModMenu(
            activity = this,
            anchor = anchor,
            onOpenLog = { showLog(true) },
            onOpenLogcat = { mini.open() },
            onOpenRoblox = { openRobloxNormally() },
            onExit = { finish() },
            onPauseGame = { g.pause() },
            onResumeGame = { g.resume() },
            gameView = { g.decorView() },
        ).also { it.install() }
    }

    /** Safe from any thread. */
    private fun step(text: String, value: Float?) {
        if (value != null) pct = value.coerceIn(0f, 1f)
        Log.i("GingerRoblox", text)
        stage(text)
        val snapshot = pct
        val friendly = LaunchText.friendly(text)
        main.post {
            loading.setProgress(snapshot)
            loading.setStatus(friendly)
            logScreen.setProgress((snapshot * 100).toInt())
            store.add(text, (snapshot * 100).toInt())
        }
    }

    private fun showGate(name: String, text: String) {
        Log.i("GingerRoblox", "$name: $text")
        main.post {
            val line = "$name: $text"
            store.add(line, (pct * 100).toInt())
            if (name == "C6" && text.startsWith("frame captured")) {
                runCatching { File(filesDir, "inproc-stage.txt").delete() }
                pct = 1f
                loading.setProgress(1f)
                loading.setState(GingerFillView.State.DONE)
                loading.setStatus("In-process Roblox frame captured. Back or Stop to exit.")
                logScreen.setProgress(100)
                logScreen.setStatus(LaunchLogScreen.Status.READY, "Roblox is running", "A real frame was captured from the hosted game.", null)
            }
        }
    }

    // ------------------------------------------------------------------ failure

    private fun fail(reason: String, error: Throwable? = null) {
        failed = true
        val trace = error?.fullReport()
        Log.e("GingerRoblox", "launch failed: $reason", error?.unwrapped())
        runCatching { File(filesDir, "inproc-stage.txt").delete() }
        runCatching {
            File(filesDir, "last-launch-error.txt").writeText(
                buildString {
                    appendLine("GingerClient in-process launch failed ${stamp.format(Date())}")
                    appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine(reason)
                    if (trace != null) appendLine(trace)
                },
            )
        }
        main.post {
            val percent = (pct * 100).toInt()
            store.add(reason, percent, LogLevel.ERROR)
            trace?.lineSequence()?.forEach { store.add(it, percent, LogLevel.ERROR, trace = true) }
            loading.setState(GingerFillView.State.FAILED)
            loading.setStatus(reason)
            logScreen.setStatus(LaunchLogScreen.Status.FAILED, "Launch failed", reason, trace)
            showLog(true)
            startFallbackCountdown()
        }
    }

    /**
     * The in-process host is experimental. When it fails, open the installed Roblox the
     * normal way after a short countdown so the launch still ends in Roblox. Any tap on
     * Copy / Share / Save / Logcat / Stay cancels the countdown so the log can be read.
     */
    private fun startFallbackCountdown() {
        if (!intent.getBooleanExtra(EXTRA_AUTO_FALLBACK, true) || fallbackCancelled || isFinishing) return
        fallbackLeft = FALLBACK_SECONDS
        val tick = object : Runnable {
            override fun run() {
                if (fallbackCancelled || isFinishing) return
                if (fallbackLeft <= 0) { openRobloxNormally(); return }
                loading.setFallbackSeconds(fallbackLeft)
                logScreen.setFallback(fallbackLeft)
                fallbackLeft--
                main.postDelayed(this, 1000)
            }
        }
        main.post(tick)
    }

    private fun cancelFallback() {
        if (fallbackCancelled) return
        fallbackCancelled = true
        loading.setFallbackSeconds(null)
        logScreen.setFallback(null)
    }

    /** Launch the installed Roblox app through its normal entry point (deep link when a place is set). */
    private fun openRobloxNormally() {
        cancelFallback()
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

    // ------------------------------------------------------------------ log actions

    private fun deviceFacts(p: RobloxPackage?): List<Pair<String, String>> = buildList {
        add("Device" to "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        add("Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (p != null) {
            add("Roblox" to "${p.versionName} (${p.versionCode})")
            add("ABI" to p.abi)
        }
    }

    private fun logText(): String {
        val header = buildList {
            add("GingerClient launch log")
            deviceFacts(pkg).forEach { (k, v) -> add("$k: $v") }
        }
        return store.plainText(header)
    }

    private fun copyLog() {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Ginger launch log", logText()))
        Toast.makeText(this, "Launch log copied", Toast.LENGTH_SHORT).show()
    }

    private fun shareLog() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "GingerClient launch log")
            putExtra(Intent.EXTRA_TEXT, logText())
        }
        runCatching { startActivity(Intent.createChooser(send, "Share launch log")) }
            .onFailure { Toast.makeText(this, "Nothing can share text here", Toast.LENGTH_SHORT).show() }
    }

    private fun saveLog() {
        val dir = (getExternalFilesDir(null) ?: filesDir).resolve("launch-logs").apply { mkdirs() }
        val file = File(dir, "launch-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt")
        runCatching { file.writeText(logText()) }
            .onSuccess { Toast.makeText(this, "Saved ${file.absolutePath}", Toast.LENGTH_LONG).show() }
            .onFailure { Toast.makeText(this, "Could not save: ${it.summary()}", Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------------ screens

    private fun showLog(show: Boolean) {
        if (show == logVisible) return
        logVisible = show
        if (show) {
            logScreen.alpha = 0f
            logScreen.visibility = View.VISIBLE
            logScreen.animate().alpha(1f).setDuration(180).start()
        } else {
            logScreen.animate().alpha(0f).setDuration(140).withEndAction { if (!logVisible) logScreen.visibility = View.GONE }.start()
        }
    }

    private fun stage(text: String) {
        runCatching { File(filesDir, "inproc-stage.txt").writeText(text) }
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // Without SHORT_EDGES the window is letterboxed away from the notch in landscape
        // and the game draws into a smaller rect than the display.
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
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
        main.removeCallbacksAndMessages(null)
        modMenu?.destroy()
        modMenu = null
        guest?.destroy()
        guest = null
        io.shutdownNow()
        if (!failed) runCatching { File(filesDir, "inproc-stage.txt").delete() }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            modMenu?.isOpen() == true -> modMenu?.closeFromHost()
            mini.isOpen -> mini.close()
            logVisible -> showLog(false)
            else -> {
                // Back belongs to the game first: Roblox answers it with its own leave
                // flow. A second press inside two seconds closes the host.
                val now = SystemClock.elapsedRealtime()
                val guestTookIt = guest?.back() == true
                if (guestTookIt && now - lastBackAt > 2000) {
                    lastBackAt = now
                    Toast.makeText(this, "Back sent to Roblox. Press back again to exit Ginger.", Toast.LENGTH_SHORT).show()
                } else {
                    finish()
                }
            }
        }
    }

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
