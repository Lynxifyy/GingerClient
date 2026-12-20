package com.ginger.client.host.inproc

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.util.DisplayMetrics
import org.lsposed.hiddenapibypass.HiddenApiBypass

/** Roblox's resources, loaded from its installed base APK and splits. */
@SuppressLint("PrivateApi")
object RobloxResources {
    data class Result(
        val resources: Resources,
        val assets: AssetManager,
        val appInfo: ApplicationInfo,
        val cookies: List<Int>,
        val source: String,
    )

    fun create(context: Context, pkg: RobloxPackage): Result {
        if (Build.VERSION.SDK_INT >= 28) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
        }
        val pm = context.packageManager
        val appInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getApplicationInfo(RobloxPackage.PACKAGE, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(RobloxPackage.PACKAGE, PackageManager.GET_META_DATA)
        }
        // Build from every installed APK. getResourcesForApplication() can omit split
        // resources on some Android releases; the theme id resolved but a string id
        // did not, which is exactly the failure this avoids.
        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
        val add = AssetManager::class.java.getDeclaredMethod("addAssetPath", String::class.java).apply { isAccessible = true }
        val cookies = pkg.apks.map { apk -> (add.invoke(assets, apk.absolutePath) as? Int) ?: 0 }
        check(cookies.firstOrNull()?.let { it != 0 } == true) { "AssetManager could not open ${pkg.baseApk}" }
        val metrics = DisplayMetrics().also { it.setTo(context.resources.displayMetrics) }
        val config = Configuration(context.resources.configuration)
        val ctor = Resources::class.java.getDeclaredConstructor(
            AssetManager::class.java, DisplayMetrics::class.java, Configuration::class.java,
        ).apply { isAccessible = true }
        val resources = ctor.newInstance(assets, metrics, config)
        val source = "built from ${pkg.apks.size} APK(s), cookies=$cookies"
        return Result(resources, assets, appInfo, cookies, source)
    }
}
