package com.ginger.client.data

import org.json.JSONObject

/** Local launch profile metadata. Roblox credentials are never stored here. */
data class ProfileMeta(
    val name: String,
    val color: String = "ember",
    val icon: String = "account",
    val note: String = "",
)

object ProfileMetas {
    fun parse(raw: String): Map<String, ProfileMeta> = runCatching {
        val o = JSONObject(raw)
        buildMap {
            o.keys().forEach { key ->
                val v = o.optJSONObject(key) ?: return@forEach
                put(key, ProfileMeta(key, v.optString("color", "ember"), v.optString("icon", "account"), v.optString("note", "")))
            }
        }
    }.getOrDefault(emptyMap())

    fun encode(map: Map<String, ProfileMeta>): String {
        val o = JSONObject()
        map.forEach { (k, v) ->
            o.put(k, JSONObject().put("color", v.color).put("icon", v.icon).put("note", v.note))
        }
        return o.toString()
    }
}
