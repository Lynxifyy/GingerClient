package com.ginger.client.host.inproc

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.ginger.client.data.Settings
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Roblox reads `ClientAppSettings.json` from `getFilesDir()/exe/ClientSettings`.
 * In the guest that is Ginger's files directory, so the host can hand the engine
 * a real performance configuration before `libroblox.so` starts.
 *
 * Only documented FastFlags that affect frame pacing, quality and texture memory
 * are written. Anti-cheat, security and identity flags are deliberately untouched.
 */
object RobloxClientSettings {
    private const val TAG = "GingerRoblox"

    fun install(context: Context, settings: Settings): File {
        val dir = File(context.filesDir, "exe/ClientSettings").apply { mkdirs() }
        val out = File(dir, "ClientAppSettings.json")
        val flags = JSONObject()
        flags.put("DFIntTaskSchedulerTargetFps", if (settings.fpsUnlock) 240 else settings.fpsCap)
        flags.put("FFlagTaskSchedulerBlockingWait", false)
        flags.put("DFIntDebugFRMQualityLevelOverride", qualityLevel(settings.quality))
        flags.put("DFIntTextureQualityOverride", textureLevel(settings.quality))
        flags.put("FIntRenderShadowIntensity", if (settings.shaders) 0.35 else 0.0)
        flags.put("FFlagDisablePostFx", !settings.shaders)
        flags.put("FFlagDebugDisplayFPS", true)
        flags.put("DFIntMaxFrameBufferSize", 4)
        val text = flags.toString(2)
        val temp = File(dir, "ClientAppSettings.json.part")
        temp.writeText(text)
        if (!temp.renameTo(out)) {
            temp.copyTo(out, overwrite = true)
            temp.delete()
        }
        Log.i(TAG, "ClientSettings ${out.absolutePath} (${text.length} bytes)")
        writeLegacy(text)
        return out
    }

    /**
     * Roblox still reads `/data/local/tmp/ClientAppSettings.json` before the native
     * settings cache. Only the shell UID can write there, so use root or Shizuku when
     * either is available; otherwise the files-dir copy above remains the safe fallback.
     */
    private fun writeLegacy(text: String) {
        val bytes = text.toByteArray()
        if (runCatching { viaSu(bytes) }.getOrDefault(false)) {
            Log.i(TAG, "ClientSettings legacy flags written via su")
            return
        }
        if (runCatching { viaShizuku(bytes) }.getOrDefault(false)) {
            Log.i(TAG, "ClientSettings legacy flags written via Shizuku")
            return
        }
        Log.i(TAG, "ClientSettings legacy flags unavailable (no root or Shizuku)")
    }

    private fun viaSu(bytes: ByteArray): Boolean {
        val su = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/data/local/su")
            .firstOrNull { File(it).exists() } ?: return false
        val process = ProcessBuilder(su, "-c", "cat > /data/local/tmp/ClientAppSettings.json")
            .redirectErrorStream(true).start()
        process.outputStream.use { it.write(bytes) }
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return false
        }
        return process.exitValue() == 0
    }

    private fun viaShizuku(bytes: ByteArray): Boolean {
        if (!Shizuku.pingBinder()) return false
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return false
        // Shizuku exposes newProcess as a private helper in current releases. Reflection keeps
        // this optional path working across the 13.x/14.x API without a second AIDL service.
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java,
        ).apply { isAccessible = true }
        val process = method.invoke(
            null,
            arrayOf("sh", "-c", "cat > /data/local/tmp/ClientAppSettings.json"),
            null,
            null,
        ) as Process
        process.outputStream.use { it.write(bytes) }
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return false
        }
        return process.exitValue() == 0
    }

    private fun qualityLevel(quality: String): Int = when (quality) {
        "Potato" -> 1
        "Low" -> 3
        "Balanced" -> 6
        else -> 10
    }

    private fun textureLevel(quality: String): Int = when (quality) {
        "Potato" -> 0
        "Low" -> 1
        "Balanced" -> 2
        else -> 3
    }
}
