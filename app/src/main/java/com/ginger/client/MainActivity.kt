package com.ginger.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.shell.GingerApp
import com.ginger.client.ui.shell.applyImmersive

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        state = AppState(this)
        intent?.getStringExtra("ginger.tab")?.let { name ->
            runCatching { com.ginger.client.ui.shell.Tab.valueOf(name) }.getOrNull()?.let(state::go)
        }
        applyImmersive(state.settings.fullscreen)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0x61)
        }
        setContent {
            GingerApp(state)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("ginger.tab")?.let { name ->
            runCatching { com.ginger.client.ui.shell.Tab.valueOf(name) }.getOrNull()?.let(state::go)
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersive(state.settings.fullscreen)
        state.setFrameReporting(true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive(state.settings.fullscreen)
    }

    override fun onPause() {
        state.setFrameReporting(false)
        // Whatever the debounced writer still holds goes to disk now: this process may
        // not be resumed again.
        state.settingsRepo.flush()
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) state.shutdown()
        super.onDestroy()
    }
}
