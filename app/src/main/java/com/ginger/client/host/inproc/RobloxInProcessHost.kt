package com.ginger.client.host.inproc

import android.content.Context

/**
 * Track C gates C1-C4. It loads the installed Roblox native libraries and
 * resolves the launcher classes, then reports the exact wall. It never claims
 * a frame was rendered.
 */
object RobloxInProcessHost {
    fun probe(context: Context): String {
        val pkg = RobloxPackage.find(context) ?: return "Roblox is not installed (com.roblox.client)."
        val prepared = RobloxNativeLoader.prepare(context, pkg)
        val load = RobloxNativeLoader.mapDependencies(prepared)
        val dex = RobloxDexProbe.probe(context, pkg, prepared.libDir, prepared.loader)
        return buildString {
            appendLine("In-process host probe")
            appendLine("Package: ${pkg.label}")
            appendLine("Distribution: ${pkg.flavor.label} — ${pkg.flavor.note}")
            appendLine("APK layout: ${if (pkg.universal) "universal (libs inside the APK)" else "${pkg.splits.size} split APKs"}")
            appendLine("Launcher: ${pkg.launcherActivity ?: "unknown"}")
            appendLine("Game activity: ${pkg.gameActivity ?: "unknown"} (lib_name=${pkg.gameLib ?: "none"})")
            appendLine("APKs: ${pkg.apks.size} (${pkg.apks.joinToString { it.name }})")
            appendLine("Libraries: ${load.extracted.size} extracted, ${load.mapped.size} helpers mapped")
            appendLine("C3 host ready: libroblox.so is loaded by MainGameActivity in C5")
            load.errors.take(6).forEach { appendLine("  ! $it") }
            appendLine(dex.gate)
            dex.found.forEach { name ->
                appendLine("  + $name")
                dex.chains[name]?.take(4)?.forEach { appendLine("      extends $it") }
            }
            dex.missing.take(4).forEach { appendLine("  - $it") }
            appendLine("Next gate C5: attach the activity to this process. Not attempted.")
        }.trim()
    }

    /** Returns null only if a real in-process frame was started; otherwise the report. */
    fun start(context: Context, onStep: (String) -> Unit): String? {
        onStep("Reading Roblox package")
        val pkg = RobloxPackage.find(context) ?: return "Roblox is not installed (com.roblox.client)."
        onStep("Extracting ${pkg.abi} libraries")
        val prepared = RobloxNativeLoader.prepare(context, pkg)
        val load = RobloxNativeLoader.mapDependencies(prepared)
        if (prepared.main == null || prepared.loader == null) {
            return buildString {
                appendLine("In-process host stopped at gate C3.")
                appendLine("Package: ${pkg.label}")
            appendLine("Distribution: ${pkg.flavor.label} — ${pkg.flavor.note}")
            appendLine("APK layout: ${if (pkg.universal) "universal (libs inside the APK)" else "${pkg.splits.size} split APKs"}")
                appendLine("Mapped: ${load.mapped.joinToString().ifBlank { "none" }}")
                prepared.errors.take(5).forEach { appendLine("! $it") }
            }.trim()
        }
        onStep("Resolving Roblox dex")
        val dex = RobloxDexProbe.probe(context, pkg, prepared.libDir, prepared.loader)
        return buildString {
            appendLine("In-process host reached gate C4.")
            appendLine("Helpers mapped; MainGameActivity owns libroblox.so in C5.")
            appendLine(dex.gate)
            dex.found.take(3).forEach { appendLine("+ $it") }
            dex.missing.take(3).forEach { appendLine("- $it") }
            appendLine("C5 (activity attach) is not implemented; no frame was started.")
        }.trim()
    }
}
