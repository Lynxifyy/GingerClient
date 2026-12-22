package com.ginger.client.host.inproc

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * Roblox's renderer opens shader packs from `getDir("assets")`, not from the
 * AssetManager. An installed Roblox package has that directory populated by its
 * own first-run unpacker; the guest Application never runs that unpacker because
 * it does not own the install.
 *
 * The shader pack and the small config/font set are copied before the guest starts
 * so the first frame is not blocked on the 37 MB of optional avatar content. The
 * rest streams in on a daemon thread and every file is published with a rename, so
 * a killed process never leaves a half-written asset behind.
 */
object RobloxAssets {
    private const val TAG = "GingerRoblox"
    private const val READY = "ginger-assets-v1"
    private const val SHADERS_READY = "ginger-shaders-v1"
    private const val ASSETS_READY = "ginger-assets-complete-v1"
    private val streaming = AtomicBoolean(false)
    private val copyLock = Any()

    fun ensure(context: Context, pkg: RobloxPackage, onProgress: (String) -> Unit = {}): File {
        val root = File(context.filesDir, "roblox_guest/app_assets").apply { mkdirs() }
        val shader = root.resolve("shaders/shaders_glsles3.pack")
        if (root.resolve(READY).isFile && shader.isFile) {
            onProgress("Using unpacked Roblox assets")
            return root
        }
        if (root.resolve(SHADERS_READY).isFile && shader.isFile) {
            onProgress("Using unpacked Roblox assets")
            streamRest(root, pkg, onProgress)
            return root
        }

        onProgress("Unpacking Roblox shaders")
        val entries = collect(pkg)
        val priority = entries.filter { rank(it.name) <= 1 }.sortedBy { rank(it.name) }
        copy(root, pkg, priority, onProgress)
        root.resolve(SHADERS_READY).writeText("ready")
        onProgress("Unpacked Roblox shaders and UI assets")
        streamRest(root, pkg, onProgress)
        return root
    }

    private fun streamRest(root: File, pkg: RobloxPackage, onProgress: (String) -> Unit) {
        if (root.resolve(ASSETS_READY).isFile) return
        if (!streaming.compareAndSet(false, true)) return
        Thread({
            try {
                val entries = collect(pkg).filter { rank(it.name) >= 2 }.sortedBy { rank(it.name) }
                copy(root, pkg, entries, onProgress)
                root.resolve(ASSETS_READY).writeText("ready")
                onProgress("Roblox assets complete")
            } catch (t: Throwable) {
                Log.w(TAG, "background asset unpack stopped: ${t.message}")
            } finally {
                streaming.set(false)
            }
        }, "ginger-roblox-assets").apply { isDaemon = true; start() }
    }

    private fun collect(pkg: RobloxPackage): List<AssetEntry> {
        val out = ArrayList<AssetEntry>(1024)
        pkg.apks.forEach { apk ->
            runCatching {
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence()
                        .filter { !it.isDirectory && it.name.startsWith("assets/") }
                        .filterNot { it.name.startsWith("assets/dexopt/") }
                        .forEach { out += AssetEntry(apk, it.name, it.size) }
                }
            }.onFailure { Log.w(TAG, "asset index failed for ${apk.name}: ${it.message}") }
        }
        return out
    }

    private fun copy(root: File, pkg: RobloxPackage, entries: List<AssetEntry>, onProgress: (String) -> Unit) {
        var done = 0
        entries.groupBy { it.apk }.forEach { (apk, list) ->
            runCatching {
                ZipFile(apk).use { zip ->
                    for (entry in list) {
                        val out = File(root, entry.name.removePrefix("assets/"))
                        if (out.isFile && out.length() == entry.size) { done++; continue }
                        synchronized(copyLock) {
                            if (out.isFile && out.length() == entry.size) return@synchronized
                            out.parentFile?.mkdirs()
                            val temp = File(out.parentFile, out.name + ".part")
                            runCatching {
                                val ze = zip.getEntry(entry.name) ?: return@runCatching
                                zip.getInputStream(ze).use { input ->
                                    FileOutputStream(temp).use { output ->
                                        val buffer = ByteArray(256 * 1024)
                                        while (true) {
                                            val read = input.read(buffer)
                                            if (read < 0) break
                                            output.write(buffer, 0, read)
                                        }
                                    }
                                }
                                if (!temp.renameTo(out)) {
                                    temp.copyTo(out, overwrite = true)
                                    temp.delete()
                                }
                            }.onFailure { Log.w(TAG, "asset ${entry.name}: ${it.message}") }
                        }
                        done++
                        if (done % 64 == 0) onProgress("Unpacking Roblox assets ($done/${entries.size})")
                    }
                }
            }.onFailure { Log.w(TAG, "asset pass failed for ${apk.name}: ${it.message}") }
        }
    }

    private fun rank(name: String): Int = when {
        name == "assets/shaders/shaders_glsles3.pack" -> 0
        name.startsWith("assets/content/configs/") -> 1
        name.startsWith("assets/content/fonts/") -> 1
        name.startsWith("assets/content/localization/") -> 1
        name.startsWith("assets/content/guac/") -> 1
        name.startsWith("assets/fonts/") -> 1
        name.startsWith("assets/android/fonts/") -> 1
        name.startsWith("assets/content/textures/") -> 1
        name.startsWith("assets/shaders/") -> 2
        name.startsWith("assets/content/models/") -> 2
        name.startsWith("assets/content/avatar/") -> 3
        name.startsWith("assets/content/sky/") -> 3
        name.startsWith("assets/android/") -> 3
        name.startsWith("assets/ExtraContent/") -> 5
        else -> 4
    }

    private data class AssetEntry(val apk: File, val name: String, val size: Long)
}
