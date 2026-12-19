package com.ginger.client.host.inproc

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File

/**
 * A class loader that sees Ginger's bridge class and Roblox's dex.
 *
 * Normal classes are parent-first, so Roblox can use the AndroidX/runtime
 * classes Ginger already has. The bridge class is child-first: System.load
 * records the loader of its caller, and the caller must be this loader or
 * JNI_OnLoad's FindClass cannot see Roblox's classes.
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
            if (name == bridgeName) {
                findLoadedClass(name)?.let { return it }
                return findClass(name)
            }
            return super.loadClass(name, resolve)
        }
    }

    fun create(context: Context, pkg: RobloxPackage, libDir: File?): Result {
        val appApk = File(context.applicationInfo.sourceDir)
        val path = (listOf(appApk) + pkg.apks).distinctBy { it.absolutePath }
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
