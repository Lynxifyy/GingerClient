package com.ginger.client.data

import android.content.Context
import org.json.JSONObject
import java.io.File

data class LuauModule(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val category: String,
    val version: String,
    val builtIn: Boolean,
    val source: String,
    val defaultEnabled: Boolean = true,
    /** Optional manifest icon id (see moduleIcon) and colour (#RRGGBB). */
    val icon: String = "",
    val color: String = "",
)

/**
 * Built-in modules ship in assets/modules as `<id>.json` + `<id>.luau`.
 * User modules live in filesDir/modules with the same layout.
 */
class ModuleStore(context: Context) {
    private val assets = context.assets
    private val userDir = File(context.filesDir, "modules").apply { mkdirs() }

    fun builtIns(): List<LuauModule> {
        val names = runCatching { assets.list("modules")?.toList() ?: emptyList() }.getOrDefault(emptyList())
        return names.filter { it.endsWith(".json") }.mapNotNull { file ->
            runCatching {
                val manifest = JSONObject(assets.open("modules/$file").bufferedReader().use { it.readText() })
                val id = manifest.getString("id")
                val source = assets.open("modules/$id.luau").bufferedReader().use { it.readText() }
                LuauModule(
                    id = id,
                    name = manifest.optString("name", id),
                    description = manifest.optString("description", ""),
                    author = manifest.optString("author", "GingerClient"),
                    category = manifest.optString("category", "Utility"),
                    version = manifest.optString("version", "1.0.0"),
                    builtIn = true,
                    source = source,
                    defaultEnabled = manifest.optBoolean("default_enabled", true),
                    icon = manifest.optString("icon", ""),
                    color = manifest.optString("color", ""),
                )
            }.getOrNull()
        }.sortedBy { it.name }
    }

    fun userModules(): List<LuauModule> {
        return userDir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { file ->
            runCatching {
                val manifest = JSONObject(file.readText())
                val id = safeId(manifest.getString("id"))
                val sourceFile = File(userDir, "$id.luau")
                LuauModule(
                    id = id,
                    name = manifest.optString("name", id),
                    description = manifest.optString("description", ""),
                    author = manifest.optString("author", "You"),
                    category = manifest.optString("category", "Utility"),
                    version = manifest.optString("version", "1.0.0"),
                    builtIn = false,
                    source = if (sourceFile.exists()) sourceFile.readText() else "",
                    defaultEnabled = manifest.optBoolean("default_enabled", true),
                    icon = manifest.optString("icon", ""),
                    color = manifest.optString("color", ""),
                )
            }.getOrNull()
        }?.sortedBy { it.name } ?: emptyList()
    }

    fun all(): List<LuauModule> = builtIns() + userModules()

    fun save(module: LuauModule) {
        val id = safeId(module.id)
        val manifest = JSONObject()
            .put("id", id)
            .put("name", module.name)
            .put("description", module.description)
            .put("author", module.author)
            .put("category", module.category)
            .put("version", module.version)
            .put("default_enabled", module.defaultEnabled)
            .put("icon", module.icon)
            .put("color", module.color)
        File(userDir, "$id.json").writeText(manifest.toString(2))
        File(userDir, "$id.luau").writeText(module.source)
    }

    fun delete(id: String) {
        val safe = safeId(id)
        File(userDir, "$safe.json").delete()
        File(userDir, "$safe.luau").delete()
    }

    fun manifestJson(module: LuauModule): String = JSONObject()
        .put("id", safeId(module.id))
        .put("name", module.name)
        .put("description", module.description)
        .put("author", module.author)
        .put("category", module.category)
        .put("version", module.version)
        .put("default_enabled", module.defaultEnabled)
        .put("icon", module.icon)
        .put("color", module.color)
        .toString()

    private fun safeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9_.-]"), "_").ifBlank { "module" }
}
