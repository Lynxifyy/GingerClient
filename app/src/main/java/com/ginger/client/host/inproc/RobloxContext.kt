package com.ginger.client.host.inproc

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import java.io.File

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
    @Volatile var application: Context? = null

    private val dataRoot: File by lazy { File(base.filesDir, "roblox_guest").apply { mkdirs() } }

    override fun getClassLoader(): ClassLoader = loader
    override fun getResources(): Resources = robloxResources
    override fun getAssets(): AssetManager = robloxResources.assets
    override fun getPackageName(): String = robloxInfo.packageName
    override fun getOpPackageName(): String = robloxInfo.packageName
    override fun getApplicationInfo(): ApplicationInfo = robloxInfo
    override fun getPackageResourcePath(): String = robloxInfo.sourceDir
    override fun getPackageCodePath(): String = robloxInfo.sourceDir
    override fun getApplicationContext(): Context = application ?: this
    override fun getFilesDir(): File = File(dataRoot, "files").apply { mkdirs() }
    override fun getCacheDir(): File = File(dataRoot, "cache").apply { mkdirs() }
    override fun getCodeCacheDir(): File = File(dataRoot, "code_cache").apply { mkdirs() }
    override fun getNoBackupFilesDir(): File = File(dataRoot, "no_backup").apply { mkdirs() }
    override fun getDir(name: String, mode: Int): File = File(dataRoot, "app_$name").apply { mkdirs() }
    override fun getDatabasePath(name: String): File = File(File(dataRoot, "databases").apply { mkdirs() }, name)
    override fun getObbDir(): File = File(dataRoot, "obb").apply { mkdirs() }
    override fun getExternalFilesDir(type: String?): File = File(dataRoot, "external").apply { mkdirs() }
    override fun getExternalCacheDir(): File = File(dataRoot, "external_cache").apply { mkdirs() }
    override fun getExternalFilesDirs(type: String?): Array<File> = arrayOf(getExternalFilesDir(type)!!)
    override fun getExternalCacheDirs(): Array<File> = arrayOf(getExternalCacheDir()!!)
    override fun getObbDirs(): Array<File> = arrayOf(getObbDir())

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences("roblox_$name", mode)

    /**
     * MainGameActivity.attachBaseContext calls createConfigurationContext() and
     * passes the result to super.attachBaseContext(). The ContextWrapper default
     * delegates to Ginger's host context, which replaces the Roblox resource
     * table with Ginger's. Keep the Roblox context (and its resources) instead.
     */
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context = this
}
