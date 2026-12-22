package com.ginger.client.host.inproc

import android.content.Context
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import java.io.File

/** The installed Roblox package, its split APKs, and the ABI this device can load. */
data class RobloxPackage(
    val baseApk: File,
    val splits: List<File>,
    val nativeDir: File?,
    val versionName: String,
    val versionCode: Long,
    val abi: String,
    val launcherActivity: String?,
    val gameActivity: String?,
    val gameLib: String?,
) {
    val apks: List<File> get() = listOf(baseApk) + splits
    val label: String get() = "Roblox $versionName ($versionCode) · $abi"

    /** Null when the in-process host can run this install; otherwise the reason it cannot. */
    fun embeddedBlocker(): String? {
        val lib = nativeDir?.resolve("libroblox.so")
        if (lib == null || !lib.isFile || !lib.canRead()) return "libroblox.so is missing from the $abi split"
        if (gameActivity.isNullOrBlank()) return "Roblox's game activity is not declared"
        return null
    }

    companion object {
        const val PACKAGE = "com.roblox.client"
        private val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

        @Suppress("DEPRECATION")
        fun find(context: Context): RobloxPackage? = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageInfo(PACKAGE, 0)
            }
            val ai = info.applicationInfo ?: return null
            // Pick an ABI the device can execute and that Roblox actually installed.
            // Hard-coding arm64 selected the wrong native tree on x86_64 and 32-bit devices.
            val abi = Build.SUPPORTED_ABIS.firstOrNull { candidate ->
                candidate in SUPPORTED_ABIS && ai.nativeLibraryDir?.let { File(it, "libroblox.so").isFile } == true
            } ?: Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED_ABIS } ?: "arm64-v8a"
            val splits = ai.splitSourceDirs?.map(::File)?.filter { it.isFile } ?: emptyList()
            val launcher = pm.getLaunchIntentForPackage(PACKAGE)?.component?.className
            val game = "com.roblox.client.startup.MainGameActivity"
            val gameInfo = runCatching {
                if (Build.VERSION.SDK_INT >= 33) {
                    pm.getActivityInfo(ComponentName(PACKAGE, game), PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getActivityInfo(ComponentName(PACKAGE, game), PackageManager.GET_META_DATA)
                }
            }.getOrNull()
            RobloxPackage(
                baseApk = File(ai.sourceDir),
                splits = splits,
                nativeDir = ai.nativeLibraryDir?.let(::File),
                versionName = info.versionName ?: "unknown",
                versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
                abi = abi,
                launcherActivity = launcher,
                gameActivity = gameInfo?.name ?: game,
                gameLib = gameInfo?.metaData?.getString("android.app.lib_name"),
            )
        }.getOrNull()
    }
}
