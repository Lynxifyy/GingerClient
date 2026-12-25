package com.ginger.client.host.inproc

import android.content.Context
import android.util.Log
import com.ginger.client.core.NativeBridge
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/** Extracted libraries and the combined loader, before the main library is mapped. */
data class PreparedLibraries(
    val abi: String,
    val libDir: File?,
    val libs: List<File>,
    val loader: ClassLoader?,
    val bridge: Class<*>?,
    val errors: List<String>,
    val custom: List<File> = emptyList(),
) {
    val main: File? get() = libs.firstOrNull { it.name == "libroblox.so" }
}

data class NativeLoadReport(
    val abi: String,
    val libDir: File?,
    val extracted: List<String>,
    val mapped: List<String>,
    val mainLoaded: Boolean,
    val errors: List<String>,
    val loader: ClassLoader? = null,
    val mainAttempted: Boolean = false,
) {
    val gate: String get() = when {
        mainLoaded -> "C3 passed: libroblox.so is mapped and JNI_OnLoad ran"
        !mainAttempted && mapped.isNotEmpty() ->
            "C3 ready: ${mapped.size} native modules mapped; libroblox.so loads in C5"
        mainAttempted -> "C3 failed: libroblox.so did not load"
        else -> "C3 failed: no library could be mapped"
    }
}

/**
 * Extracts the ABI split's native libraries and maps them in dependency order.
 * This is the same shape CaramelClient uses for Bedrock: extract, dlopen the
 * dependencies globally, then System.load the main library so its JNI_OnLoad runs.
 *
 * Preparation and loading are separate on purpose. Roblox's Application must
 * exist before libroblox.so's JNI_OnLoad runs; loading first is what made the
 * guest die immediately after the "Loading libroblox.so" line.
 */
object RobloxNativeLoader {
    @Volatile private var preparedCache: PreparedLibraries? = null
    @Volatile private var loadedCache: NativeLoadReport? = null

    private fun samePackage(cached: PreparedLibraries, pkg: RobloxPackage): Boolean =
        cached.abi == pkg.abi && (
            cached.libDir?.absolutePath == pkg.nativeDir?.absolutePath ||
                cached.libDir?.path?.contains("/${pkg.versionCode}/") == true
            )

    /**
     * Installed packages keep an executable native library directory. Roblox ships its
     * libraries there already, so copying 120 MB into Ginger's data directory only adds
     * minutes of flash I/O on a low-end phone. Use that directory when the ABI is present;
     * fall back to extraction for split APKs that keep the libraries inside the APK.
     */
    private fun installedNativeDir(pkg: RobloxPackage): File? {
        val dir = pkg.nativeDir ?: return null
        val main = dir.resolve("libroblox.so")
        return dir.takeIf { main.isFile && main.canRead() }
    }

    fun prepare(context: Context, pkg: RobloxPackage, onProgress: (String) -> Unit = {}): PreparedLibraries {
        preparedCache?.takeIf { samePackage(it, pkg) }?.let {
            onProgress("Reusing cached ${pkg.abi} libraries")
            return it
        }
        val errors = mutableListOf<String>()
        val direct = installedNativeDir(pkg)
        val dir = direct ?: run {
            onProgress("Extracting ${pkg.abi} libraries")
            extract(context, pkg, errors)
        }
        if (direct != null) onProgress("Using installed ${pkg.abi} libraries")
        val libs = dir?.listFiles { f -> f.isFile && f.name.endsWith(".so") }?.sortedBy { it.name }.orEmpty()
        if (libs.none { it.name == "libroblox.so" }) {
            errors += "libroblox.so is not in the ${pkg.abi} tree (native dir or APK)"
        }
        onProgress("Creating Roblox class loader")
        val combined = runCatching { RobloxClassLoader.create(context, pkg, dir) }.getOrElse {
            errors += "combined class loader: ${it.message}"; null
        }
        val custom = customLibraries(context)
        val prepared = PreparedLibraries(pkg.abi, dir, libs, combined?.loader, combined?.bridge, errors, custom)
        preparedCache = prepared
        return prepared
    }

    /** Map every helper library globally, but leave libroblox.so to GameActivity. */
    fun mapDependencies(prepared: PreparedLibraries, onProgress: (String) -> Unit = {}): NativeLoadReport {
        Log.i("GingerRoblox", "mapDependencies abi=${prepared.abi} libs=${prepared.libs.size} custom=${prepared.custom.size}")
        val errors = prepared.errors.toMutableList()
        if (!NativeBridge.available) {
            errors += "libginger.so is not loaded"
            return NativeLoadReport(prepared.abi, prepared.libDir, prepared.libs.map { it.name }, emptyList(), false, errors)
        }
        val main = prepared.main
        if (main == null) {
            errors += "libroblox.so is not in the ${prepared.abi} tree (native dir or APK)"
            return NativeLoadReport(prepared.abi, prepared.libDir, prepared.libs.map { it.name }, emptyList(), false, errors)
        }
        val mapped = mutableListOf<String>()
        val pending = prepared.libs.filter { it != main }.sortedBy { order(it.name) }.toMutableList()
        var moved = true
        while (pending.isNotEmpty() && moved) {
            moved = false
            val it = pending.iterator()
            while (it.hasNext()) {
                val lib = it.next()
                onProgress("Mapping ${lib.name}")
                val err = runCatching { NativeBridge.nativeDlopenGlobal(lib.absolutePath) }.getOrElse { it.message ?: "dlopen failed" }
                if (err == null) {
                    mapped += lib.name
                    Log.i("GingerRoblox", "mapped ${lib.name}")
                    it.remove()
                    moved = true
                } else {
                    Log.w("GingerRoblox", "deferred ${lib.name}: $err")
                }
            }
        }
        pending.forEach { errors += "${it.name}: unresolved dependency or load failure" }
        prepared.custom.forEach { lib ->
            onProgress("Mapping custom ${lib.name}")
            val err = runCatching { NativeBridge.nativeDlopenGlobal(lib.absolutePath) }.getOrElse { it.message ?: "dlopen failed" }
            if (err == null) { mapped += lib.name; Log.i("GingerRoblox", "mapped custom ${lib.name}") }
            else { errors += "custom ${lib.name}: $err"; Log.e("GingerRoblox", "map failed custom ${lib.name}: $err") }
        }
        return NativeLoadReport(prepared.abi, prepared.libDir, prepared.libs.map { it.name }, mapped, false, errors, prepared.loader)
    }

    fun loadNative(prepared: PreparedLibraries, onProgress: (String) -> Unit = {}): NativeLoadReport {
        loadedCache?.takeIf { it.abi == prepared.abi && it.mainLoaded }?.let {
            onProgress("Reusing loaded libroblox.so")
            return it
        }
        val base = mapDependencies(prepared, onProgress)
        val errors = base.errors.toMutableList()
        val main = prepared.main
        if (main == null) return base
        var mainLoaded = false
        if (prepared.loader != null && prepared.bridge != null) {
            onProgress("Loading libroblox.so")
            runCatching { RobloxClassLoader.load(prepared.loader, prepared.bridge, main.absolutePath) }
                .onSuccess { mainLoaded = true }
                .onFailure {
                    if (it.message?.contains("already loaded", ignoreCase = true) == true) mainLoaded = true
                    else errors += "RobloxLoaderBridge.load: ${it.message}"
                }
        } else {
            errors += "The combined Roblox class loader is required; System.load would bind JNI to Ginger's dex."
        }
        val report = NativeLoadReport(
            prepared.abi, prepared.libDir, prepared.libs.map { it.name }, base.mapped, mainLoaded, errors, prepared.loader,
        )
        if (mainLoaded) loadedCache = report
        return report
    }

    /** Probe convenience: prepare and load in one call. */
    fun load(context: Context, pkg: RobloxPackage, onProgress: (String) -> Unit = {}): NativeLoadReport =
        loadNative(prepare(context, pkg, onProgress), onProgress)

    private fun customLibraries(context: Context): List<File> {
        val appLibs = context.applicationInfo.nativeLibraryDir?.let(::File)
        val packaged = listOf("libginger_preloader.so", "libginger_studio.so")
            .mapNotNull { appLibs?.resolve(it)?.takeIf(File::isFile) }
        val mods = File(context.filesDir, "roblox_guest/mods")
            .listFiles { f -> f.isFile && f.name.endsWith(".so") }
            ?.sortedBy { it.name }
            .orEmpty()
        return (packaged + mods).distinctBy { it.absolutePath }
    }

    private fun order(name: String): Int = when (name) {
        "libc++_shared.so" -> 0
        "libfmod.so" -> 1
        "libcurl.so" -> 2
        "libsentry.so" -> 3
        "libsignal.so" -> 4
        "libnativehelper.so" -> 5
        "libroblox.so" -> 99
        else -> 10
    }

    private fun extract(context: Context, pkg: RobloxPackage, errors: MutableList<String>): File? {
        val dir = File(context.filesDir, "roblox/${pkg.versionCode}/${pkg.abi}").apply { mkdirs() }
        val prefix = "lib/${pkg.abi}/"
        pkg.apks.forEach { apk ->
            runCatching {
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith(prefix) && it.name.endsWith(".so") }.forEach { entry ->
                        val out = File(dir, entry.name.removePrefix(prefix))
                        if (!out.isFile || out.length() != entry.size) {
                            zip.getInputStream(entry).use { input ->
                                FileOutputStream(out).use { output -> input.copyTo(output) }
                            }
                            out.setExecutable(true)
                        }
                    }
                }
            }.onFailure { errors += "${apk.name}: ${it.message}" }
        }
        return dir.takeIf { it.isDirectory }
    }
}
