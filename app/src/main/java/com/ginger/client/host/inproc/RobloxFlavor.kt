package com.ginger.client.host.inproc

/**
 * Which distribution of Roblox is installed. Both the Play build and the Amazon
 * Appstore (Fire tablet) build share the `com.roblox.client` package name, so the
 * distinction has to come from the installer and the APK layout:
 *
 *  - Play ships split APKs (base + `config.<abi>` + `config.<density>`), libs live in
 *    the ABI split, and `libroblox.so` is normally also extracted into `nativeLibraryDir`;
 *  - Amazon ships one universal APK whose `lib/<abi>/` tree is inside the base APK,
 *    usually armeabi-v7a only.
 *
 * Classification never guesses from a certificate digest: no Roblox signing
 * certificate is hard-coded here, because a wrong constant would mislabel a build
 * the moment Roblox rotates a key. Installer + layout is what the platform gives us.
 */
enum class RobloxFlavor(val label: String, val note: String) {
    Play("Google Play", "split APKs, Play App Signing"),
    Amazon("Amazon Appstore", "universal APK (Fire tablet build)"),
    Universal("Universal APK", "single APK, no split configs"),
    Other("Other store", "installed by a third-party store"),
}

object RobloxFlavors {
    const val PLAY_INSTALLER = "com.android.vending"
    val AMAZON_INSTALLERS = setOf("com.amazon.venezia", "com.amazon.aws.device", "com.amazon.appstore")

    /** Pure classifier: installer package plus the layout the package manager reported. */
    fun classify(installer: String?, splitCount: Int): RobloxFlavor = when {
        installer != null && installer in AMAZON_INSTALLERS -> RobloxFlavor.Amazon
        installer == PLAY_INSTALLER -> RobloxFlavor.Play
        installer.isNullOrBlank() -> RobloxFlavor.Universal
        splitCount == 0 -> RobloxFlavor.Universal
        else -> RobloxFlavor.Other
    }

    /**
     * The ABI to drive, given the device's preference order and the ABIs the install
     * actually contains. Device order wins so a 64-bit phone uses arm64 when both are
     * shipped; the Amazon build only has armeabi-v7a, which the fallback covers.
     */
    fun chooseAbi(deviceAbis: List<String>, available: Set<String>): String? {
        val supported = deviceAbis.filter { it in SUPPORTED_ABIS }
        return supported.firstOrNull { it in available }
            ?: supported.firstOrNull()
            ?: available.firstOrNull { it in SUPPORTED_ABIS }
    }

    val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    /** Human-readable summary used by the host probe and the account screen. */
    fun describe(flavor: RobloxFlavor, installer: String?, abi: String, splitCount: Int): String =
        "${flavor.label} · $abi · ${if (splitCount == 0) "universal APK" else "$splitCount split APKs"}" +
            (installer?.let { " · $it" } ?: "")
}
