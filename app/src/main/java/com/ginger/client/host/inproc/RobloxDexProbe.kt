package com.ginger.client.host.inproc

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File

data class DexProbeReport(
    val classes: Map<String, Boolean>,
    val chains: Map<String, List<String>>,
    val error: String?,
) {
    val found: List<String> get() = classes.filterValues { it }.keys.toList()
    val missing: List<String> get() = classes.filterValues { !it }.keys.toList()
    val gate: String get() = when {
        error != null -> "C4 failed: $error"
        found.isEmpty() -> "C4 failed: no launcher class resolved"
        else -> "C4 partial: ${found.size} class(es) resolved, ${missing.size} missing"
    }
}

/** Loads Roblox's dex without launching it, so the first missing Java class is named. */
object RobloxDexProbe {
    private val candidates = listOf(
        "com.roblox.client.startup.ActivitySplash",
        "com.roblox.client.startup.MainGameActivity",
        "com.roblox.client.ActivityNativeMain",
        "com.roblox.client.ActivityProtocolLaunch",
        "com.roblox.client.RobloxApplication",
    )

    fun probe(context: Context, pkg: RobloxPackage, nativeDir: File?, existing: ClassLoader? = null): DexProbeReport {
        val out = File(context.codeCacheDir, "roblox-dex").apply { mkdirs() }
        val loader = existing ?: runCatching {
            DexClassLoader(pkg.baseApk.absolutePath, out.absolutePath, nativeDir?.absolutePath, context.classLoader)
        }.getOrElse { return DexProbeReport(emptyMap(), emptyMap(), "DexClassLoader: ${it.message}") }
        val classes = linkedMapOf<String, Boolean>()
        val chains = linkedMapOf<String, List<String>>()
        var error: String? = null
        candidates.forEach { name ->
            val clazz = runCatching { Class.forName(name, false, loader) }.getOrElse {
                if (it is ClassNotFoundException) null else { error = "$name: ${it.message}"; null }
            }
            classes[name] = clazz != null
            if (clazz != null) {
                val chain = mutableListOf<String>()
                var c: Class<*>? = clazz
                while (c != null && chain.size < 12) {
                    chain += c.name
                    c = c.superclass
                }
                chains[name] = chain
            }
        }
        return DexProbeReport(classes, chains, error)
    }
}
