package com.ginger.client.studio

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

data class StudioNode(
    val id: Long,
    val className: String,
    val name: String,
    val children: List<StudioNode> = emptyList(),
    val props: JSONObject = JSONObject(),
) {
    fun walk(out: MutableList<Pair<StudioNode, Int>>, depth: Int = 0) {
        out += this to depth
        children.forEach { it.walk(out, depth + 1) }
    }
}

class StudioState(private val context: Context) {
    // The Luau states of a play session are not thread safe, so every native call
    // for this document is serialised onto one thread.
    private val nativeThread = Executors.newSingleThreadExecutor { r -> Thread(r, "ginger-studio") }
    private val native = nativeThread.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + native)
    private var handle: Long = if (StudioNative.available) runCatching { StudioNative.nativeNew() }.getOrDefault(0L) else 0L

    var tree by mutableStateOf<StudioNode?>(null)
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    var selectedJson by mutableStateOf("{}")
        private set
    var output by mutableStateOf("")
        private set
    var status by mutableStateOf(if (StudioNative.available) "Ready" else "Studio core not built")
        private set
    var busy by mutableStateOf(false)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    val available: Boolean get() = StudioNative.available && handle != 0L

    init { if (available) refresh() }

    fun refresh() {
        val h = handle
        if (h == 0L) return
        scope.launch {
            runCatching {
                val raw = withContext(native) { StudioNative.nativeTree(h) }
                tree = parseTree(raw)
                val id = selectedId
                if (id != null) selectedJson = withContext(native) { StudioNative.nativeGet(h, id) }
            }.onFailure { status = "Studio core error: ${it.message}" }
            busy = false
        }
    }

    fun select(id: Long?) {
        selectedId = id
        val h = handle
        if (h == 0L || id == null) { selectedJson = "{}"; return }
        scope.launch {
            selectedJson = withContext(native) { StudioNative.nativeGet(h, id) }
        }
    }

    fun create(className: String, parent: Long?) {
        val h = handle
        if (h == 0L) return
        scope.launch {
            busy = true
            val id = withContext(native) { StudioNative.nativeCreate(h, className, parent ?: 0L) }
            if (id != 0L) { selectedId = id; selectedJson = withContext(native) { StudioNative.nativeGet(h, id) } }
            status = "Added $className"
            refresh()
        }
    }

    fun set(id: Long, key: String, valueJson: String) {
        val h = handle
        if (h == 0L) return
        scope.launch {
            val ok = withContext(native) { StudioNative.nativeSet(h, id, key, valueJson) }
            if (!ok) status = "Could not set $key"
            selectedJson = withContext(native) { StudioNative.nativeGet(h, id) }
            refresh()
        }
    }

    fun rename(id: Long, name: String) {
        val h = handle
        if (h == 0L) return
        scope.launch {
            withContext(native) { StudioNative.nativeRename(h, id, name) }
            selectedJson = withContext(native) { StudioNative.nativeGet(h, id) }
            refresh()
        }
    }

    fun delete(id: Long) {
        val h = handle
        if (h == 0L) return
        scope.launch {
            withContext(native) { StudioNative.nativeDelete(h, id) }
            if (selectedId == id) { selectedId = null; selectedJson = "{}" }
            status = "Deleted instance"
            refresh()
        }
    }

    fun run(source: String) {
        val h = handle
        if (h == 0L) return
        scope.launch {
            busy = true
            val out = withContext(native) { StudioNative.nativeRun(h, source) }
            output = out
            status = if (out.contains("[error]")) "Script error" else "Script finished"
            busy = false
            refresh()
        }
    }

    /**
     * Run a snippet as a server Script in its own world. Returns the log lines,
     * each already tagged `[server]`, so the UI can show what a server-side run
     * produced without mixing it into the client VM's log.
     */
    suspend fun runOnServer(source: String): List<String> {
        val h = handle
        if (h == 0L) return listOf("[server] studio core not built")
        return withContext(native) {
            runCatching {
                val raw = StudioNative.nativeServerRun(h, source)
                val o = JSONObject(raw)
                if (!o.optBoolean("ok", false)) listOf("[server] ${o.optString("error", "run failed")}")
                else o.optJSONArray("logs")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            }.getOrElse { listOf("[server] ${it.message}") }
        }
    }

    /** Start a play session and return its first log lines. */
    suspend fun play(): List<String> {
        val h = handle
        if (h == 0L) return listOf("[server] studio core not built")
        return withContext(native) {
            runCatching {
                val o = JSONObject(StudioNative.nativePlayStart(h))
                if (!o.optBoolean("ok", false)) listOf("[server] ${o.optString("error", "play failed")}")
                else o.optJSONArray("logs")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            }.getOrElse { listOf("[server] ${it.message}") }
        }
    }

    /** Advance the play session; returns the new log lines. */
    suspend fun tick(dtMillis: Long, withTree: Boolean): List<String> {
        val h = handle
        if (h == 0L) return emptyList()
        return withContext(native) {
            runCatching {
                val o = JSONObject(StudioNative.nativePlayStep(h, dtMillis, withTree))
                if (!o.optBoolean("playing", false)) emptyList()
                else o.optJSONArray("logs")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            }.getOrElse { emptyList() }
        }
    }

    /** Stop play and keep what the server built. */
    suspend fun stopPlay(): List<String> {
        val h = handle
        if (h == 0L) return emptyList()
        return withContext(native) {
            runCatching {
                val o = JSONObject(StudioNative.nativePlayStop(h))
                o.optJSONArray("logs")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
            }.getOrElse { emptyList() }
        }
    }

    fun undo() {
        val h = handle
        if (h == 0L) return
        scope.launch {
            canUndo = withContext(native) { StudioNative.nativeUndo(h) }
            status = "Undo"
            refresh()
        }
    }

    fun redo() {
        val h = handle
        if (h == 0L) return
        scope.launch {
            canRedo = withContext(native) { StudioNative.nativeRedo(h) }
            status = "Redo"
            refresh()
        }
    }

    fun saveLocal(): String? {
        val h = handle
        if (h == 0L) return null
        return runCatching {
            val raw = StudioNative.nativeSave(h)
            val dir = File(context.filesDir, "studio").apply { mkdirs() }
            File(dir, "project.ginger.json").writeText(raw)
            status = "Saved project.ginger.json"
            raw
        }.getOrElse { status = "Save failed: ${it.message}"; null }
    }

    fun loadLocal() {
        val h = handle
        if (h == 0L) return
        val file = File(context.filesDir, "studio/project.ginger.json")
        if (!file.exists()) { status = "No saved project yet"; return }
        scope.launch {
            val ok = withContext(native) { StudioNative.nativeLoad(h, file.readText()) }
            status = if (ok) "Opened project.ginger.json" else "Could not load project"
            refresh()
        }
    }

    fun newDocument() {
        if (handle != 0L) StudioNative.nativeFree(handle)
        handle = if (StudioNative.available) StudioNative.nativeNew() else 0L
        selectedId = null; selectedJson = "{}"; output = ""; status = "New document"
        refresh()
    }

    fun close() {
        if (handle != 0L) StudioNative.nativeFree(handle)
        handle = 0L
        nativeThread.shutdown()
    }

    private fun parseTree(raw: String): StudioNode? = runCatching {
        fun node(o: JSONObject): StudioNode {
            val arr: JSONArray = o.optJSONArray("children") ?: JSONArray()
            val kids = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::node) }
            return StudioNode(o.optLong("id"), o.optString("class"), o.optString("name"), kids, o.optJSONObject("props") ?: JSONObject())
        }
        node(JSONObject(raw))
    }.getOrNull()
}
