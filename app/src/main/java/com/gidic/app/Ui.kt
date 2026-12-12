package com.gidic.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Bg = Color(0xFF11192B)
internal val Panel = Color(0xFF1B2639)
internal val RowBg = Color(0xFF182338)
internal val BtnBg = Color(0xFF142036)
internal val Accent = Color(0xFF54B88F)
internal val Muted = Color(0xFF8E9BAE)
internal val BubbleBg = Color(0xFF344154)
internal val OnAccent = Color(0xFF0A1A14)

internal fun fmtTime(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t % 3600 / 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

@Composable
internal fun PauseIcon(color: Color, iconSize: Dp = 14.dp) = Canvas(Modifier.size(iconSize)) {
    val w = size.width; val h = size.height
    drawRoundRect(color, Offset(w * 0.12f, h * 0.06f), Size(w * 0.30f, h * 0.88f), CornerRadius(w * 0.08f))
    drawRoundRect(color, Offset(w * 0.58f, h * 0.06f), Size(w * 0.30f, h * 0.88f), CornerRadius(w * 0.08f))
}

@Composable
internal fun PlayIcon(color: Color, iconSize: Dp = 14.dp) = Canvas(Modifier.size(iconSize)) {
    val w = size.width; val h = size.height
    val p = Path().apply { moveTo(w * 0.2f, h * 0.08f); lineTo(w * 0.92f, h * 0.5f); lineTo(w * 0.2f, h * 0.92f); close() }
    drawPath(p, color)
}

@Composable
internal fun FullscreenIcon(color: Color) = Canvas(Modifier.size(20.dp)) {
    val s = size.width; val a = s * 0.34f; val m = 2.dp.toPx()
    val st = Stroke(width = 2.2f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun corner(x: Float, y: Float, dx: Float, dy: Float) {
        val p = Path().apply { moveTo(x + dx * a, y); lineTo(x, y); lineTo(x, y + dy * a) }
        drawPath(p, color, style = st)
    }
    corner(m, m, 1f, 1f); corner(s - m, m, -1f, 1f); corner(m, s - m, 1f, -1f); corner(s - m, s - m, -1f, -1f)
}

@Composable
internal fun TrashIcon(color: Color) = Canvas(Modifier.size(22.dp)) {
    val s = size.width; val sw = 1.8f.dp.toPx()
    val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawLine(color, Offset(s * 0.16f, s * 0.26f), Offset(s * 0.84f, s * 0.26f), sw, StrokeCap.Round)
    drawPath(Path().apply { moveTo(s * 0.38f, s * 0.26f); lineTo(s * 0.38f, s * 0.14f); lineTo(s * 0.62f, s * 0.14f); lineTo(s * 0.62f, s * 0.26f) }, color, style = st)
    drawPath(Path().apply { moveTo(s * 0.25f, s * 0.26f); lineTo(s * 0.30f, s * 0.86f); lineTo(s * 0.70f, s * 0.86f); lineTo(s * 0.75f, s * 0.26f) }, color, style = st)
    drawLine(color, Offset(s * 0.42f, s * 0.42f), Offset(s * 0.42f, s * 0.70f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.58f, s * 0.42f), Offset(s * 0.58f, s * 0.70f), sw, StrokeCap.Round)
}

@Composable
internal fun ClapperIcon(color: Color) = Canvas(Modifier.size(26.dp)) {
    val s = size.width; val sw = 1.8f.dp.toPx()
    val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawRoundRect(color, Offset(s * 0.12f, s * 0.40f), Size(s * 0.76f, s * 0.48f), CornerRadius(s * 0.06f), style = st)
    drawPath(Path().apply { moveTo(s * 0.12f, s * 0.36f); lineTo(s * 0.10f, s * 0.20f); lineTo(s * 0.88f, s * 0.10f); lineTo(s * 0.90f, s * 0.26f); close() }, color, style = st)
    drawLine(color, Offset(s * 0.32f, s * 0.33f), Offset(s * 0.28f, s * 0.17f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.54f, s * 0.30f), Offset(s * 0.50f, s * 0.14f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.76f, s * 0.27f), Offset(s * 0.72f, s * 0.11f), sw, StrokeCap.Round)
}

@Composable
internal fun CCIcon(color: Color) = Box(
    Modifier.size(width = 26.dp, height = 20.dp).border(1.8f.dp, color, RoundedCornerShape(5.dp)),
    contentAlignment = Alignment.Center
) { Text("CC", color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold) }

@Composable
internal fun DropTri(color: Color) = Canvas(Modifier.size(width = 9.dp, height = 5.dp)) {
    drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }, color)
}

@Composable
internal fun GreenCheck(checked: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(24.dp).clip(shape)
            .background(if (checked) Accent else Color.Transparent)
            .border(1.6f.dp, if (checked) Accent else Color(0xFF4A5870), shape)
            .clickable { onChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        if (checked) Canvas(Modifier.size(14.dp)) {
            val w = size.width
            drawPath(Path().apply { moveTo(w * 0.12f, w * 0.55f); lineTo(w * 0.40f, w * 0.80f); lineTo(w * 0.88f, w * 0.22f) },
                Color.White, style = Stroke(width = 2.2f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun PickButton(label: String, chosen: Boolean, modifier: Modifier, icon: @Composable (Color) -> Unit, onClick: () -> Unit) {
    val fg = if (chosen) OnAccent else Accent
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.height(50.dp).clip(shape).background(if (chosen) Accent else BtnBg)
            .border(1.5f.dp, Accent, shape).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        icon(fg)
        Spacer(Modifier.width(8.dp))
        Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun FitFillIcon(fill: Boolean, color: Color) = Canvas(Modifier.size(24.dp)) {
    val w = size.width; val h = size.height
    val sw = 1.8f.dp.toPx()
    drawRoundRect(color, Offset(sw, h * 0.18f), Size(w - 2 * sw, h * 0.64f), CornerRadius(w * 0.1f), style = Stroke(width = sw))
    if (fill) {
        drawRoundRect(color, Offset(sw * 2.2f, h * 0.18f + sw * 1.6f), Size(w - 4.4f * sw, h * 0.64f - 3.2f * sw), CornerRadius(w * 0.05f))
    } else {
        drawRoundRect(color, Offset(w * 0.30f, h * 0.18f + sw * 1.6f), Size(w * 0.40f, h * 0.64f - 3.2f * sw), CornerRadius(w * 0.05f))
    }
}

// ---------- Ikon & komponen baru untuk tampilan ala MX Player ----------

internal val FolderColor = Color(0xFFD5DAE4)

@Composable
internal fun FolderIcon(color: Color, modifier: Modifier = Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    val r = h * 0.08f
    drawRoundRect(color, Offset(0f, h * 0.06f), Size(w * 0.46f, h * 0.40f), CornerRadius(r))
    drawRoundRect(color, Offset(0f, h * 0.20f), Size(w, h * 0.74f), CornerRadius(r * 1.8f))
}

@Composable
internal fun BackIcon(color: Color) = Canvas(Modifier.size(24.dp)) {
    val s = size.width; val sw = 2.2f.dp.toPx()
    drawLine(color, Offset(s * 0.82f, s * 0.5f), Offset(s * 0.20f, s * 0.5f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.20f, s * 0.5f), Offset(s * 0.48f, s * 0.22f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.20f, s * 0.5f), Offset(s * 0.48f, s * 0.78f), sw, StrokeCap.Round)
}

@Composable
internal fun MoreIcon(color: Color) = Canvas(Modifier.size(24.dp)) {
    val s = size.width
    drawCircle(color, s * 0.085f, Offset(s * 0.5f, s * 0.2f))
    drawCircle(color, s * 0.085f, Offset(s * 0.5f, s * 0.5f))
    drawCircle(color, s * 0.085f, Offset(s * 0.5f, s * 0.8f))
}

@Composable
internal fun IconBtn(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
internal fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) IconBtn(onBack) { BackIcon(Color.White) } else Spacer(Modifier.width(14.dp))
        Text(
            title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        actions()
    }
}

@Composable
internal fun ColonIcon(color: Color) = Canvas(Modifier.size(24.dp)) {
    val s = size.width
    drawCircle(color, s * 0.09f, Offset(s * 0.5f, s * 0.36f))
    drawCircle(color, s * 0.09f, Offset(s * 0.5f, s * 0.64f))
}

// ---------- Ikon baru v3 ----------

@Composable
internal fun GearIcon(color: Color) = Canvas(Modifier.size(20.dp)) {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = size.width * 0.30f
    val sw = 2.dp.toPx()
    drawCircle(color, r, c, style = Stroke(width = sw))
    drawCircle(color, size.width * 0.09f, c)
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val dx = Math.cos(a).toFloat(); val dy = Math.sin(a).toFloat()
        drawLine(color, Offset(c.x + dx * (r + 1.dp.toPx()), c.y + dy * (r + 1.dp.toPx())),
            Offset(c.x + dx * size.width * 0.46f, c.y + dy * size.width * 0.46f), sw * 1.3f, StrokeCap.Round)
    }
}

@Composable
internal fun ArrowIcon(up: Boolean, color: Color) = Canvas(Modifier.size(22.dp)) {
    val s = size.width; val sw = 2.4f.dp.toPx()
    val tipY = if (up) s * 0.24f else s * 0.76f
    val baseY = if (up) s * 0.78f else s * 0.22f
    drawLine(color, Offset(s * 0.5f, baseY), Offset(s * 0.5f, tipY), sw, StrokeCap.Round)
    val wing = if (up) s * 0.24f else -s * 0.24f
    drawLine(color, Offset(s * 0.5f, tipY), Offset(s * 0.5f - s * 0.24f, tipY + wing), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.5f, tipY), Offset(s * 0.5f + s * 0.24f, tipY + wing), sw, StrokeCap.Round)
}

@Composable
internal fun CloseIcon(color: Color) = Canvas(Modifier.size(20.dp)) {
    val s = size.width; val sw = 2.2f.dp.toPx()
    drawLine(color, Offset(s * 0.22f, s * 0.22f), Offset(s * 0.78f, s * 0.78f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.78f, s * 0.22f), Offset(s * 0.22f, s * 0.78f), sw, StrokeCap.Round)
}

/** Bintik hijau di thumbnail: video ini punya subtitle di dalam file-nya. */
@Composable
internal fun GreenDot(modifier: Modifier = Modifier) = Box(
    modifier.size(11.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF3DDC84))
        .border(1.2f.dp, Color(0xCCFFFFFF), androidx.compose.foundation.shape.CircleShape)
)

/** Ikon daftar putar: tiga garis + segitiga kecil. */
@Composable
internal fun ListIcon(color: Color) = Canvas(Modifier.size(22.dp)) {
    val s = size.width; val sw = 2.dp.toPx()
    drawLine(color, Offset(s * 0.10f, s * 0.24f), Offset(s * 0.90f, s * 0.24f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.10f, s * 0.50f), Offset(s * 0.58f, s * 0.50f), sw, StrokeCap.Round)
    drawLine(color, Offset(s * 0.10f, s * 0.76f), Offset(s * 0.48f, s * 0.76f), sw, StrokeCap.Round)
    drawPath(Path().apply { moveTo(s * 0.68f, s * 0.58f); lineTo(s * 0.94f, s * 0.74f); lineTo(s * 0.68f, s * 0.90f); close() }, color)
}

/** Lingkaran hijau kecil: file ini sudah pernah diputar. */
@Composable
internal fun ViewedDot(modifier: Modifier = Modifier) = Box(
    modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Accent)
)

// ======================= Gesture ketukan & animasi halus =======================

class TapRippleData(val id: Long, val pos: androidx.compose.ui.geometry.Offset)

/** Riak lingkaran di titik sentuh: membesar dan memudar 300 ms (ease-out). Tidak menangkap sentuhan. */
@Composable
internal fun TapRipple(pos: androidx.compose.ui.geometry.Offset, onDone: () -> Unit) {
    val prog = remember { androidx.compose.animation.core.Animatable(0f) }
    val maxR = with(androidx.compose.ui.platform.LocalDensity.current) { 100.dp.toPx() }
    LaunchedEffect(Unit) {
        prog.animateTo(1f, androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
        onDone()
    }
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(Color.White.copy(alpha = 0.45f * (1f - prog.value)), radius = maxR * prog.value, center = pos)
    }
}

/** Klik dengan efek menekan (mengecil sedikit lalu kembali). Taruh PERTAMA di rantai modifier. */
internal fun Modifier.bounceClick(onClick: () -> Unit): Modifier = composed {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.88f else 1f, androidx.compose.animation.core.tween(110), label = "bounce"
    )
    this.graphicsLayer { scaleX = sc; scaleY = sc }
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}
