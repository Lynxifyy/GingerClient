package com.ginger.client.host.inproc

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.util.UUID

/**
 * Deep links into a Roblox experience.
 *
 * Roblox's own client builds `roblox://placeId=<id>&gameInstanceId=<guid>&callId=<guid>`
 * (see the format strings in the shipped dex) and its exported
 * `com.roblox.client.ActivityProtocolLaunch` accepts the `roblox` scheme, the
 * `robloxmobile` scheme and `https://www.roblox.com/games/...`. Every candidate below is a
 * public entry point; nothing is patched and no extra permission is used.
 */
internal object RobloxLink {
    const val PACKAGE = "com.roblox.client"
    private const val LAUNCHER_ALIAS = "com.roblox.client.startup.LauncherAliasMain"

    /** The URI Roblox itself generates for a join. */
    fun uri(placeId: Long, withIds: Boolean = true): Uri {
        val base = "roblox://placeId=$placeId"
        if (!withIds) return Uri.parse(base)
        val guid = UUID.randomUUID().toString()
        return Uri.parse("$base&gameInstanceId=$guid&callId=$guid")
    }

    fun joinIntent(placeId: Long, withIds: Boolean = true): Intent =
        Intent(Intent.ACTION_VIEW, uri(placeId, withIds)).setPackage(PACKAGE)

    fun webIntent(placeId: Long): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.roblox.com/games/$placeId/")).setPackage(PACKAGE)

    /** Launcher entry. Some package managers return null for the alias, so it is built by name. */
    fun homeIntent(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(PACKAGE)
            ?: Intent(Intent.ACTION_MAIN)
                .setClassName(PACKAGE, LAUNCHER_ALIAS)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .takeIf { resolves(context, it) }

    /** Ordered candidates: exact join first, then the web form, then plain Roblox. */
    fun candidates(context: Context, placeId: Long?): List<Intent> = buildList {
        if (placeId != null && placeId > 0) {
            add(joinIntent(placeId))
            add(joinIntent(placeId, withIds = false))
            add(webIntent(placeId))
        }
        homeIntent(context)?.let { add(it) }
    }

    fun resolves(context: Context, intent: Intent): Boolean = runCatching {
        context.packageManager.resolveActivity(intent, 0) != null
    }.getOrDefault(false)

    /** Human readable description of a candidate, used in the launch log. */
    fun describe(intent: Intent): String = when {
        intent.data?.scheme == "roblox" -> "roblox://placeId=${intent.data?.getQueryParameter("placeId") ?: intent.data}"
        intent.data?.host == "www.roblox.com" -> "roblox.com/games/${intent.data?.pathSegments?.getOrNull(1) ?: ""}"
        else -> "Roblox launcher"
    }
}
