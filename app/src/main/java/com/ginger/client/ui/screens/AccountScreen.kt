package com.ginger.client.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.ginger.client.ui.components.*
import com.ginger.client.ui.shell.*
import com.ginger.client.ui.theme.*

/**
 * Profiles are local launch presets. Roblox sign-in itself stays inside the Roblox app;
 * GingerClient never sees or stores your password or cookie.
 */
@Composable
fun AccountScreen(state: AppState) {
    var tab by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    val s = state.settings
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel(Modifier.weight(1f).fillMaxHeight()) {
            LazyVerticalGrid(GridCells.Adaptive(220.dp), Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(s.profileList, key = { it }) { name ->
                    GCard(Modifier.fillMaxWidth().animateItem(), selected = name == s.profileId, onClick = { state.updateSettings { it.copy(profileId = name) } }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(name, 40.dp)
                            Column(Modifier.weight(1f)) { Text(name, style = GType.Title); Text("Launch profile", style = GType.Mid) }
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
        SidePanel(300.dp) {
            SegTabs(listOf("Profile", "Roblox"), tab, { tab = it }, Modifier.fillMaxWidth())
            if (tab == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(s.profileId, 48.dp)
                    Column { Text(s.profileId, style = GType.Title); Text("Active profile", style = GType.Mid) }
                }
                HDivider()
                Column {
                    InfoRow("Quality", s.quality)
                    InfoRow("Frame cap", if (s.fpsUnlock) "Unlocked" else "${s.fpsCap} fps")
                    InfoRow("Luau mods", if (s.luauMods) "On" else "Off", last = true)
                }
                Spacer(Modifier.weight(1f))
                GButton("Delete profile", { state.removeProfile(s.profileId) }, Modifier.fillMaxWidth(), GI.Trash, BtnKind.Danger, enabled = s.profileList.size > 1, height = 40.dp)
            } else {
                val v = state.bridge.robloxVersion()
                Column {
                    SettingRow("Roblox app") { Tag(if (v != null) "Installed" else "Not found", v != null) }
                    InfoRow("Version", v ?: "n/a")
                    InfoRow("Package", "com.roblox.client", last = true)
                }
                Text("Sign in inside the Roblox app. GingerClient never sees your password or cookie.", style = GType.Mid)
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        Dialog({ adding = false }) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("New profile", style = GType.Title)
                    GField(name, { name = it }, Modifier.fillMaxWidth(), "Profile name")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { GButton("Cancel", { adding = false }); GButton("Create", { state.addProfile(name); adding = false }, kind = BtnKind.Primary) }
                }
            }
        }
    }
}
