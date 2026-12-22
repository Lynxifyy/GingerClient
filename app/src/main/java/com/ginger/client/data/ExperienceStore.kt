package com.ginger.client.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A saved Roblox experience. `placeId` is what the roblox:// deep link needs. */
data class Experience(
    val placeId: Long,
    val name: String,
    val creator: String = "",
    val verified: Boolean = false,
    val lastPlayed: Long = 0L,
    val universeId: Long = 0L,
    val playing: Long = 0L,
    val description: String = "",
) {
    val deepLink: String get() = "roblox://placeId=$placeId"
}

/** One page of Roblox search results. */
data class SearchPage(val items: List<Experience>, val nextPageToken: String?)

/** Experiences the user can launch straight into. Persisted as JSON in SharedPreferences. */
class ExperienceStore(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.experiences", Context.MODE_PRIVATE)

    fun all(): List<Experience> {
        val raw = prefs.getString("items", null) ?: return seed().also { save(it) }
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Experience(
                    placeId = o.getLong("placeId"),
                    name = o.getString("name"),
                    creator = o.optString("creator"),
                    verified = o.optBoolean("verified"),
                    lastPlayed = o.optLong("last"),
                    universeId = o.optLong("universe"),
                    playing = o.optLong("playing"),
                    description = o.optString("description"),
                )
            }
        }.getOrElse { seed() }
    }

    fun save(items: List<Experience>) {
        val a = JSONArray()
        items.forEach {
            a.put(
                JSONObject().put("placeId", it.placeId).put("name", it.name).put("creator", it.creator)
                    .put("verified", it.verified).put("last", it.lastPlayed)
                    .put("universe", it.universeId).put("playing", it.playing).put("description", it.description)
            )
        }
        prefs.edit().putString("items", a.toString()).apply()
    }

    private fun seed() = listOf(
        Experience(4924922222, "Brookhaven RP", "Wolfpaq", true, universeId = 1686885941),
        Experience(2753915549, "Blox Fruits", "Gamer Robot Inc", true),
        Experience(6516141723, "DOORS", "LSPLASH", true),
        Experience(1962086868, "Tower of Hell", "YXCeptional Studios", true),
        Experience(920587237, "Adopt Me!", "Uplift Games", true),
        Experience(286090429, "Arsenal", "ROLVe Community", true),
        Experience(606849621, "Jailbreak", "Badimo", true),
        Experience(142823291, "Murder Mystery 2", "Nikilis", true),
        Experience(370731277, "MeepCity", "Alexnewtron", true),
        Experience(192800, "Work at a Pizza Place", "Dued1", true),
        Experience(189707, "Natural Disaster Survival", "Stickmasterluke", true),
        Experience(4623386862, "Piggy", "MiniToon", true),
        Experience(7997583687, "Rainbow Friends", "Roy & Charlet", true),
        Experience(6872265039, "BedWars", "Easy.gg", true),
        Experience(8737899170, "Pet Simulator 99", "BIG Games", true),
        Experience(126884695634066, "Grow a Garden", "Splitting Point Studios", true),
        Experience(109983668079237, "Steal a Brainrot", "SAB", true),
        Experience(15101393044, "Dress to Impress", "Gigi", true),
        Experience(16043249177, "Fisch", "Crescent Studios", true),
        Experience(7954620864, "99 Nights in the Forest", "Voided", true),
        Experience(15098474816, "Pressure", "Urbanshade", true),
        Experience(116495829188952, "Dead Rails", "RCM", true),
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
    private val icons = ConcurrentHashMap<String, Bitmap>()
    private val iconUrls = ConcurrentHashMap<String, String>()
    private val universeByPlace = ConcurrentHashMap<Long, Long>()
    private val placeByUniverse = ConcurrentHashMap<Long, Long>()

    private fun open(url: String, cookie: String? = null): HttpURLConnection? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 7000; c.readTimeout = 7000
        c.requestMethod = "GET"
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "GingerClient/0.1 (Android)")
        cookie?.takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Cookie", ".ROBLOSECURITY=$it") }
        c
    }.getOrNull()

    private fun get(url: String, cookie: String? = null): String? = runCatching {
        val c = open(url, cookie) ?: return null
        if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()

    fun cleanCookie(raw: String): String =
        raw.trim().removePrefix(".ROBLOSECURITY=").substringBefore(';').trim()

    /** The cookie's own account. This is the only call that proves the session is live. */
    fun authenticated(cookie: String): JSONObject? {
        val value = cleanCookie(cookie)
        if (value.isBlank()) return null
        val body = get("https://users.roblox.com/v1/users/authenticated", value) ?: return null
        return runCatching { JSONObject(body) }.getOrNull()
    }

    /** The authenticated user's profile description is private to that session. */
    fun ownDescription(cookie: String): String {
        val value = cleanCookie(cookie)
        val body = get("https://users.roblox.com/v1/description", value) ?: return ""
        return runCatching { JSONObject(body).optString("description", "") }.getOrDefault("")
    }

    fun friendsCount(userId: Long): Int =
        get("https://friends.roblox.com/v1/users/$userId/friends/count")
            ?.let { runCatching { JSONObject(it).optInt("count", 0) }.getOrNull() } ?: 0

    fun followersCount(userId: Long): Int =
        get("https://friends.roblox.com/v1/users/$userId/followers/count")
            ?.let { runCatching { JSONObject(it).optInt("count", 0) }.getOrNull() } ?: 0

    fun favoriteGames(userId: Long): List<FavoriteGame> {
        val body = get("https://games.roblox.com/v2/users/$userId/favorite/games?limit=10&sortOrder=Desc") ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val root = o.optJSONObject("rootPlace")
                val universe = o.optLong("id", 0L)
                if (universe == 0L) continue
                add(FavoriteGame(universe, root?.optLong("id", 0L) ?: 0L, o.optString("name", "Experience"), o.optJSONObject("creator")?.optString("name").orEmpty()))
            }
        }
    }

    /** Social links are private metadata, so this needs the same session cookie. */
    fun socialLinks(userId: Long, cookie: String): List<SocialLink> {
        val value = cleanCookie(cookie)
        val endpoints = listOf(
            "https://users.roblox.com/v1/users/$userId/social-links",
            "https://accountsettings.roblox.com/v1/users/$userId/social-links",
        )
        for (url in endpoints) {
            val body = get(url, value) ?: continue
            val arr = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: continue
            val links = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val type = o.optString("type").ifBlank { o.optString("name") }
                    val link = o.optString("url").ifBlank { o.optString("value") }
                    if (type.isNotBlank() && link.isNotBlank()) add(SocialLink(type, link))
                }
            }
            if (links.isNotEmpty()) return links
        }
        return emptyList()
    }

    /** Builds the complete account from the live session plus public counters. */
    fun account(cookie: String): RobloxAccount? {
        val value = cleanCookie(cookie)
        val me = authenticated(value) ?: return null
        val id = me.optLong("id", 0L)
        if (id == 0L) return null
        val public = userProfile(id) ?: return null
        return public.copy(
            description = ownDescription(value).ifBlank { public.description },
            verified = me.optBoolean("hasVerifiedBadge", public.verified),
            friendCount = friendsCount(id),
            followerCount = followersCount(id),
            favorites = favoriteGames(id),
            socialLinks = socialLinks(id, value),
        )
    }

    private fun postJson(url: String, body: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 7000; c.readTimeout = 7000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "GingerClient/0.1 (Android)")
        c.outputStream.use { it.write(body.toByteArray()) }
        if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()

    fun universeId(placeId: Long): Long? {
        universeByPlace[placeId]?.let { return it }
        val id = get("https://apis.roblox.com/universes/v1/places/$placeId/universe")
            ?.let { runCatching { JSONObject(it).getLong("universeId") }.getOrNull() }
        if (id != null) universeByPlace[placeId] = id
        return id
    }

    fun placeId(universeId: Long): Long? {
        placeByUniverse[universeId]?.let { return it }
        val body = get("https://games.roblox.com/v1/games?universeIds=$universeId") ?: return null
        val id = runCatching { JSONObject(body).getJSONArray("data").getJSONObject(0).getLong("rootPlaceId") }.getOrNull()
        if (id != null) placeByUniverse[universeId] = id
        return id
    }

    /** Returns the experience with name/creator filled in, or null when offline or unknown. */
    fun lookup(placeId: Long): Experience? {
        val u = universeId(placeId) ?: return null
        val body = get("https://games.roblox.com/v1/games?universeIds=$u") ?: return null
        val d = runCatching { JSONObject(body).getJSONArray("data").getJSONObject(0) }.getOrNull() ?: return null
        val creator = d.optJSONObject("creator")
        val icon = get("https://thumbnails.roblox.com/v1/games/icons?universeIds=$u&returnPolicy=PlaceHolder&size=256x256&format=Png&isCircular=false")
            ?.let { runCatching { JSONObject(it).getJSONArray("data").getJSONObject(0).getString("imageUrl") }.getOrNull() }
        if (icon != null) {
            iconUrls["u$u"] = icon
            iconUrls["p$placeId"] = icon
        }
        return Experience(
            placeId = placeId,
            name = d.optString("name", "Place $placeId"),
            creator = creator?.optString("name") ?: "",
            verified = creator?.optBoolean("hasVerifiedBadge") ?: false,
            universeId = u,
            playing = d.optLong("playing", 0L),
            description = d.optString("description", ""),
        )
    }

    fun lookupUniverse(universeId: Long): Experience? {
        val body = get("https://games.roblox.com/v1/games?universeIds=$universeId") ?: return null
        val d = runCatching { JSONObject(body).getJSONArray("data").getJSONObject(0) }.getOrNull() ?: return null
        val creator = d.optJSONObject("creator")
        val root = d.optLong("rootPlaceId", 0L)
        if (root > 0) placeByUniverse[universeId] = root
        val icon = get("https://thumbnails.roblox.com/v1/games/icons?universeIds=$universeId&returnPolicy=PlaceHolder&size=256x256&format=Png&isCircular=false")
            ?.let { runCatching { JSONObject(it).getJSONArray("data").getJSONObject(0).getString("imageUrl") }.getOrNull() }
        if (icon != null) {
            iconUrls["u$universeId"] = icon
            if (root > 0) iconUrls["p$root"] = icon
        }
        return Experience(
            placeId = root,
            name = d.optString("name", "Universe $universeId"),
            creator = creator?.optString("name") ?: "",
            verified = creator?.optBoolean("hasVerifiedBadge") ?: false,
            universeId = universeId,
            playing = d.optLong("playing", 0L),
            description = d.optString("description", ""),
        )
    }

    /** Roblox omni-search. Returns null on rate limit, offline, or an unexpected body. */
    fun search(query: String, pageToken: String = ""): SearchPage? {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val token = java.net.URLEncoder.encode(pageToken, "UTF-8")
        val url = "https://apis.roblox.com/search-api/omni-search?searchQuery=$q&pageToken=$token&sessionId=${UUID.randomUUID()}&pageType=all"
        val body = get(url) ?: return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val groups = root.optJSONArray("searchResults") ?: return SearchPage(emptyList(), null)
        val items = mutableListOf<Experience>()
        for (i in 0 until groups.length()) {
            val group = groups.optJSONObject(i) ?: continue
            if (group.optString("contentGroupType") != "Game") continue
            val contents = group.optJSONArray("contents") ?: continue
            for (j in 0 until contents.length()) {
                val c = contents.optJSONObject(j) ?: continue
                val u = c.optLong("universeId", 0L)
                if (u == 0L) continue
                items += Experience(
                    placeId = c.optLong("rootPlaceId", 0L),
                    name = c.optString("name", "Experience"),
                    creator = c.optString("creatorName", ""),
                    verified = c.optBoolean("creatorVerified", false),
                    universeId = u,
                    playing = c.optLong("playerCount", 0L),
                    description = c.optString("description", ""),
                )
            }
        }
        return SearchPage(items, root.optString("nextPageToken", "").takeIf { it.isNotBlank() })
    }

    fun userProfile(userId: Long): RobloxAccount? {
        val body = get("https://users.roblox.com/v1/users/$userId") ?: return null
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return RobloxAccount(
            userId = o.optLong("id", userId),
            username = o.optString("name", ""),
            displayName = o.optString("displayName", o.optString("name", "")),
            description = o.optString("description", ""),
            created = o.optString("created", ""),
            avatarUrl = avatarUrl(userId),
            verified = o.optBoolean("hasVerifiedBadge", false),
        )
    }

    fun userIdFor(username: String): Long? {
        val clean = username.trim().removePrefix("@")
        clean.toLongOrNull()?.let { return it }
        val body = postJson(
            "https://users.roblox.com/v1/usernames/users",
            JSONObject().put("usernames", JSONArray().put(clean)).put("excludeBannedUsers", true).toString(),
        ) ?: return null
        return runCatching {
            JSONObject(body).getJSONArray("data").getJSONObject(0).getLong("id")
        }.getOrNull()
    }

    fun avatarUrl(userId: Long): String? = get(
        "https://thumbnails.roblox.com/v1/users/avatar-headshot?userIds=$userId&size=150x150&format=Png&isCircular=true"
    )?.let { runCatching { JSONObject(it).getJSONArray("data").getJSONObject(0).getString("imageUrl") }.getOrNull() }

    /** Downloads (once) and caches the icon. Blocking: call from an IO dispatcher. */
    fun icon(placeId: Long): Bitmap? {
        val key = "p$placeId"
        icons[key]?.let { return it }
        var url = iconUrls[key]
        if (url == null) {
            // lookup() caches under the universe id; the place key is only an alias.
            val u = universeId(placeId)
            if (u != null) {
                url = iconUrls["u$u"]
                if (url == null) {
                    lookup(placeId)
                    url = iconUrls["u$u"]
                }
                if (url != null) iconUrls[key] = url
            }
        }
        if (url == null) return null
        val bmp = runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
        icons[key] = bmp
        return bmp
    }

    fun iconForUniverse(universeId: Long): Bitmap? {
        val key = "u$universeId"
        icons[key]?.let { return it }
        val url = iconUrls[key] ?: run { lookupUniverse(universeId); iconUrls[key] } ?: return null
        val bmp = runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
        icons[key] = bmp
        return bmp
    }

    fun avatarBitmap(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        val key = "a$url"
        icons[key]?.let { return it }
        val bmp = runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return null
        icons[key] = bmp
        return bmp
    }
}
