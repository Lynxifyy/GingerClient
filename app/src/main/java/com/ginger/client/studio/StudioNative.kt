package com.ginger.client.studio

/** JNI surface of native/studio_core. One handle per open document. */
object StudioNative {
    val available: Boolean = runCatching {
        System.loadLibrary("ginger_studio")
        val h = nativeNew()
        if (h != 0L) nativeFree(h)
        h != 0L
    }.getOrDefault(false)

    external fun nativeNew(): Long
    external fun nativeFree(handle: Long)
    external fun nativeTree(handle: Long): String
    external fun nativeGet(handle: Long, id: Long): String
    external fun nativeCreate(handle: Long, className: String, parent: Long): Long
    external fun nativeSet(handle: Long, id: Long, key: String, valueJson: String): Boolean
    external fun nativeRename(handle: Long, id: Long, name: String): Boolean
    external fun nativeDelete(handle: Long, id: Long): Boolean
    external fun nativeRun(handle: Long, source: String): String

    /** Run a snippet as a server Script in a fresh world; JSON with logs and tree. */
    external fun nativeServerRun(handle: Long, source: String): String

    /** Play mode: server Scripts plus a replicated client running LocalScripts. */
    external fun nativePlayStart(handle: Long): String
    external fun nativePlayStep(handle: Long, dtMillis: Long, withTree: Boolean): String
    external fun nativePlayStop(handle: Long): String
    external fun nativePlayState(handle: Long): String
    external fun nativeUndo(handle: Long): Boolean
    external fun nativeRedo(handle: Long): Boolean
    external fun nativeSave(handle: Long): String
    external fun nativeLoad(handle: Long, raw: String): Boolean
    external fun nativeLog(handle: Long): String
}
