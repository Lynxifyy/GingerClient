package com.ginger.client.core

import android.content.Context
import android.os.Build
import java.io.File

/**
 * In-game Luau execution. Talks to `ginger::luau::Bridge`, which finds Roblox's
 * own Luau core inside the mapped `libroblox.so`, hooks `luau_load`, and runs
 * queued chunks with `lua_pcall` on the game thread.
 *
 * Everything is best-effort and non-fatal: the UI shows the report string.
 */
object LuauExec {
    const val LIBRARY = "libroblox.so"

    /**
     * The extracted library the in-process host runs:
     * `files/roblox/<versionCode>/<abi>/libroblox.so`. Preferred ABI first,
     * newest version first.
     */
    fun libraryPath(context: Context): String? {
        val root = File(context.filesDir, "roblox")
        if (!root.isDirectory) return null
        val abis = Build.SUPPORTED_ABIS.toList()
        fun rank(dir: File?): Int = abis.indexOf(dir?.name).let { if (it < 0) abis.size else it }
        return root.listFiles { f -> f.isDirectory }
            ?.flatMap { version -> version.listFiles { f -> f.isDirectory }?.toList() ?: emptyList() }
            ?.map { File(it, LIBRARY) }
            ?.filter { it.isFile }
            ?.sortedWith(
                compareBy<File>({ rank(it.parentFile) }, { -(it.parentFile?.parentFile?.name?.toLongOrNull() ?: 0L) }),
            )
            ?.firstOrNull()
            ?.absolutePath
    }

    fun scan(context: Context): String {
        if (!NativeBridge.available) return "native layer not built"
        val path = libraryPath(context) ?: return "Roblox is not unpacked yet"
        return NativeBridge.nativeLuauScan(path)
    }

    fun attach(context: Context): String {
        if (!NativeBridge.available) return "native layer not built"
        val path = libraryPath(context) ?: return "Roblox is not unpacked yet"
        return NativeBridge.nativeLuauAttach(path)
    }

    fun execute(source: String) {
        if (NativeBridge.available) NativeBridge.nativeLuauExecute(source)
    }

    fun status(): String = if (NativeBridge.available) NativeBridge.nativeLuauStatus() else "native layer not built"

    fun detach() {
        if (NativeBridge.available) NativeBridge.nativeLuauDetach()
    }
}
