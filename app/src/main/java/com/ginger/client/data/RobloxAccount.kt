package com.ginger.client.data

import android.content.Context
import org.json.JSONObject

/** The public half of a Roblox account. No cookie, token, or password is stored. */
data class RobloxAccount(
    val userId: Long,
    val username: String,
    val displayName: String,
    val description: String,
    val created: String,
    val avatarUrl: String? = null,
)

class RobloxAccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("ginger.roblox.account", Context.MODE_PRIVATE)

    fun load(): RobloxAccount? {
        val raw = prefs.getString("account", null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            RobloxAccount(
                o.getLong("id"), o.optString("username"), o.optString("display"),
                o.optString("description"), o.optString("created"), o.optString("avatar").takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    fun save(a: RobloxAccount) {
        prefs.edit().putString(
            "account",
            JSONObject().put("id", a.userId).put("username", a.username).put("display", a.displayName)
                .put("description", a.description).put("created", a.created).put("avatar", a.avatarUrl ?: "").toString()
        ).apply()
    }

    fun clear() = prefs.edit().remove("account").apply()
}
