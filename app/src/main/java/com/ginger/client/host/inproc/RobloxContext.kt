package com.ginger.client.host.inproc

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import android.content.res.Resources

/**
 * A Context that presents Roblox's package, resources and class loader while
 * keeping Ginger's process services (WindowManager, Looper, PM, content).
 */
class RobloxContext(
    base: Context,
    private val loader: ClassLoader,
    private val robloxResources: Resources,
    private val robloxInfo: ApplicationInfo,
) : ContextWrapper(base) {
    override fun getClassLoader(): ClassLoader = loader
    override fun getResources(): Resources = robloxResources
    override fun getAssets(): AssetManager = robloxResources.assets
    override fun getPackageName(): String = robloxInfo.packageName
    override fun getOpPackageName(): String = robloxInfo.packageName
    override fun getApplicationInfo(): ApplicationInfo = robloxInfo
    override fun getPackageResourcePath(): String = robloxInfo.sourceDir
    override fun getPackageCodePath(): String = robloxInfo.sourceDir

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences("roblox_$name", mode)
}
