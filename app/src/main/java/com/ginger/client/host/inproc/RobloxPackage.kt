package com.ginger.client.host.inproc

import android.content.Context
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.util.zip.ZipFile

/**
 * The installed Roblox package: its base APK, split APKs, and the ABI this device can
 * load. Covers both distributions — Play's split installs and the Amazon Appstore
 * (Fire tablet) universal APK — because both use the `com.roblox.client` package name.
 */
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
    val flavor: RobloxFlavor = RobloxFlavor.Universal,
    val installer: String? = null,
    val apkAbis: Set<String> = emptySet(),
    val libInApk: Boolean = false,
) {
    val apks: List<File> get() = listOf(baseApk) + splits
    val universal: Boolean get() = splits.isEmpty()
    val label: String get() = "Roblox $versionName ($versionCode) · " +
        RobloxFlavors.describe(flavor, installer, abi, splits.size)

    /** True when this install carries `libroblox.so` for [abi], on disk or inside an APK. */
    fun hasNativeLib(abi: String = this.abi): Boolean {
        if (nativeDir?.resolve("libroblox.so")?.let { it.isFile && it.canRead() } == true) return true
        return apkAbis.contains(abi) && libInApk
    }

        /** Null when the in-process host can run this install; otherwise the reason it cannot. */
    fun embeddedBlocker(): String? {
        if (!hasNativeLib()) {
            return "libroblox.so is missing for $abi " +
                "(disk: ${nativeDir?.path ?: "none"}, in APK: ${apkAbis.joinToString(",").ifEmpty { "none" }})"
        }
        if (gameActivity.isNullOrBlank()) return "Roblox's game activity is not declared"
        return null
    }

    companion object {
        const val PACKAGE = "com.roblox.client"
        private val SUPPORTED_ABIS = RobloxFlavors.SUPPORTED_ABIS

        @Suppress("DEPRECATION")
        fun find(context: Context): RobloxPackage? = runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                pm.getPackageInfo(PACKAGE, 0)
            }
            val ai = info.applicationInfo ?: return null
            val splits = ai.splitSourceDirs?.map(::File)?.filter { it.isFile } ?: emptyList()
            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= 30) {
                    pm.getInstallSourceInfo(PACKAGE).installingPackageName
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstallerPackageName(PACKAGE)
                }
            }.getOrNull()
            val apks = listOf(File(ai.sourceDir)) + splits
            // ABI tree present on disk (Play extracts it; `extractNativeLibs=false` installs
            // do not), else the ABI trees inside the APKs (Amazon universal APK).
            val onDisk = Build.SUPPORTED_ABIS.filter { candidate ->
                candidate in SUPPORTED_ABIS &&
                    ai.nativeLibraryDir?.let { File(it, "libroblox.so").isFile } == true
            }.toSet()
            val inApk = if (onDisk.isEmpty()) abisInApks(apks) else emptySet()
            val abi = RobloxFlavors.chooseAbi(Build.SUPPORTED_ABIS.toList(), onDisk + inApk) ?: "arm64-v8a"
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
                flavor = RobloxFlavors.classify(installer, splits.size),
                installer = installer,
                apkAbis = onDisk + inApk,
                libInApk = inApk.isNotEmpty(),
            )
        }.getOrNull()

        /** ABI directories that contain a `libroblox.so` inside any of the install's APKs. */
        private fun abisInApks(apks: List<File>): Set<String> {
            val found = mutableSetOf<String>()
            apks.forEach { apk ->
                runCatching {
                    ZipFile(apk).use { zip ->
                        zip.entries().asSequence()
                            .map { it.name }
                            .filter { it.startsWith("lib/") && it.endsWith("/libroblox.so") }
                            .forEach { found += it.split('/')[1] }
                    }
                }
            }
            return found
        }
    }
}
