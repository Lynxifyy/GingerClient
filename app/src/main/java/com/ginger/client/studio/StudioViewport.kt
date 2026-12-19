package com.ginger.client.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginger.client.ui.theme.*
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private data class Vec3(val x: Float, val y: Float, val z: Float)
private data class Part(
    val id: Long,
    val name: String,
    val className: String,
    val center: Vec3,
    val size: Vec3,
    val color: Color,
    val transparency: Float,
)

private fun num(o: JSONObject?, key: String, fallback: Float): Float =
    o?.optDouble(key, fallback.toDouble())?.toFloat() ?: fallback

private fun vec(o: JSONObject?, fallback: Vec3): Vec3 =
    if (o == null) fallback else Vec3(num(o, "x", fallback.x), num(o, "y", fallback.y), num(o, "z", fallback.z))

private fun colorOf(o: JSONObject?): Color =
    if (o == null) Color(0.85f, 0.45f, 0.22f) else Color(
        num(o, "r", 0.85f).coerceIn(0f, 1f),
        num(o, "g", 0.45f).coerceIn(0f, 1f),
        num(o, "b", 0.22f).coerceIn(0f, 1f),
        num(o, "a", 1f).coerceIn(0f, 1f),
    )

private fun collect(node: StudioNode?, inWorkspace: Boolean = false): List<Part> {
    if (node == null) return emptyList()
    val out = mutableListOf<Part>()
    val workspace = inWorkspace || node.className == "Workspace"
    if (workspace && node.className in setOf("Part", "SpawnLocation", "WedgePart")) {
        val props = node.props
        out += Part(
            id = node.id,
            name = node.name,
            className = node.className,
            center = vec(props.optJSONObject("Position"), Vec3(0f, 2f, 0f)),
            size = vec(props.optJSONObject("Size"), Vec3(4f, 1f, 2f)),
            color = colorOf(props.optJSONObject("Color")),
            transparency = num(props, "Transparency", 0f).coerceIn(0f, 1f),
        )
    }
    node.children.forEach { out += collect(it, workspace) }
    return out
}

/** A real projected viewport: orbit with one finger, pinch to zoom, tap to select. */
@Composable
fun StudioViewport(root: StudioNode?, selected: Long?, onSelect: (Long) -> Unit, modifier: Modifier = Modifier) {
    val parts = remember(root) { collect(root) }
    var yaw by remember { mutableFloatStateOf(-0.7f) }
    var pitch by remember { mutableFloatStateOf(0.55f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val accent = LocalAccent.current.color
    val selectedPart = parts.firstOrNull { it.id == selected }

    fun project(p: Vec3, w: Float, h: Float): Triple<Float, Float, Float> {
        val cy = cos(yaw); val sy = sin(yaw)
        val x1 = p.x * cy - p.z * sy
        val z1 = p.x * sy + p.z * cy
        val cp = cos(pitch); val sp = sin(pitch)
        val y2 = p.y * cp - z1 * sp
        val z2 = p.y * sp + z1 * cp
        val scale = min(w, h) * 0.045f * zoom
        val sx = w / 2f + x1 * scale + pan.x
        val sy2 = h / 2f - y2 * scale - z2 * scale * 0.10f + pan.y
        return Triple(sx, sy2, z2)
    }

    Box(modifier.clip(RoundedCornerShape(GRadius.Field)).background(GColor.Field)) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, p, z, _ ->
                        yaw += p.x * 0.008f
                        pitch = (pitch - p.y * 0.008f).coerceIn(-1.25f, 1.25f)
                        zoom = (zoom * z).coerceIn(0.35f, 4f)
                    }
                }
                .pointerInput(parts) {
                    detectTapGestures(
                        onDoubleTap = { yaw = -0.7f; pitch = 0.55f; zoom = 1f; pan = Offset.Zero },
                        onTap = { tap ->
                            val w = size.width.toFloat(); val h = size.height.toFloat()
                            var best: Pair<Long, Float>? = null
                            parts.forEach { part ->
                                val (x, y, _) = project(part.center, w, h)
                                val d = (Offset(x, y) - tap).getDistance()
                                if (best == null || d < best!!.second) best = part.id to d
                            }
                            best?.takeIf { it.second < 90f }?.let { onSelect(it.first) }
                        },
                    )
                },
        ) {
            val w = size.width; val h = size.height
            for (i in -32..32 step 4) {
                val a = project(Vec3(i.toFloat(), 0f, -32f), w, h)
                val b = project(Vec3(i.toFloat(), 0f, 32f), w, h)
                drawLine(GColor.Border.copy(0.55f), Offset(a.first, a.second), Offset(b.first, b.second), 1f)
                val c = project(Vec3(-32f, 0f, i.toFloat()), w, h)
                val d = project(Vec3(32f, 0f, i.toFloat()), w, h)
                drawLine(GColor.Border.copy(0.55f), Offset(c.first, c.second), Offset(d.first, d.second), 1f)
            }
            val ox = project(Vec3(0f, 0f, 0f), w, h)
            val xx = project(Vec3(4f, 0f, 0f), w, h)
            val zz = project(Vec3(0f, 0f, 4f), w, h)
            drawLine(Color(0xFFE05555), Offset(ox.first, ox.second), Offset(xx.first, xx.second), 2f)
            drawLine(Color(0xFF5588E0), Offset(ox.first, ox.second), Offset(zz.first, zz.second), 2f)

            data class Face(val points: List<Offset>, val shade: Float, val depth: Float, val owner: Part)
            val faces = mutableListOf<Face>()
            parts.forEach { part ->
                val hx = part.size.x / 2f; val hy = part.size.y / 2f; val hz = part.size.z / 2f
                val c = part.center
                val corners = listOf(
                    Vec3(c.x - hx, c.y - hy, c.z - hz), Vec3(c.x + hx, c.y - hy, c.z - hz),
                    Vec3(c.x + hx, c.y + hy, c.z - hz), Vec3(c.x - hx, c.y + hy, c.z - hz),
                    Vec3(c.x - hx, c.y - hy, c.z + hz), Vec3(c.x + hx, c.y - hy, c.z + hz),
                    Vec3(c.x + hx, c.y + hy, c.z + hz), Vec3(c.x - hx, c.y + hy, c.z + hz),
                ).map { project(it, w, h) }
                val quads = listOf(
                    listOf(4, 5, 6, 7) to 1.00f,
                    listOf(1, 0, 3, 2) to 0.68f,
                    listOf(0, 4, 7, 3) to 0.80f,
                    listOf(5, 1, 2, 6) to 0.88f,
                    listOf(3, 7, 6, 2) to 1.16f,
                    listOf(0, 1, 5, 4) to 0.52f,
                )
                quads.forEach { (idx, shade) ->
                    val pts = idx.map { Offset(corners[it].first, corners[it].second) }
                    faces += Face(pts, shade, corners.take(4).map { it.third }.average().toFloat(), part)
                }
            }
            faces.sortedBy { it.depth }.forEach { face ->
                val base = face.owner.color
                val col = Color(
                    (base.red * face.shade).coerceIn(0f, 1f),
                    (base.green * face.shade).coerceIn(0f, 1f),
                    (base.blue * face.shade).coerceIn(0f, 1f),
                    (base.alpha * (1f - face.owner.transparency)).coerceIn(0f, 1f),
                )
                val path = Path().apply {
                    moveTo(face.points[0].x, face.points[0].y)
                    for (i in 1 until face.points.size) lineTo(face.points[i].x, face.points[i].y)
                    close()
                }
                drawPath(path, col, style = Fill)
                val outline = if (face.owner.id == selected) accent else Color.Black.copy(0.35f)
                drawPath(path, outline, style = Stroke(if (face.owner.id == selected) 2.5f else 1f))
            }
        }
        Column(Modifier.align(Alignment.TopStart).padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (selectedPart != null) selectedPart.name else "Workspace", style = GType.Title.copy(fontSize = 12.sp))
            Text("${parts.size} parts · drag to orbit · pinch to zoom", style = GType.Label.copy(color = GColor.Low, fontSize = 9.sp))
        }
        Text("Rust scene", Modifier.align(Alignment.BottomEnd).padding(10.dp), style = GType.Label.copy(color = GColor.Low, fontSize = 9.sp))
    }
}
