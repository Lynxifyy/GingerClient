package com.ginger.client.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ginger.client.data.ProfileMeta
import com.ginger.client.data.RobloxAccount
import com.ginger.client.data.RobloxApi
import com.ginger.client.data.SocialLink
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Local launch profiles plus the public Roblox account linked to this device.
 * Roblox sign-in itself stays inside the Roblox app; Ginger never sees a password or cookie.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountScreen(state: AppState) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val s = state.settings

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RobloxAccountPanel(state)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Launch profiles", style = GType.Title)
                Text("Performance and Luau settings applied when Roblox starts.", style = GType.Mid)
            }
            GButton("New profile", { adding = true }, icon = GI.Plus, height = 34.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            s.profileList.forEach { name ->
                val meta = s.profile(name)
                GCard(Modifier.width(230.dp), selected = name == s.profileId, onClick = { state.updateSettings { it.copy(profileId = name) } }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProfileAvatar(name, meta.color, meta.icon, 40.dp)
                        Column(Modifier.weight(1f)) {
                            Text(name, style = GType.Title)
                            Text(meta.note.ifBlank { "Launch profile" }, style = GType.Mid, maxLines = 1)
                        }
                        if (name == s.profileId) Tag("Active")
                    }
                }
            }
        }
        val meta = s.profile(s.profileId)
        GCard(Modifier.fillMaxWidth().height(78.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileAvatar(s.profileId, meta.color, meta.icon, 44.dp)
                Column(Modifier.weight(1f)) {
                    Text("${s.profileId} · active", style = GType.Title)
                    Text("Quality ${s.quality} · ${if (s.fpsUnlock) "FPS unlocked" else "${s.fpsCap} fps"} · Luau ${if (s.luauMods) "on" else "off"}", style = GType.Mid)
                }
                GButton("Customize", { editing = s.profileId }, icon = GI.Palette, height = 32.dp)
                GButton("Duplicate", { state.duplicateProfile(s.profileId) }, icon = GI.Copy, height = 32.dp)
                GButton("Delete", { state.removeProfile(s.profileId) }, icon = GI.Trash, kind = BtnKind.Danger, enabled = s.profileList.size > 1, height = 32.dp)
            }
        }
    }

    if (state.signInOpen) {
        RobloxSignInDialog(
            onCookie = { state.signInWithCookie(it) },
            onDismiss = { state.closeSignIn() },
        )
    }
    if (adding) ProfileEditor(state, null) { adding = false }
    editing?.let { old -> ProfileEditor(state, old) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.RobloxAccountPanel(state: AppState) {
    val account = state.account
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (account == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(64.dp).clip(CircleShape).background(GColor.Card), contentAlignment = Alignment.Center) {
                        Icon(GI.Account, null, Modifier.size(30.dp), tint = GColor.Mid)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Roblox account", style = GType.Title.copy(fontSize = 18.sp))
                        Text("Sign in once on roblox.com. Ginger then shows your real profile, favorites, social links and counts without asking for a username.", style = GType.Mid)
                    }
                    GButton("Sign in", { state.openSignIn() }, icon = GI.Account, kind = BtnKind.Primary, enabled = !state.accountLoading, height = 38.dp)
                }
                if (state.accountLoading) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = LocalAccent.current.color, strokeWidth = 2.dp)
                    Text("Validating Roblox session...", style = GType.Mid)
                }
                state.accountError?.let { Text(it, style = GType.Label.copy(color = GColor.Amber)) }
                return@Column
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AvatarImage(account, 72.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(account.displayName.ifBlank { account.username }, style = GType.Title.copy(fontSize = 20.sp), maxLines = 1)
                        if (account.verified) Verified()
                    }
                    Text("@${account.username}", style = GType.Mid)
                    Text("ID ${account.userId} · joined ${shortDate(account.created)}", style = GType.Label.copy(color = GColor.Low))
                }
                Tag("Signed in")
                GButton("Refresh", { state.refreshAccount() }, icon = GI.Refresh, enabled = !state.accountLoading, height = 32.dp)
                GButton("Sign out", { state.unlinkAccount() }, icon = GI.Logout, kind = BtnKind.Danger, height = 32.dp)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Friends", account.friendCount.toString(), Modifier.weight(1f))
                StatTile("Followers", account.followerCount.toString(), Modifier.weight(1f))
                StatTile("Favorite games", account.favorites.size.toString(), Modifier.weight(1f))
                StatTile("Social links", account.socialLinks.size.toString(), Modifier.weight(1f))
            }

            if (state.accountLoading) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = LocalAccent.current.color, strokeWidth = 2.dp)
                Text("Refreshing Roblox account...", style = GType.Mid)
            }
            state.accountError?.let { Text(it, style = GType.Label.copy(color = GColor.Amber)) }

            HDivider()
            Text("About", style = GType.Label)
            Text(account.description.ifBlank { "This account has no public description." }, style = GType.Mid, maxLines = 8)

            if (account.socialLinks.isNotEmpty()) {
                HDivider()
                Text("Social links", style = GType.Label)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    account.socialLinks.forEach { SocialChip(it) }
                }
            }

            HDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Favorite games", style = GType.Label, modifier = Modifier.weight(1f))
                Text("From your Roblox favorites", style = GType.Label.copy(color = GColor.Low))
            }
            if (account.favorites.isEmpty()) {
                Text("No public favorites found for this account.", style = GType.Mid)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    account.favorites.take(10).forEach { game ->
                        GCard(Modifier.width(156.dp), onClick = {
                            state.selectExperience(
                                com.ginger.client.data.Experience(game.placeId, game.name, game.creator, universeId = game.universeId),
                            )
                            state.go(Tab.Launch)
                        }) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Thumb(game.name, Modifier.fillMaxWidth().height(78.dp), 18, universeId = game.universeId)
                                Text(game.name, style = GType.Body.copy(fontSize = 12.sp), maxLines = 2)
                                Text(game.creator.ifBlank { "Roblox" }, style = GType.Label.copy(color = GColor.Low), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AvatarImage(account: RobloxAccount, size: androidx.compose.ui.unit.Dp) {
    val avatar by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, account.userId) {
        value = withContext(Dispatchers.IO) { RobloxApi.avatarBitmap(account.avatarUrl)?.asImageBitmap() }
    }
    Box(Modifier.size(size).clip(CircleShape).background(GColor.Card), contentAlignment = Alignment.Center) {
        val a = avatar
        if (a != null) androidx.compose.foundation.Image(a, account.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(account.displayName.take(1).uppercase(), style = GType.Title.copy(fontSize = 24.sp), color = GColor.Mid)
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Column {
            Text(value, style = GType.Title.copy(fontSize = 18.sp))
            Text(label, style = GType.Label.copy(color = GColor.Low))
        }
    }
}

@Composable
private fun SocialChip(link: SocialLink) {
    val ctx = LocalContext.current
    val icon = socialIcon(link.type)
    val brand = socialColor(link.type)
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(GColor.Field).border(1.dp, GColor.Border, RoundedCornerShape(10.dp))
            .clickable(remember { MutableInteractionSource() }, null) {
                runCatching {
                    val url = if (link.url.startsWith("http")) link.url else "https://${link.url}"
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) Icon(painterResource(icon), link.type, Modifier.size(16.dp), tint = brand)
        Text(link.type, style = GType.Body.copy(fontSize = 12.sp))
    }
}

private fun socialIcon(type: String): Int? = when (type.lowercase()) {
    "x", "twitter" -> com.ginger.client.R.drawable.ic_social_x
    "youtube" -> com.ginger.client.R.drawable.ic_social_youtube
    "twitch" -> com.ginger.client.R.drawable.ic_social_twitch
    "discord" -> com.ginger.client.R.drawable.ic_social_discord
    "facebook" -> com.ginger.client.R.drawable.ic_social_facebook
    "instagram" -> com.ginger.client.R.drawable.ic_social_instagram
    "tiktok" -> com.ginger.client.R.drawable.ic_social_tiktok
    "guilded" -> com.ginger.client.R.drawable.ic_social_guilded
    else -> null
}

private fun socialColor(type: String): Color = when (type.lowercase()) {
    "youtube" -> Color(0xFFFF0000)
    "twitch" -> Color(0xFF9146FF)
    "discord" -> Color(0xFF5865F2)
    "facebook" -> Color(0xFF0866FF)
    "instagram" -> Color(0xFFFF0069)
    "tiktok", "x", "twitter" -> Color.White
    "guilded" -> Color(0xFFF5C400)
    else -> GColor.Mid
}

private fun shortDate(iso: String): String = runCatching {
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).withZone(ZoneId.systemDefault()).format(Instant.parse(iso))
}.getOrDefault(iso.ifBlank { "Unknown" })

@Composable
private fun RobloxProfile(account: RobloxAccount) {
    val avatar by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, account.userId) {
        value = withContext(Dispatchers.IO) { RobloxApi.avatarBitmap(account.avatarUrl)?.asImageBitmap() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(GColor.Card), contentAlignment = Alignment.Center) {
            val a = avatar
            if (a != null) androidx.compose.foundation.Image(a, account.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(account.displayName.take(1).uppercase(), style = GType.Title.copy(fontSize = 22.sp), color = GColor.Mid)
        }
        Column(Modifier.weight(1f)) {
            Text(account.displayName.ifBlank { account.username }, style = GType.Title.copy(fontSize = 16.sp), maxLines = 1)
            Text("@${account.username}", style = GType.Mid)
            Text("ID ${account.userId}", style = GType.Label.copy(color = GColor.Low))
        }
        Tag("Linked")
    }
    HDivider()
    Text("Profile description", style = GType.Label)
    Text(account.description.ifBlank { "This account has no public description." }, style = GType.Mid, maxLines = 6)
    HDivider()
    Column {
        InfoRow("Joined", joinDate(account.created))
        InfoRow("Account id", account.userId.toString(), last = true)
    }
    Text(
        "Joined is the exact public creation timestamp from Roblox, shown in your timezone.",
        style = GType.Label.copy(color = GColor.Low),
    )
}

@Composable
private fun RobloxAppInfo(state: AppState) {
    val v = state.bridge.robloxVersion()
    Column {
        SettingRow("Roblox app") { Tag(if (v != null) "Installed" else "Not found", v != null) }
        InfoRow("Version", v ?: "n/a")
        InfoRow("Distribution", state.bridge.robloxDistribution() ?: "n/a")
        InfoRow("Package", "com.roblox.client", last = true)
    }
    Text("Sign-in happens inside the Roblox app. This link is public metadata only.", style = GType.Label.copy(color = GColor.Low))
}

private fun joinDate(iso: String): String = runCatching {
    val t = Instant.parse(iso)
    DateTimeFormatter.ofPattern("MMM d, yyyy 'at' HH:mm z", Locale.US).withZone(ZoneId.systemDefault()).format(t)
}.getOrDefault(iso.ifBlank { "Unknown" })

@Composable
private fun ProfileEditor(state: AppState, oldName: String?, onClose: () -> Unit) {
    val existing = oldName?.let { state.settings.profile(it) }
    var name by remember { mutableStateOf(oldName ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var color by remember { mutableStateOf(existing?.color ?: "ember") }
    var icon by remember { mutableStateOf(existing?.icon ?: "account") }
    var error by remember { mutableStateOf<String?>(null) }
    val icons = listOf("account", "rocket", "star", "heart", "bolt", "shield", "palette", "cube")
    Dialog(onClose) {
        Panel(Modifier.widthIn(max = 420.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (oldName == null) "New profile" else "Customize profile", style = GType.Title)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(name.ifBlank { "?" }, color, icon, 48.dp)
                    GField(name, { name = it }, Modifier.weight(1f), "Profile name")
                }
                GField(note, { note = it }, Modifier.fillMaxWidth(), "Note (optional)")
                Text("Colour", style = GType.Label)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Accents.all.forEach { a ->
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(a.color)
                                .border(if (a.id == color) 2.dp else 0.dp, GColor.Text, CircleShape)
                                .clickable(remember { MutableInteractionSource() }, null) { color = a.id }
                        )
                    }
                }
                Text("Icon", style = GType.Label)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    icons.forEach { id ->
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(if (id == icon) GColor.CardHi else GColor.Field)
                                .border(1.dp, if (id == icon) Accents.byId(color).color else GColor.Border, RoundedCornerShape(9.dp))
                                .clickable(remember { MutableInteractionSource() }, null) { icon = id },
                            contentAlignment = Alignment.Center,
                        ) { Icon(profileIcon(id), id, Modifier.size(18.dp), tint = if (id == icon) Accents.byId(color).color else GColor.Mid) }
                    }
                }
                error?.let { Text(it, style = GType.Label.copy(color = GColor.Red)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GButton("Cancel", onClose)
                    GButton(
                        if (oldName == null) "Create" else "Save",
                        {
                            val ok = if (oldName == null) {
                                if (name.isBlank() || name in state.settings.profileList) { error = "Pick a unique name."; false }
                                else { state.addProfile(name, color, icon, note); true }
                            } else state.updateProfile(oldName, name, color, icon, note).also { if (!it) error = "That name is already used." }
                            if (ok) onClose()
                        },
                        kind = BtnKind.Primary,
                    )
                }
            }
        }
    }
}
