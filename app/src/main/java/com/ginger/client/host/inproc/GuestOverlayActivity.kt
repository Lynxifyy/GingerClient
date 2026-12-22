package com.ginger.client.host.inproc

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.ginger.client.MainActivity
import com.ginger.client.ui.shell.Tab

/**
 * Transparent activity that hosts the mod menu over a game running in Roblox's own app.
 *
 * It uses the same [GuestModMenu] the in-process host builds, so both launch modes expose
 * identical controls. Roblox keeps running behind the panel; closing it returns to the game.
 */
class GuestOverlayActivity : ComponentActivity() {
    private var menu: GuestModMenu? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // setDimAmount does nothing without the flag that selects the dim layer, so the panel
        // used to sit on an undimmed game.
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.55f)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        // Back closes the panel first; only a second press leaves the overlay. Roblox keeps
        // running either way because the overlay is a separate task root.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (menu?.isOpen() == true) menu?.closeFromHost() else finish()
            }
        })

        val root = FrameLayout(this)
        setContentView(root)
        menu = GuestModMenu(
            activity = this,
            anchor = root,
            onOpenLog = { openApp(Tab.Launch) },
            onOpenLogcat = { openApp(Tab.Settings) },
            onOpenRoblox = { openApp(Tab.Launch) },
            onExit = { finish() },
            showLauncherButton = false,
            openOnStart = true,
        ).also { it.install() }
    }

    private fun openApp(tab: Tab) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra("ginger.tab", tab.name),
        )
        finish()
    }

    override fun onDestroy() {
        menu?.destroy()
        menu = null
        super.onDestroy()
    }
}
