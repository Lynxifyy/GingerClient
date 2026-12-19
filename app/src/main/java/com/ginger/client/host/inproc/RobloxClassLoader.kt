package com.ginger.client.host.inproc

import android.content.Context
import dalvik.system.DexClassLoader
import java.io.File

/**
 * A single class loader that sees Ginger's bridge class and Roblox's dex.
 *
 * The parent is the bootstrap loader on purpose. If Ginger's loader were the
 * parent, [RobloxLoaderBridge] would be defined by Ginger and System.load would
 * register libroblox.so against Ginger's loader, so JNI_OnLoad's FindClass
 * calls could not see Roblox's classes.
 */
object RobloxClassLoader {
    private const val BRIDGE = "com.ginger.client.host.inproc.RobloxLoaderBridge"

    data class Result(val loader: DexClassLoader, val bridge: Class<*>)

    fun create(context: Context, pkg: RobloxPackage, libDir: File?): Result {
        val appApk = File(context.applicationInfo.sourceDir)
        val path = (listOf(appApk) + pkg.apks).distinctBy { it.absolutePath }
            .joinToString(File.pathSeparator) { it.absolutePath }
        val out = File(context.codeCacheDir, "roblox-guest-dex").apply { mkdirs() }
        val loader = DexClassLoader(path, out.absolutePath, libDir?.absolutePath, null)
        val bridge = Class.forName(BRIDGE, true, loader)
        return Result(loader, bridge)
    }

    fun load(loader: ClassLoader, bridge: Class<*>, path: String) {
        bridge.getMethod("load", String::class.java).invoke(null, path)
    }
}
