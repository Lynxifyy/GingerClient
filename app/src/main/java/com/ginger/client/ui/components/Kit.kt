package com.ginger.client.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.ui.theme.*

/** Flat container: solid fill, 1 dp hairline. No shadows, no gradients. */
@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = GColor.Surface, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(GRadius.Panel), content: @Composable BoxScope.() -> Unit) {
    Box(modifier.clip(shape).background(color).border(1.dp, GColor.Border, shape), content = content)
}

/** Tappable card. Pressed and selected states are colour changes only. */
@Composable
fun GCard(modifier: Modifier = Modifier, selected: Boolean = false, onClick: (() -> Unit)? = null, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(GRadius.Card), content: @Composable BoxScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val bg by animateColorAsState(if (pressed || selected) GColor.CardHi else GColor.Card, quick(), label = "bg")
    val br by animateColorAsState(if (selected) LocalAccent.current.color.copy(0.7f) else if (pressed) GColor.BorderHi else GColor.Border, quick(), label = "br")
    Box(
        modifier.clip(shape).background(bg).border(1.dp, br, shape)
            .then(if (onClick != null) Modifier.clickable(src, null, onClick = onClick) else Modifier),
        content = content,
    )
}

enum class BtnKind { Primary, Secondary, Ghost, Danger }

@Composable
fun GButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, kind: BtnKind = BtnKind.Secondary, enabled: Boolean = true, height: Dp = 36.dp) {
    val acc = LocalAccent.current.color
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val base = when (kind) { BtnKind.Primary -> acc; BtnKind.Danger -> GColor.Red.copy(0.14f); BtnKind.Secondary -> GColor.Card; BtnKind.Ghost -> Color.Transparent }
    val hi = when (kind) { BtnKind.Primary -> acc.copy(0.82f); BtnKind.Danger -> GColor.Red.copy(0.24f); else -> GColor.CardHi }
    val bg by animateColorAsState(if (pressed) hi else base, quick(), label = "b")
    val fg = when (kind) { BtnKind.Primary -> Color(0xFF16100B); BtnKind.Danger -> GColor.Red; else -> GColor.Text }
    val shape = RoundedCornerShape(GRadius.Field)
    Row(
        modifier.height(height).alpha(if (enabled) 1f else 0.4f).clip(shape).background(bg)
            .then(if (kind == BtnKind.Secondary) Modifier.border(1.dp, GColor.Border, shape) else Modifier)
            .clickable(src, null, enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = fg); Spacer(Modifier.width(7.dp)) }
        Text(text, style = GType.Body.copy(color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
    }
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, size: Dp = 40.dp, badge: String? = null) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val bg by animateColorAsState(if (active) GColor.CardHi else if (pressed) GColor.Card else Color.Transparent, quick(), label = "ib")
    val tint by animateColorAsState(if (active) GColor.Text else GColor.Mid, quick(), label = "it")
    Box(modifier.size(size).alpha(if (enabled) 1f else 0.35f).clip(RoundedCornerShape(10.dp)).background(bg).clickable(src, null, enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, Modifier.size(20.dp), tint = tint)
        if (badge != null) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(15.dp).background(GColor.Red, CircleShape), contentAlignment = Alignment.Center) { Text(badge, style = GType.Label.copy(color = Color.White, fontSize = 9.sp)) }
    }
}

@Composable
fun GToggle(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val acc = LocalAccent.current.color
    val track by animateColorAsState(if (checked) acc else GColor.BorderHi, quick(), label = "tr")
    val x by animateDpAsState(if (checked) 16.dp else 0.dp, quick(), label = "x")
    Box(modifier.size(36.dp, 20.dp).clip(CircleShape).background(track).clickable(remember { MutableInteractionSource() }, null) { onChange(!checked) }.padding(2.dp)) {
        Box(Modifier.offset(x = x).size(16.dp).background(if (checked) Color(0xFF16100B) else GColor.Text, CircleShape))
    }
}

@Composable
fun GSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, range: ClosedFloatingPointRange<Float> = 0f..1f) {
    val acc = LocalAccent.current.color
    var w by remember { mutableFloatStateOf(1f) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val f = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    fun set(x: Float) = onChange(range.start + (x / w).coerceIn(0f, 1f) * (range.endInclusive - range.start))
    Box(modifier.height(24.dp).onWidthChanged { w = it.toFloat().coerceAtLeast(1f) }.dragX({ set(it) }, { set(it) }, { set(it) }, {}), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(GColor.BorderHi))
        Box(Modifier.fillMaxWidth(f).height(4.dp).clip(CircleShape).background(acc))
        Box(Modifier.offset(x = (f * w / density).dp - 7.dp).size(14.dp).background(GColor.Text, CircleShape))
    }
}

@Composable
fun GChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) GColor.CardHi else Color.Transparent, quick(), label = "c")
    Text(
        text, style = GType.Label.copy(color = if (selected) GColor.Text else GColor.Mid),
        modifier = Modifier.clip(CircleShape).background(bg).border(1.dp, if (selected) GColor.BorderHi else GColor.Border, CircleShape).clickable(remember { MutableInteractionSource() }, null, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Segmented switch, like "Filters | Fitting room". The selected segment slides. */
@Composable
fun SegTabs(items: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    var w by remember { mutableFloatStateOf(0f) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    if (items.isEmpty()) return
    val seg = ((w / density - 6f) / items.size).coerceAtLeast(0f)
    val x by animateDpAsState(seg.dp * selected, quick(), label = "seg")
    Box(modifier.height(34.dp).clip(RoundedCornerShape(10.dp)).background(GColor.Field).onWidthChanged { w = it.toFloat().coerceAtLeast(1f) }.padding(3.dp)) {
        Box(Modifier.offset(x = x).width(seg.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(GColor.CardHi))
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, t ->
                Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { onSelect(i) }, contentAlignment = Alignment.Center) {
                    Text(t, style = GType.Body.copy(color = if (i == selected) GColor.Text else GColor.Mid))
                }
            }
        }
    }
}

@Composable
fun GField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, hint: String, icon: ImageVector? = null, mono: Boolean = false) {
    val shape = RoundedCornerShape(GRadius.Field)
    Row(modifier.height(38.dp).clip(shape).background(GColor.Field).border(1.dp, GColor.Border, shape).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = GColor.Low); Spacer(Modifier.width(8.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = GType.Body.copy(color = GColor.Low))
            // Without fillMaxWidth the field is only as wide as its text, so taps to the
            // right of a short value never focused it.
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = (if (mono) GType.Mono else GType.Body).copy(color = GColor.Text),
                cursorBrush = SolidColor(LocalAccent.current.color),
            )
        }
    }
}

/** Select that opens a menu. Looks like a field, works like a dropdown. */
@Composable
fun GSelect(value: String, options: List<String>, onSelect: (String) -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(GRadius.Field)
    Box(modifier) {
        Row(Modifier.fillMaxWidth().height(38.dp).clip(shape).background(GColor.Field).border(1.dp, GColor.Border, shape).clickable(remember { MutableInteractionSource() }, null) { open = true }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = GColor.Low); Spacer(Modifier.width(8.dp)) }
            Text(value, style = GType.Body.copy(color = GColor.Mid), modifier = Modifier.weight(1f), maxLines = 1)
            Icon(GI.ChevronDown, null, Modifier.size(14.dp), tint = GColor.Low)
        }
        DropdownMenu(open, { open = false }, containerColor = GColor.Card) {
            options.forEach { o -> DropdownMenuItem({ Text(o, style = GType.Body) }, { onSelect(o); open = false }) }
        }
    }
}

@Composable
fun Tag(text: String, good: Boolean = true) {
    Text(text, style = GType.Label.copy(color = if (good) GColor.Green else GColor.Mid, fontSize = 11.sp),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (good) GColor.GreenBg else GColor.CardHi).padding(horizontal = 9.dp, vertical = 4.dp))
}

@Composable
fun Verified(modifier: Modifier = Modifier) = Icon(GI.Verified, "Verified", modifier.size(13.dp), tint = GColor.Blue)

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(7.dp).background(color, CircleShape))

@Composable
fun HDivider() = Box(Modifier.fillMaxWidth().height(1.dp).background(GColor.Border))

/** Faded brand mark for empty areas. */
@Composable
fun Watermark(modifier: Modifier = Modifier, size: Dp = 64.dp) = Icon(GI.Logo, null, modifier.size(size), tint = GColor.Border)

/** The real launcher icon, clipped round. Used in the top bar and the About window. */
@Composable
fun GingerMark(size: Dp = 24.dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    // A bitmap, not the adaptive-icon XML: Compose cannot decode AdaptiveIconDrawable.
    val painter: Painter = painterResource(com.ginger.client.R.drawable.ginger_mark)
    androidx.compose.foundation.Image(
        painter, "GingerClient",
        modifier.size(size).clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClick) else Modifier),
        contentScale = ContentScale.Crop,
    )
}

/** Local profile avatar: a colour and an icon, not a letter. */
@Composable
fun ProfileAvatar(name: String, colorId: String, iconId: String, size: Dp = 32.dp) {
    val accent = Accents.byId(colorId)
    Box(Modifier.size(size).clip(CircleShape).background(accent.color.copy(0.20f)).border(1.dp, accent.color.copy(0.55f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(com.ginger.client.ui.theme.profileIcon(iconId), name, Modifier.size(size * 0.5f), tint = accent.color)
    }
}

/** Module icon in a tinted tile. */
@Composable
fun ModuleBadge(icon: ImageVector, color: Color, size: Dp = 34.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(9.dp)).background(color.copy(0.14f)).border(1.dp, color.copy(0.35f), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.52f), tint = color)
    }
}

@Composable
fun Avatar(name: String, size: Dp = 32.dp) {
    val hue = (name.hashCode() and 0x7fffffff) % 360
    Box(Modifier.size(size).clip(CircleShape).background(Color.hsv(hue.toFloat(), 0.35f, 0.42f)), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), style = GType.Title.copy(fontSize = (size.value * 0.42f).sp, color = Color.White.copy(0.9f)))
    }
}

/** Setting row: title and subtitle on the left, control on the right, hairline below. */
@Composable
fun SettingRow(title: String, sub: String? = null, last: Boolean = false, control: @Composable () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(title, style = GType.Body); if (sub != null) Text(sub, style = GType.Mid.copy(fontSize = 11.5.sp)) }
            control()
        }
        if (!last) HDivider()
    }
}
