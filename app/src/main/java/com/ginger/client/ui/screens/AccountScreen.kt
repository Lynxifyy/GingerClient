package com.ginger.client.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ginger.client.data.ProfileMeta
import com.ginger.client.data.RobloxAccount
import com.ginger.client.data.RobloxApi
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
@Composable
fun AccountScreen(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    val s = state.settings
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight()) {
            LazyVerticalGrid(
                GridCells.Adaptive(220.dp), Modifier.fillMaxSize().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(s.profileList, key = { it }) { name ->
                    val meta = s.profile(name)
                    GCard(Modifier.fillMaxWidth().animateItem(), selected = name == s.profileId, onClick = { state.updateSettings { it.copy(profileId = name) } }) {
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
                item {
                    GCard(Modifier.fillMaxWidth(), onClick = { adding = true }) {
                        Row(Modifier.padding(12.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(GI.Plus, null, Modifier.size(18.dp), tint = GColor.Mid); Text("New profile", style = GType.Body.copy(color = GColor.Mid))
                        }
                    }
                }
            }
        }
        SidePanel(320.dp) {
            SegTabs(listOf("Profile", "Roblox"), tab, { tab = it }, Modifier.fillMaxWidth())
            if (tab == 0) {
                val meta = s.profile(s.profileId)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(s.profileId, meta.color, meta.icon, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(s.profileId, style = GType.Title)
                        Text(meta.note.ifBlank { "Active launch profile" }, style = GType.Mid, maxLines = 2)
                    }
                }
                HDivider()
                Column {
                    InfoRow("Quality", s.quality)
                    InfoRow("Frame cap", if (s.fpsUnlock) "Unlocked" else "${s.fpsCap} fps")
                    InfoRow("Luau mods", if (s.luauMods) "On" else "Off", last = true)
                }
                Spacer(Modifier.weight(1f))
                GButton("Customize profile", { editing = s.profileId }, Modifier.fillMaxWidth(), GI.Palette, BtnKind.Primary, height = 38.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GButton("Duplicate", { state.duplicateProfile(s.profileId) }, Modifier.weight(1f), GI.Copy)
                    GButton("Delete", { state.removeProfile(s.profileId) }, Modifier.weight(1f), GI.Trash, BtnKind.Danger, enabled = s.profileList.size > 1)
                }
            } else {
                RobloxAccountPanel(state)
            }
        }
    }
    if (adding) ProfileEditor(state, null) { adding = false }
    editing?.let { old -> ProfileEditor(state, old) { editing = null } }
}

@Composable
private fun ColumnScope.RobloxAccountPanel(state: AppState) {
    val account = state.account
    if (account == null) {
        Text("Linked Roblox account", style = GType.Title)
        Text(
            "Roblox keeps its session private, so Ginger cannot read the account signed into the Roblox app. Link the same username here and Ginger will show its public profile, description and exact join date.",
            style = GType.Mid,
        )
        var input by remember { mutableStateOf("") }
        GField(input, { input = it }, Modifier.fillMaxWidth(), "Username or user id")
        state.accountError?.let { Text(it, style = GType.Label.copy(color = GColor.Amber)) }
        GButton("Link account", { state.linkAccount(input) }, Modifier.fillMaxWidth(), GI.Account, BtnKind.Primary, enabled = !state.accountLoading, height = 38.dp)
        if (state.accountLoading) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), color = LocalAccent.current.color, strokeWidth = 2.dp)
            Text("Looking up Roblox...", style = GType.Mid)
        }
        Spacer(Modifier.weight(1f))
        RobloxAppInfo(state)
    } else {
        RobloxProfile(account)
        state.accountError?.let { Text(it, style = GType.Label.copy(color = GColor.Amber)) }
        Spacer(Modifier.weight(1f))
        GButton("Refresh profile", { state.linkAccount(account.username) }, Modifier.fillMaxWidth(), GI.Refresh, enabled = !state.accountLoading)
        GButton("Unlink", { state.unlinkAccount() }, Modifier.fillMaxWidth(), GI.Logout, BtnKind.Danger)
        HDivider()
        RobloxAppInfo(state)
    }
}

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
