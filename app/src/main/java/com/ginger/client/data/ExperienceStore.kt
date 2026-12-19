package com.ginger.client.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** A saved Roblox experience. `placeId` is what the roblox:// deep link needs. */
data class Experience(
    val placeId: Long,
    val name: String,
    val creator: String = "",
    val verified: Boolean = false,
    val lastPlayed: Long = 0L,
) {
    val deepLink: String get() = "roblox://placeId=$placeId"
}

/** Experiences the user can launch straight into. Persisted as JSON in SharedPreferences. */
class ExperienceStore(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.experiences", Context.MODE_PRIVATE)

    fun all(): List<Experience> {
        val raw = prefs.getString("items", null) ?: return seed().also { save(it) }
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Experience(o.getLong("placeId"), o.getString("name"), o.optString("creator"), o.optBoolean("verified"), o.optLong("last"))
            }
        }.getOrElse { seed() }
    }

    fun save(items: List<Experience>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("placeId", it.placeId).put("name", it.name).put("creator", it.creator).put("verified", it.verified).put("last", it.lastPlayed)) }
        prefs.edit().putString("items", a.toString()).apply()
    }

    private fun seed() = listOf(
        Experience(4924922222, "Brookhaven RP", "Wolfpaq", true),
        Experience(2753915549, "Blox Fruits", "Gamer Robot Inc", true),
        Experience(6516141723, "DOORS", "LSPLASH", true),
        Experience(1962086868, "Tower of Hell", "YXCeptional Studios", true),
        Experience(920587237, "Adopt Me!", "Uplift Games", true),
        Experience(286090429, "Arsenal", "ROLVe Community", true),
        Experience(606849621, "Jailbreak", "Badimo", true),
        Experience(142823291, "Murder Mystery 2", "Nikilis", true),
    )

    companion object {
        /** Accepts a bare place id or any roblox.com/games/<id>/... link. */
        fun parsePlaceId(input: String): Long? {
            val t = input.trim()
            t.toLongOrNull()?.let { return it }
            return Regex("""(?:games/|placeId=)(\d{3,})""").find(t)?.groupValues?.get(1)?.toLongOrNull()
        }
    }
}

/** Best-effort public metadata lookups. Every call can fail; callers must tolerate null. */
object RobloxApi {
    private val icons = ConcurrentHashMap<Long, Bitmap>()
    private val iconUrls = ConcurrentHashMap<Long, String>()

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        c.requestMethod = "GET"; c.setRequestProperty("Accept", "application/json")
        if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()

    private fun universeOf(placeId: Long): Long? =
        get("https://apis.roblox.com/universes/v1/places/$placeId/universe")?.let { runCatching { JSONObject(it).getLong("universeId") }.getOrNull() }

    /** Returns the experience with name/creator filled in, or null when offline or unknown. */
    fun lookup(placeId: Long): Experience? {
        val u = universeOf(placeId) ?: return null
        val body = get("https://games.roblox.com/v1/games?universeIds=$u") ?: return null
        val d = runCatching { JSONObject(body).getJSONArray("data").getJSONObject(0) }.getOrNull() ?: return null
        val creator = d.optJSONObject("creator")
        get("https://thumbnails.roblox.com/v1/games/icons?universeIds=$u&returnPolicy=PlaceHolder&size=256x256&format=Png&isCircular=false")
            ?.let { runCatching { JSONObject(it).getJSONArray("data").getJSONObject(0).getString("imageUrl") }.getOrNull() }
            ?.let { iconUrls[placeId] = it }
        return Experience(placeId, d.optString("name", "Place $placeId"), creator?.optString("name") ?: "", creator?.optBoolean("hasVerifiedBadge") ?: false)
    }

    /** Downloads (once) and caches the icon. Blocking: call from an IO dispatcher. */
    fun icon(placeId: Long): Bitmap? {
        icons[placeId]?.let { return it }
        val url = iconUrls[placeId] ?: run { lookup(placeId); iconUrls[placeId] } ?: return null
        val bmp = runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
        icons[placeId] = bmp
        return bmp
    }
}
