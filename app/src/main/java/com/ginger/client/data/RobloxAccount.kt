package com.ginger.client.data

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A social link Roblox shows on the authenticated profile. */
data class SocialLink(val type: String, val url: String)

/** One game from the account's real Roblox favorites list. */
data class FavoriteGame(
    val universeId: Long,
    val placeId: Long,
    val name: String,
    val creator: String = "",
)

/**
 * The authenticated half of a Roblox account. The cookie is never part of this object
 * and is never logged; it lives in [RobloxCookieStore].
 */
data class RobloxAccount(
    val userId: Long,
    val username: String,
    val displayName: String,
    val description: String,
    val created: String,
    val avatarUrl: String? = null,
    val verified: Boolean = false,
    val friendCount: Int = 0,
    val followerCount: Int = 0,
    val favorites: List<FavoriteGame> = emptyList(),
    val socialLinks: List<SocialLink> = emptyList(),
)

class RobloxAccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.roblox.account", Context.MODE_PRIVATE)

    fun load(): RobloxAccount? {
        val raw = prefs.getString("account", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val favorites = o.optJSONArray("favorites")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        add(FavoriteGame(f.optLong("universe"), f.optLong("place"), f.optString("name"), f.optString("creator")))
                    }
                }
            }.orEmpty()
            val social = o.optJSONArray("social")?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        add(SocialLink(s.optString("type"), s.optString("url")))
                    }
                }
            }.orEmpty()
            RobloxAccount(
                o.getLong("id"), o.optString("username"), o.optString("display"),
                o.optString("description"), o.optString("created"), o.optString("avatar").takeIf { it.isNotBlank() },
                o.optBoolean("verified"), o.optInt("friends"), o.optInt("followers"), favorites, social,
            )
        }.getOrNull()
    }

    fun save(a: RobloxAccount) {
        val favorites = JSONArray().apply {
            a.favorites.forEach { put(JSONObject().put("universe", it.universeId).put("place", it.placeId).put("name", it.name).put("creator", it.creator)) }
        }
        val social = JSONArray().apply {
            a.socialLinks.forEach { put(JSONObject().put("type", it.type).put("url", it.url)) }
        }
        prefs.edit().putString(
            "account",
            JSONObject().put("id", a.userId).put("username", a.username).put("display", a.displayName)
                .put("description", a.description).put("created", a.created).put("avatar", a.avatarUrl ?: "")
                .put("verified", a.verified).put("friends", a.friendCount).put("followers", a.followerCount)
                .put("favorites", favorites).put("social", social).toString()
        ).apply()
    }

    fun clear() = prefs.edit().remove("account").apply()
}

/**
 * `.ROBLOSECURITY` is a credential. It is encrypted with an Android Keystore AES-GCM key
 * before it touches disk, and the plaintext never enters logs or crash reports.
 */
class RobloxCookieStore(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.roblox.session", Context.MODE_PRIVATE)

    fun load(): String? = runCatching {
        val packed = prefs.getString("cookie", null) ?: return null
        val raw = Base64.decode(packed, Base64.NO_WRAP)
        if (raw.size < 13) return null
        val iv = raw.copyOfRange(0, 12)
        val body = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(body), Charsets.UTF_8)
    }.getOrNull()

    fun save(cookie: String) {
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val packed = cipher.iv + cipher.doFinal(cookie.toByteArray(Charsets.UTF_8))
            prefs.edit().putString("cookie", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
        }
    }

    fun clear() = prefs.edit().remove("cookie").apply()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(ALIAS, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object { const val ALIAS = "ginger.roblox.cookie.v1" }
}
