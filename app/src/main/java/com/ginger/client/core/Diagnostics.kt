package com.ginger.client.core

import android.content.Context
import android.os.Build
import com.ginger.client.data.ModuleStore
import com.ginger.client.host.inproc.RobloxLink

/**
 * A snapshot of what the app can actually observe. Every line is read from the device, the
 * installed Roblox package or the native engine; nothing here is a hard-coded claim.
 */
object Diagnostics {
    fun summary(context: Context, engine: Engine): String = buildString {
        appendLine("GingerClient diagnostics")
        appendLine("time        ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}")
        appendLine("package     ${context.packageName} v${versionName(context)} (${versionCode(context)})")
        appendLine("device      ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("android     ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ${Build.SUPPORTED_ABIS.joinToString()}")
        appendLine("roblox      ${robloxVersion(context)}")
        appendLine("join link   ${RobloxLink.joinIntent(0).data?.toString()?.replace("0", "<placeId>")}")
        appendLine("overlay     ${android.provider.Settings.canDrawOverlays(context)}")
        appendLine("modules     ${runCatching { ModuleStore(context).all().size }.getOrDefault(0)} installed")
        appendLine("native      ${if (NativeBridge.available) "loaded" else "not built"}")
        appendLine("engine      ${engine.buildInfo().lineSequence().joinToString(" | ").take(300)}")
        val s = engine.stats.value
        appendLine("stats       fps=${"%.1f".format(s.fps)} frame=${"%.2f".format(s.frameMs)}ms p95=${"%.2f".format(s.p95Ms)}ms")
        appendLine("            scale=${"%.2f".format(s.resolutionScale)} cap=${s.fpsCap} tier=${s.qualityTier} thermal=${s.thermal}")
        appendLine("            jitter=${"%.2f".format(s.jitterMs)}ms smoothness=${s.smoothness} tasks=${s.tasks} errors=${s.errors}")
        append("log         ").append(engine.log.value.lineSequence().toList().takeLast(6).joinToString("\n            "))
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("?")

    private fun versionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)

    private fun robloxVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(RobloxLink.PACKAGE, 0)
        "${info.versionName} (${info.applicationInfo?.nativeLibraryDir?.let { "native" } ?: "?"})"
    }.getOrDefault("not installed")
}
