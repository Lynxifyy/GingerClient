package com.ginger.client.host.inproc

import android.content.Context
import com.ginger.client.core.NativeBridge
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

data class NativeLoadReport(
    val abi: String,
    val libDir: File?,
    val extracted: List<String>,
    val mapped: List<String>,
    val mainLoaded: Boolean,
    val errors: List<String>,
    val loader: ClassLoader? = null,
) {
    val gate: String get() = when {
        mainLoaded -> "C3 passed: libroblox.so is mapped and JNI_OnLoad ran"
        mapped.isNotEmpty() -> "C3 partial: dependencies mapped, libroblox.so did not load"
        else -> "C3 failed: no library could be mapped"
    }
}

/**
 * Extracts the ABI split's native libraries and maps them in dependency order.
 * This is the same shape CaramelClient uses for Bedrock: extract, dlopen the
 * dependencies globally, then System.load the main library so its JNI_OnLoad runs.
 */
object RobloxNativeLoader {
    @Volatile private var cached: NativeLoadReport? = null

    fun load(context: Context, pkg: RobloxPackage, onProgress: (String) -> Unit = {}): NativeLoadReport {
        cached?.takeIf { it.abi == pkg.abi && it.libDir?.path?.contains("/${pkg.versionCode}/") == true }?.let {
            onProgress("Reusing cached ${pkg.abi} libraries")
            return it
        }
        val errors = mutableListOf<String>()
        if (!NativeBridge.available) {
            return NativeLoadReport(pkg.abi, null, emptyList(), emptyList(), false, listOf("libginger.so is not loaded"))
        }
        onProgress("Extracting ${pkg.abi} libraries")
        val dir = extract(context, pkg, errors)
        val libs = dir?.listFiles { f -> f.isFile && f.name.endsWith(".so") }?.sortedBy { it.name }.orEmpty()
        val main = libs.firstOrNull { it.name == "libroblox.so" }
        if (main == null) {
            errors += "libroblox.so is not in ${pkg.abi} split"
            return NativeLoadReport(pkg.abi, dir, libs.map { it.name }, emptyList(), false, errors)
        }
        val mapped = mutableListOf<String>()
        libs.filter { it != main }.sortedBy { order(it.name) }.forEach { lib ->
            onProgress("Mapping ${lib.name}")
            val err = runCatching { NativeBridge.nativeDlopenGlobal(lib.absolutePath) }.getOrElse { it.message ?: "dlopen failed" }
            if (err == null) mapped += lib.name else errors += "${lib.name}: $err"
        }
        onProgress("Creating Roblox class loader")
        val combined = runCatching { RobloxClassLoader.create(context, pkg, dir) }.getOrElse {
            errors += "combined class loader: ${it.message}"; null
        }
        val loader = combined?.loader
        var mainLoaded = false
        if (combined != null) {
            onProgress("Loading libroblox.so")
            runCatching { RobloxClassLoader.load(combined.loader, combined.bridge, main.absolutePath) }
                .onSuccess { mainLoaded = true }
                .onFailure {
                    if (it.message?.contains("already loaded", ignoreCase = true) == true) mainLoaded = true
                    else errors += "RobloxLoaderBridge.load: ${it.message}"
                }
        }
        if (!mainLoaded) {
            errors += "The combined Roblox class loader is required; System.load would bind JNI to Ginger's dex."
        }
        return NativeLoadReport(pkg.abi, dir, libs.map { it.name }, mapped, mainLoaded, errors, loader)
            .also { if (mainLoaded) cached = it }
    }

    private fun order(name: String): Int = when (name) {
        "libc++_shared.so" -> 0
        "libfmod.so" -> 1
        "libcurl.so" -> 2
        "libsentry.so" -> 3
        "libsignal.so" -> 4
        "libnativehelper.so" -> 5
        "libroblox.so" -> 99
        else -> 10
    }

    private fun extract(context: Context, pkg: RobloxPackage, errors: MutableList<String>): File? {
        val dir = File(context.filesDir, "roblox/${pkg.versionCode}/${pkg.abi}").apply { mkdirs() }
        val prefix = "lib/${pkg.abi}/"
        pkg.apks.forEach { apk ->
            runCatching {
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(prefix) && it.name.endsWith(".so") }.forEach { entry ->
                        val out = File(dir, entry.name.removePrefix(prefix))
                        if (!out.isFile || out.length() != entry.size) {
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(out).use { output -> input.copyTo(output) }
                            }
                            out.setExecutable(true)
                        }
                    }
                }
            }.onFailure { errors += "${apk.name}: ${it.message}" }
        }
        return dir.takeIf { it.isDirectory }
    }
}
