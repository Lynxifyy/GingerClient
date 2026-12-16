package com.ginger.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ginger.client.ui.shell.AppState
import com.ginger.client.ui.shell.GingerApp

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = AppState(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0x61)
        }
        setContent {
            GingerApp(state)
        }
    }

    override fun onResume() {
        super.onResume()
        state.setFrameReporting(true)
    }

    override fun onPause() {
        state.setFrameReporting(false)
        super.onPause()
    }

    override fun onDestroy() {
        if (isFinishing) state.shutdown()
        super.onDestroy()
    }
}
