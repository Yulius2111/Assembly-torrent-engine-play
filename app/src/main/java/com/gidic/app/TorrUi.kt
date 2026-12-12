package com.gidic.app

import android.widget.Toast
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardBg = Color(0xFF26282E)
private val LabelCol = Color(0xB3FFFFFF)

// ======================= HOME: input magnet + tombol Play =======================

@Composable
fun HomeScreen(
    link: String,
    onLinkChange: (String) -> Unit,
    onPlay: () -> Unit,
    onVocab: () -> Unit,
    onSettings: () -> Unit,
    onServer: () -> Unit,
    onDownloads: () -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            status = withContext(Dispatchers.IO) {
                if (!TorrServer.isInstalled(ctx)) "TorrServer belum terpasang"
                else {
                    val v = TorrApi.echo()
                    if (v.isEmpty()) "TorrServer terpasang, belum berjalan" else "TorrServer $v berjalan"
                }
            }
            delay(4000)
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        TopBar("KataKlik", null) {
            Box {
                IconBtn({ menu = true }) { MoreIcon(Color.White) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Kosakata") }, onClick = { menu = false; onVocab() })
                    DropdownMenuItem(text = { Text("Pengaturan") }, onClick = { menu = false; onSettings() })
                    DropdownMenuItem(text = { Text("TorrServer") }, onClick = { menu = false; onServer() })
                    DropdownMenuItem(text = { Text("Download Manager") }, onClick = { menu = false; onDownloads() })
                }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(36.dp))
            Text("Putar torrent", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Tempel link magnet, link file .torrent, atau info hash.",
                color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = link, onValueChange = onLinkChange,
                label = { Text("Magnet / link torrent") },
                minLines = 3, maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallBtn("Tempel", Modifier.weight(1f)) {
                    val t = clipboard.getText()?.text.orEmpty()
                    if (t.isNotBlank()) onLinkChange(t.trim())
                    else Toast.makeText(ctx, "Papan klip kosong.", Toast.LENGTH_SHORT).show()
                }
                SmallBtn("Hapus", Modifier.weight(1f)) { onLinkChange("") }
            }
            Spacer(Modifier.height(22.dp))
            Row(
                Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(16.dp)).background(Accent).clickable(onClick = onPlay),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                PlayIcon(OnAccent, 22.dp)
                Spacer(Modifier.width(10.dp))
                Text("Play", color = OnAccent, fontSize = 19.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(26.dp))
            Text(status, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SmallBtn(text: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(44.dp).clip(shape).border(1.2f.dp, Color(0xFF3A4660), shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

// ======================= Layar "TorrServer update" =======================

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color(0xFFB0B4BC), fontSize = 18.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ActionBtn(text: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).height(50.dp).clip(shape)
            .border(1.dp, Color(0xFF4A4C52), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text.uppercase(), color = if (enabled) Color(0xFFF5A623) else Color(0xFF7A6A4A),
            fontSize = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp
        )
    }
}

/** Layar pasang / perbarui / hapus TorrServer lokal (arsitektur, versi lokal, versi terbaru, FFProbe). */
@Composable
fun ServerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var local by remember { mutableStateOf("…") }
    var remote by remember { mutableStateOf("…") }
    var rv by remember { mutableStateOf<RemoteVer?>(null) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(-1) }
    var hasFf by remember { mutableStateOf(TorrServer.hasFfprobe(ctx)) }
    var tick by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }

    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { tick++ }
    fun askStorage() {
        if (android.os.Build.VERSION.SDK_INT >= 23 &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) permLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else if (android.os.Build.VERSION.SDK_INT >= 30) Library.openAllFilesSettings(ctx)
    }

    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.IO) { TorrServer.store() } == null) askStorage()
    }

    LaunchedEffect(tick) {
        withContext(Dispatchers.IO) { TorrServer.restore(ctx) }
        local = "…"; remote = "…"
        val l = withContext(Dispatchers.IO) {
            if (!TorrServer.isInstalled(ctx)) "Not installed"
            else {
                TorrServer.ensureRunning(ctx, 10)
                val e = TorrApi.echo()
                if (e.isEmpty()) "Installed (not running)" else e
            }
        }
        local = l
        val r = withContext(Dispatchers.IO) { TorrServer.checkRemote() }
        rv = r
        remote = when {
            r == null -> "No data"
            r.version == l -> "No updates found"
            else -> r.version
        }
        hasFf = TorrServer.hasFfprobe(ctx)
    }

    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_LONG).show()

    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hapus data?") },
            text = { Text("Server, ffprobe, dan salinan di penyimpanan akan dihapus. Perlu dipasang ulang sebelum memutar torrent.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmClear = false; busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) { TorrServer.clearData(ctx) }
                        hasFf = false; busy = false; tick++
                        toast("Data dihapus")
                    }
                }) { Text("Hapus") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmClear = false }) { Text("Batal") } }
        )
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        TopBar("TorrServer update", onBack)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(24.dp))
            InfoRow("Arch", TorrServer.arch().ifEmpty { "?" })
            InfoRow("Local server", local)
            InfoRow("Update version", remote)
            Spacer(Modifier.height(20.dp))
            if (progress >= 0) {
                LinearProgressIndicator(
                    progress = { progress / 100f }, color = Accent, trackColor = Color(0x22FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )
                Spacer(Modifier.height(10.dp))
            } else if (busy) {
                Spacer(Modifier.height(16.dp))
            }
            ActionBtn("Install / update server", !busy) {
                val r = rv
                if (r == null) { toast("Versi server belum diketahui. Cek koneksi internet."); return@ActionBtn }
                busy = true; progress = 0
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            TorrServer.install(ctx, r) { p -> progress = p }
                            TorrServer.ensureRunning(ctx, 20)
                        }
                        toast("Server terpasang: ${r.version}")
                    } catch (e: Exception) {
                        toast("Gagal mengunduh server: ${e.message ?: "kesalahan"}")
                    }
                    busy = false; progress = -1; tick++
                }
            }
            ActionBtn("Cek data tersimpan", !busy) {
                busy = true
                scope.launch {
                    val msg = withContext(Dispatchers.IO) {
                        val info = TorrServer.storeInfo()
                        if (info == null) null
                        else {
                            val got = TorrServer.restore(ctx)
                            val sb = StringBuilder()
                            sb.append("Penyimpanan: server ").append(if (info.first) "ada" else "tidak ada")
                            sb.append(", ffprobe ").append(if (info.second) "ada" else "tidak ada")
                            if (got.isNotEmpty()) sb.append(". Dipulihkan: ").append(got.joinToString(", "))
                            sb.toString()
                        }
                    }
                    if (msg == null) {
                        toast("Belum ada izin penyimpanan. Izinkan agar data tetap ada setelah uninstall.")
                        askStorage()
                    } else toast(msg)
                    hasFf = TorrServer.hasFfprobe(ctx)
                    busy = false; tick++
                }
            }
            ActionBtn(if (hasFf) "Delete ffprobe" else "Install ffprobe", !busy) {
                busy = true
                scope.launch {
                    if (hasFf) {
                        withContext(Dispatchers.IO) { TorrServer.deleteFfprobe(ctx) }
                    } else {
                        progress = 0
                        try {
                            withContext(Dispatchers.IO) { TorrServer.installFfprobe(ctx) { p -> progress = p } }
                        } catch (e: Exception) {
                            toast("Gagal mengunduh FFProbe: ${e.message ?: "kesalahan"}")
                        }
                        progress = -1
                    }
                    hasFf = TorrServer.hasFfprobe(ctx)
                    busy = false
                }
            }
            ActionBtn("Hapus data", !busy) { confirmClear = true }
            Text(
                (if (hasFf) "" else "FFProbe opsional: menambah info durasi dan bitrate video.\n") +
                    "Server dan ffprobe disalin ke folder KlikTorrentEngine di penyimpanan, jadi tetap ada setelah app di-uninstall dan langsung dipakai saat dipasang lagi. Tombol Hapus data menghapus semuanya.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

// ======================= Kartu info torrent (dipakai tambah / playlist / preload) =======================

private fun kv(label: String, value: String): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = LabelCol, fontWeight = FontWeight.SemiBold)) { append(label) }
    append(" ")
    withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) { append(value) }
}

@Composable
private fun StatLines(t: TorrInfo?, size: Long) {
    if (t == null) return
    Text(
        buildAnnotatedString {
            append(kv("Peers", "${t.activePeers}/${t.totalPeers}"))
            append("  ")
            append(kv("Seeds", "${t.seeds}"))
        },
        fontSize = 16.sp
    )
    Spacer(Modifier.height(2.dp))
    Text(
        buildAnnotatedString {
            append(kv("Download speed", fmtSpeed(t.downSpeed)))
            if (size > 0) { append("  "); append(kv("Size", fmtBytes(size))) }
        },
        fontSize = 16.sp
    )
}

/**
 * Loading tiga titik hijau (menggantikan CircularProgressIndicator). Gerakannya sama dengan GIF loading yang dikirim:
 * tiga titik melompat bergantian dari kiri ke kanan, siklus 3,24 dtk. Ukuran kanvas pas dengan titiknya (tidak ada ruang kosong),
 * latar transparan. [dot] = diameter satu titik.
 */
@Composable
fun DotsLoading(modifier: Modifier = Modifier, dot: androidx.compose.ui.unit.Dp = 12.dp, color: Color = Color(0xFF10D98C)) {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "dots")
    val ms by tr.animateFloat(
        0f, 3240f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(3240, easing = androidx.compose.animation.core.LinearEasing)
        ),
        label = "dotsT"
    )
    val k = dot.value / 56f                      // 1 satuan GIF = k dp (di GIF: titik 56, jarak 89,5, lompat 76)
    Canvas(modifier.size(width = ((2 * 89.5f + 56f) * k).dp, height = (56f * k + 76f * k).dp)) {
        val u = dot.toPx() / 56f
        val r = 28f * u
        for (i in 0..2) {
            val t = ((ms - i * 400f - 80f) / 2240f).coerceIn(0f, 1f)
            val up = 76f * u * 0.5f * (1f - kotlin.math.cos(2.0 * Math.PI * t).toFloat())
            drawCircle(color, r, Offset(r + i * 89.5f * u, size.height - r - up))
        }
    }
}

/** Dialog saat torrent sedang ditambahkan (menunggu info dari peer). */
@Composable
fun AddDialog(info: TorrInfo?, message: String, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.88f).widthIn(max = 460.dp).clip(RoundedCornerShape(22.dp)).background(CardBg).padding(20.dp)
        ) {
            Text(
                info?.title?.ifBlank { null } ?: "Torrent", color = Color.White, fontSize = 18.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(14.dp))
            Text(
                if (info != null) statLabel(info) else message.uppercase(),
                color = LabelCol, fontSize = 17.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            StatLines(info, info?.torrentSize ?: 0L)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DotsLoading(dot = 8.dp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Batal", color = Accent) }
            }
        }
    }
}

/** Pengaturan cache TorrServer yang dipakai untuk menggambar bar: ukuran (byte), read ahead %, preload %. */
class CacheCfg(val bytes: Long, val readAheadPct: Int, val preloadPct: Int)

private val RewindCol = Color(0xFF8B6CF0)
private val PreloadCol = Color(0xFF34D399)
private val AheadCol = Color(0xFF22B8D8)

/**
 * Bar cache: [Rewind | Read ahead], preload = bagian awal Read ahead.
 * Terisi seperti air (berkilau mengalir) sesuai data yang benar-benar ada di cache.
 * behind/ahead = byte tersimpan di belakang/depan posisi putar. Tanpa behind/ahead (null) = gambar penjelasan polos.
 */
@Composable
fun CacheBar(cfg: CacheCfg, behind: Long?, ahead: Long?, modifier: Modifier = Modifier, barHeight: androidx.compose.ui.unit.Dp = 14.dp) {
    val flow = androidx.compose.animation.core.rememberInfiniteTransition(label = "flow")
    val phase by flow.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)),
        label = "p"
    )
    val ra = cfg.readAheadPct.coerceIn(0, 100)
    val rewindFrac = (100 - ra) / 100f
    val preFrac = (cfg.preloadPct.coerceIn(0, 100) / 100f).coerceAtMost(1f - rewindFrac)
    val rewindCap = cfg.bytes * (100 - ra) / 100.0
    val aheadCap = cfg.bytes * ra / 100.0
    Canvas(modifier.fillMaxWidth().height(barHeight)) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(h / 2, h / 2)
        drawRoundRect(Color(0x33FFFFFF), size = Size(w, h), cornerRadius = r)
        val bx = w * rewindFrac
        fun shimmer(x0: Float, x1: Float, base: Color) {
            if (x1 - x0 < 1f) return
            clipRect(x0, 0f, x1, h) {
                drawRect(base, topLeft = Offset(x0, 0f), size = Size(x1 - x0, h))
                val span = 60f
                val sx = x0 - span + (x1 - x0 + span * 2) * phase
                drawRect(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(Color.Transparent, Color(0x66FFFFFF), Color.Transparent), startX = sx, endX = sx + span
                    ),
                    topLeft = Offset(x0, 0f), size = Size(x1 - x0, h)
                )
            }
        }
        if (behind != null && ahead != null) {
            val bw = if (rewindCap > 0) (behind / rewindCap).coerceIn(0.0, 1.0).toFloat() * bx else 0f
            shimmer(bx - bw, bx, RewindCol)
            val aw = if (aheadCap > 0) (ahead / aheadCap).coerceIn(0.0, 1.0).toFloat() * (w - bx) else 0f
            val px = bx + w * preFrac
            clipRect(bx, 0f, bx + aw, h) {
                drawRect(AheadCol, topLeft = Offset(bx, 0f), size = Size(aw, h))
            }
            shimmer(bx, minOf(bx + aw, px), PreloadCol)
            if (bx + aw > px) shimmer(px, bx + aw, AheadCol)
        } else {
            drawRect(RewindCol, topLeft = Offset(0f, 0f), size = Size(bx, h))
            drawRect(PreloadCol, topLeft = Offset(bx, 0f), size = Size(w * preFrac, h))
            drawRect(AheadCol, topLeft = Offset(bx + w * preFrac, 0f), size = Size((w - bx - w * preFrac).coerceAtLeast(0f), h))
        }
        drawLine(Color.White, Offset(bx, 0f), Offset(bx, h), strokeWidth = 2.5f)
    }
}

@Composable
private fun CacheLegend(cfg: CacheCfg, behind: Long?, ahead: Long?) {
    val ra = cfg.readAheadPct.coerceIn(0, 100)
    val rewindCap = cfg.bytes * (100 - ra) / 100
    val aheadCap = cfg.bytes * ra / 100
    val preCap = cfg.bytes * cfg.preloadPct.coerceIn(0, 100) / 100
    @Composable
    fun Cell(name: String, pct: Int, cap: Long, have: Long?, col: Color, mod: Modifier) {
        Column(mod) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = col, fontWeight = FontWeight.Bold)) { append(name) }
                    append(" $pct%")
                },
                color = Color(0xFFC9CDD6), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip
            )
            Text(
                if (have != null) "${fmtBytes(minOf(have, cap))}/${fmtBytes(cap)}" else fmtBytes(cap),
                color = Color(0xFF9AA3B2), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Cell("Rewind", 100 - ra, rewindCap, behind, RewindCol, Modifier.weight(1f))
        Cell("Preload", cfg.preloadPct, preCap, ahead?.let { minOf(it, preCap) }, PreloadCol, Modifier.weight(1f))
        Cell("Ahead", ra, aheadCap, ahead, AheadCol, Modifier.weight(1f))
    }
}

/** Penjelasan cache di Pengaturan: garis lurus sederhana + keterangan. */
@Composable
fun CacheExplain(cfg: CacheCfg) {
    val ra = cfg.readAheadPct.coerceIn(0, 100)
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text("Cache ${fmtBytes(cfg.bytes)}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        CacheBar(cfg, null, null, barHeight = 12.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = AheadCol, fontWeight = FontWeight.Bold)) { append("• Read Ahead (${ra}%). ") }
                append("Menyimpan video ke depan agar tidak buffering.\n")
                withStyle(SpanStyle(color = RewindCol, fontWeight = FontWeight.Bold)) { append("• Rewind (${100 - ra}%). ") }
                append("Menyimpan video ke belakang agar bisa dimundurkan cepat.\n")
                withStyle(SpanStyle(color = PreloadCol, fontWeight = FontWeight.Bold)) { append("• Preload (${cfg.preloadPct}%). ") }
                append("Batas unduhan awal di dalam Read Ahead sebelum video langsung diputar.")
            },
            color = Color(0xFFB8BDC8), fontSize = 12.sp, lineHeight = 17.sp
        )
    }
}

/**
 * Panel status di pojok kiri atas player: nama torrent, mode koneksi (Soft/Default/Fast/Ultra Fast), kecepatan,
 * total terunduh (akumulasi), buffer, dan bar cache. Tetap berjalan selama player terbuka.
 * [ready] = video sudah benar-benar main. Sebelum itu Buffer menghitung sisa MB sampai video bisa diputar.
 */
@Composable
fun TorrStatusPanel(
    t: TorrInfo?, title: String, size: Long, cfg: CacheCfg?, behind: Long?, ahead: Long?,
    mode: TorrMode, onMode: (TorrMode) -> Unit, ready: Boolean, fallbackLabel: String = "", modifier: Modifier = Modifier
) {
    // Akumulasi unduhan: pakai hitungan server bila ada; kalau tidak, jumlahkan kecepatan tiap detik.
    var acc by remember(t?.hash) { mutableDoubleStateOf(0.0) }
    val cur by rememberUpdatedState(t)
    LaunchedEffect(t?.hash) {
        while (true) {
            delay(1000)
            acc += cur?.downSpeed ?: 0.0
        }
    }
    Column(
        modifier.width(300.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC1C1E24))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            t?.title?.ifBlank { null } ?: title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        val st = if (t != null) statLabel(t) else fallbackLabel.uppercase()
        if (st.isNotEmpty()) Text(st, color = LabelCol, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        // Tombol mode (menggantikan baris Peers/Seeds)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (m in TorrMode.entries) {
                val on = m == mode
                Box(
                    Modifier.weight(1f).height(26.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (on) Accent else Color(0x33FFFFFF)).clickable { onMode(m) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(m.label, color = if (on) OnAccent else Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        if (t != null) {
            val total = if (size > 0) size else t.torrentSize
            val done = maxOf(t.downloaded, acc.toLong()).let { if (total > 0) minOf(it, total) else it }
            Text(
                buildAnnotatedString {
                    append(kv("Down", fmtSpeed(t.downSpeed))); append("  ")
                    append(kv("Up", fmtSpeed(t.upSpeed)))
                },
                fontSize = 11.sp, maxLines = 1
            )
            Text(
                buildAnnotatedString {
                    append(kv("Download", if (total > 0) "${fmtBytes(done)}/${fmtBytes(total)}" else fmtBytes(done)))
                },
                fontSize = 11.sp, maxLines = 1
            )
        }
        if (cfg != null) {
            val preCap = (cfg.bytes * cfg.preloadPct.coerceIn(0, 100) / 100).coerceAtLeast(1L)
            val aheadCap = (cfg.bytes * cfg.readAheadPct.coerceIn(0, 100) / 100).coerceAtLeast(1L)
            val have = ahead ?: 0L
            val target = if (ready) aheadCap else preCap
            val pf = (have.toFloat() / target).coerceIn(0f, 1f)
            val pAnim by androidx.compose.animation.core.animateFloatAsState(pf, androidx.compose.animation.core.tween(350), label = "bufP")
            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse")
            val glow by pulse.animateFloat(
                0.55f, 1f,
                androidx.compose.animation.core.infiniteRepeatable(
                    androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse
                ),
                label = "glow"
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Buffer", color = PreloadCol, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33FFFFFF))) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(pAnim).background(PreloadCol.copy(alpha = if (ready || pf >= 1f) 1f else glow))
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text("${fmtBytes(minOf(have, target))}/${fmtBytes(target)}", color = Color(0xFFC9CDD6), fontSize = 10.sp, maxLines = 1)
            }
            if (!ready) {
                Text(
                    if (have >= preCap) "Buffer cukup, membuka video…" else "Sisa ${fmtBytes(preCap - have)} sampai video main",
                    color = LabelCol, fontSize = 10.sp, maxLines = 1
                )
            }
            Spacer(Modifier.height(5.dp))
            CacheBar(cfg, behind, ahead, barHeight = 10.dp)
            Spacer(Modifier.height(3.dp))
            CacheLegend(cfg, behind, ahead)
        }
    }
}

// ======================= Playlist torrent (bundle banyak file) =======================

@Composable
private fun Badge(text: String, light: Boolean) {
    Text(
        text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        color = if (light) Color(0xFF1B1D22) else Color(0xFFD5D8DE),
        modifier = Modifier.clip(RoundedCornerShape(5.dp))
            .background(if (light) Color(0xFFE8EAEE) else Color(0xFF45484F))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun PlaylistBtn(text: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier.height(48.dp).clip(shape).border(1.dp, Color(0xFF4A4C52), shape).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
    ) {
        ListIcon(Color(0xFFF5A623))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color(0xFFF5A623), fontSize = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp)
    }
}

/** Daftar file torrent: PLAY ALL, CONTINUE, lalu tiap file (nama folder, judul, ukuran, ekstensi). */
@Composable
fun PlaylistDialog(
    info: TorrInfo,
    files: List<TorrFile>,
    viewed: Set<Int>,
    currentId: Int,
    onPlay: (Int) -> Unit,
    onPlayAll: () -> Unit,
    onContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.94f).widthIn(max = 600.dp).fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(24.dp)).background(CardBg)
        ) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp)) {
                Text(
                    info.title.ifBlank { "Torrent" }, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                Text(statLabel(info), color = LabelCol, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                StatLines(info, 0L)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaylistBtn("PLAY ALL", Modifier.weight(1f), onPlayAll)
                PlaylistBtn("CONTINUE", Modifier.weight(1f), onContinue)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(files.size, key = { files[it].id }) { i ->
                    val f = files[i]
                    val now = f.id == currentId
                    Row(
                        Modifier.fillMaxWidth().clickable { onPlay(i) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (f.folder.isNotEmpty()) {
                                Row(verticalAlignment = Alignment.Top) {
                                    FolderIcon(Color(0xFFB9BEC9), Modifier.padding(top = 3.dp).size(width = 20.dp, height = 16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(f.folder, color = Color(0xFFD0D3DA), fontSize = 16.sp, lineHeight = 20.sp)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (f.id in viewed) { ViewedDot(); Spacer(Modifier.width(8.dp)) }
                                Text(f.title, color = if (now) Accent else Color.White, fontSize = 16.sp, lineHeight = 21.sp)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Badge(fmtBytes(f.length), true)
                            if (f.ext.isNotEmpty()) Badge("." + f.ext, false)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
                }
            }
        }
    }
}

// ======================= Seek bar: merah = pernah diputar, titik = posisi, merah muda = buffer =======================

private val SeekTrack = Color(0x55FFFFFF)
private val SeekWatched = Color(0xFFFF0000)
private val SeekBuffer = Color(0xB3FF0000)

@Composable
fun TorrSeekBar(
    posMs: Long,
    lenMs: Long,
    bufferEndMs: Long,
    watched: List<LongArray>,
    onSeeking: (Long) -> Unit,
    onSeekDone: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val thumbK by androidx.compose.animation.core.animateFloatAsState(
        if (drag != null) 1.4f else 1f, androidx.compose.animation.core.tween(120), label = "thumb"
    )
    val frac: Float = drag ?: if (lenMs > 0) (posMs.toFloat() / lenMs).coerceIn(0f, 1f) else 0f

    Canvas(
        modifier.height(40.dp)
            .pointerInput(lenMs) {
                val pad = 12.dp.toPx()
                detectTapGestures { o ->
                    val w = size.width - 2 * pad
                    if (lenMs > 0 && w > 0f) {
                        val f = ((o.x - pad) / w).coerceIn(0f, 1f)
                        onSeekDone((f * lenMs).toLong())
                    }
                }
            }
            .pointerInput(lenMs) {
                val pad = 12.dp.toPx()
                fun fracOf(x: Float): Float {
                    val w = size.width - 2 * pad
                    return if (w > 0f) ((x - pad) / w).coerceIn(0f, 1f) else 0f
                }
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        if (lenMs > 0) { val f = fracOf(o.x); drag = f; onSeeking((f * lenMs).toLong()) }
                    },
                    onHorizontalDrag = { change, _ ->
                        if (lenMs > 0) {
                            change.consume()
                            val f = fracOf(change.position.x)
                            drag = f
                            onSeeking((f * lenMs).toLong())
                        }
                    },
                    onDragEnd = {
                        val f = drag
                        drag = null
                        if (f != null && lenMs > 0) onSeekDone((f * lenMs).toLong())
                    },
                    onDragCancel = { drag = null }
                )
            }
    ) {
        val pad = 12.dp.toPx()
        val h = 5.dp.toPx()
        val cy = size.height / 2f
        val top = cy - h / 2f
        val w = size.width - 2 * pad
        if (w <= 0f) return@Canvas
        drawRoundRect(SeekTrack, Offset(pad, top), Size(w, h), CornerRadius(h / 2f))
        val tx = pad + frac * w
        if (lenMs > 0) {
            // bagian yang pernah diputar
            for (r in watched) {
                val x1 = pad + (r[0].toFloat() / lenMs).coerceIn(0f, 1f) * w
                val x2 = pad + (r[1].toFloat() / lenMs).coerceIn(0f, 1f) * w
                if (x2 > x1) drawRect(SeekWatched, Offset(x1, top), Size(x2 - x1, h))
            }
            // buffer yang sudah terunduh di depan posisi putar
            val bx = pad + (bufferEndMs.toFloat() / lenMs).coerceIn(0f, 1f) * w
            if (bx > tx) drawRect(SeekBuffer, Offset(tx, top), Size(bx - tx, h))
        }
        drawCircle(SeekWatched.copy(alpha = 0.28f), 12.dp.toPx() * thumbK, Offset(tx, cy))
        drawCircle(SeekWatched, 7.dp.toPx() * thumbK, Offset(tx, cy))
    }
}


/** Tab bawah layar depan: Torrent / Tool Download Manager. */
@Composable
fun HomeTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).navigationBarsPadding()) {
        for ((i, label) in listOf("Torrent", "Tool Download Manager").withIndex()) {
            val on = selected == i
            val col by androidx.compose.animation.animateColorAsState(if (on) Accent else Muted, label = "tab")
            Column(
                Modifier.weight(1f).clickable { onSelect(i) }.padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(label, color = col, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (on) Accent else Color.Transparent))
            }
        }
    }
}
