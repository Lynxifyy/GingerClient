package com.ginger.client.host.inproc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * The real, no-root in-process entry point.
 *
 * It is a normal activity declared in Ginger's manifest, so Android gives it a
 * valid window token. The guest host then attaches Roblox's game activity to
 * that token with Roblox's dex, resources and Application.
 */
class RobloxGuestActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "ginger-guest-boot").apply { isDaemon = true } }
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private var guest: RobloxGuest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            text = "Starting in-process Roblox host…"
            gravity = Gravity.CENTER
        }
        progress = ProgressBar(this).apply { isIndeterminate = true }
        val stop = Button(this).apply {
            text = "Stop"
            setOnClickListener { finish() }
        }
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(progress, LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(18); gravity = Gravity.CENTER })
        column.addView(stop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18); gravity = Gravity.CENTER })
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        val placeId = intent.getLongExtra(EXTRA_PLACE_ID, -1L).takeIf { it > 0 }
        io.execute { boot(placeId) }
    }

    private fun boot(placeId: Long?) {
        step("Reading installed Roblox package")
        val pkg = RobloxPackage.find(this)
        if (pkg == null) {
            fail("Roblox is not installed (com.roblox.client).")
            return
        }
        step("Extracting ${pkg.abi} libraries")
        val load = RobloxNativeLoader.load(this, pkg)
        if (!load.mainLoaded) {
            fail("C3 failed: ${load.errors.firstOrNull() ?: "libroblox.so did not load"}")
            return
        }
        step("C3 passed: libroblox.so mapped")
        main.post {
            val g = RobloxGuest(
                host = this,
                pkg = pkg,
                load = load,
                onStep = { step(it) },
                onGate = { name, detail -> showGate(name, detail) },
            )
            guest = g
            runCatching { g.attach(placeId) }.onFailure { fail("C5 failed: ${it.message}") }
        }
    }

    private fun step(text: String) {
        main.post {
            status.text = text
            progress.visibility = ProgressBar.VISIBLE
        }
    }

    private fun showGate(name: String, detail: String) {
        main.post {
            status.text = "$name: $detail"
            Toast.makeText(this, "$name: $detail", Toast.LENGTH_LONG).show()
            if (name == "C6" && detail.startsWith("frame captured")) {
                progress.visibility = ProgressBar.GONE
                status.text = "In-process Roblox frame captured. Back or Stop to exit."
            }
        }
    }

    private fun fail(reason: String) {
        main.post {
            status.text = reason
            progress.visibility = ProgressBar.GONE
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        guest?.destroy()
        guest = null
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onBackPressed() {
        finish()
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val EXTRA_PLACE_ID = "ginger.roblox.place"

        fun intent(context: Context, placeId: Long?): Intent =
            Intent(context, RobloxGuestActivity::class.java).apply {
                putExtra(EXTRA_PLACE_ID, placeId ?: -1L)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        fun start(context: Context, placeId: Long?): Boolean =
            runCatching { context.startActivity(intent(context, placeId)); true }.getOrDefault(false)
    }
}
