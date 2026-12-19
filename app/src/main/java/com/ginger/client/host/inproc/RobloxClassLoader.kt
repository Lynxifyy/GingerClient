package com.ginger.client.host.inproc

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File

/**
 * A class loader that sees Ginger's bridge class and Roblox's dex.
 *
 * Android framework and Ginger classes are parent-first. Everything else is
 * child-first: Roblox ships its own R8-obfuscated Kotlin, AndroidX and Google
 * runtime classes, and their internal names do not match Ginger's copies.
 * The bridge class is child-first because System.load records the loader of
 * its caller; JNI_OnLoad's FindClass must see Roblox's dex.
 */
object RobloxClassLoader {
    private const val BRIDGE = "com.ginger.client.host.inproc.RobloxLoaderBridge"

    data class Result(val loader: DexClassLoader, val bridge: Class<*>)

    private class GuestLoader(
        dexPath: String,
        optimizedDirectory: String,
        librarySearchPath: String?,
        parent: ClassLoader,
        private val bridgeName: String,
    ) : DexClassLoader(dexPath, optimizedDirectory, librarySearchPath, parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name == bridgeName || childFirst(name)) {
                findLoadedClass(name)?.let { return it }
                runCatching { findClass(name) }.getOrNull()?.let { return it }
            }
            return super.loadClass(name, resolve)
        }

        private fun childFirst(name: String): Boolean =
            !name.startsWith("java.") &&
                !name.startsWith("javax.") &&
                !name.startsWith("android.") &&
                !name.startsWith("dalvik.") &&
                !name.startsWith("com.android.") &&
                !name.startsWith("com.ginger.client.")
    }

    fun create(context: Context, pkg: RobloxPackage, libDir: File?): Result {
        val appApk = File(context.applicationInfo.sourceDir)
        // Roblox's dex must come first so its Kotlin stdlib wins over Ginger's.
        // The bridge is still found later in appApk.
        val path = (pkg.apks + appApk).distinctBy { it.absolutePath }
            .joinToString(File.pathSeparator) { it.absolutePath }
        val out = File(context.codeCacheDir, "roblox-guest-dex").apply { mkdirs() }
        val loader = GuestLoader(path, out.absolutePath, libDir?.absolutePath, context.classLoader, BRIDGE)
        val bridge = Class.forName(BRIDGE, true, loader)
        return Result(loader, bridge)
    }

    fun load(loader: ClassLoader, bridge: Class<*>, path: String) {
        bridge.getMethod("load", String::class.java).invoke(null, path)
    }
}
