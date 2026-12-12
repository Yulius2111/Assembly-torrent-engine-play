package com.gidic.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun badgeColor(s: DlState): Color = when (s) {
    DlState.QUEUED -> Color(0xFF8E9BAE)
    DlState.DOWNLOADING -> Color(0xFF22B8D8)
    DlState.PAUSED -> Color(0xFFE0A33A)
    DlState.COMPLETED -> Color(0xFF54B88F)
    DlState.CANCELED -> Color(0xFFE0A33A)
    DlState.FAILED -> Color(0xFFE88F8F)
}

@Composable
private fun MiniBtn(text: String, enabled: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x22FFFFFF)).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) { Text(text, color = if (enabled) color else Color(0xFF5E6878), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun DlCard(it: DlItem, onToggle: () -> Unit, onDelete: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
    val p by animateFloatAsState(it.percent / 100f, label = "dlp")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(RowBg).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(it.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(
                it.state.label, color = Color(0xFF10151F), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(badgeColor(it.state)).padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { p }, color = badgeColor(it.state), trackColor = Color(0x22FFFFFF),
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
        )
        Spacer(Modifier.height(6.dp))
        Row {
            Text("${fmtMB(it.downloaded)} / ${fmtMB(it.total)} MB", color = Color(0xFFC9CDD6), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("${it.percent}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Row {
            val live = it.state == DlState.DOWNLOADING
            Text(if (live) fmtRate(it.speed) else "-", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("ETA ${if (live) fmtEta(it.etaSec) else "--"}", color = Muted, fontSize = 12.sp)
        }
        if (it.state == DlState.FAILED && it.error.isNotEmpty()) {
            Text(it.error, color = Color(0xFFE88F8F), fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Play/Pause di depan, Delete di belakang (dipisah jauh); Delete ikut menghapus file aslinya.
            val canToggle = it.state == DlState.QUEUED || it.state == DlState.DOWNLOADING || it.state == DlState.PAUSED || (it.state == DlState.FAILED && it.url.isNotEmpty())
            val label = if (it.state == DlState.PAUSED || it.state == DlState.FAILED) "Play" else "Pause"
            MiniBtn(label, canToggle, Color(0xFF22B8D8), onToggle)
            Spacer(Modifier.weight(1f))
            MiniBtn(if (armed) "Hapus file?" else "Delete", true, Color(0xFFE88F8F)) { if (armed) { armed = false; onDelete() } else armed = true }
        }
    }
}

/** Tool Download Manager: maksimal 5 item, terbaru di atas, diproses dari bawah, 2 unduhan sekaligus. */
@Composable
fun DownloadScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val dlItems = DownloadCenter.items

    var status by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<TorrInfo?>(null) }
    val picked = remember { mutableStateListOf<Int>() }

    fun check() {
        if (busy) return
        if (dlItems.size >= DownloadCenter.MAX_ITEMS) { error = "Antrian penuh (maksimal ${DownloadCenter.MAX_ITEMS}). Hapus salah satu dulu."; return }
        val u = url.trim()
        busy = true; error = null
        scope.launch {
            try {
                if (DownloadCenter.isTorrentInput(u)) {
                    status = "Mengambil info torrent lewat TorrServer…"
                    val info = withContext(Dispatchers.IO) { DownloadCenter.checkMagnet(ctx, u) }
                    val files = info.files
                    if (files.size == 1) {
                        val err = DownloadCenter.addTorrentFiles(ctx, info, files)
                        if (err != null) error = err else url = ""
                    } else {
                        picked.clear()
                        // File terbesar dipilih dulu (biasanya videonya)
                        files.maxByOrNull { it.length }?.let { picked.add(it.id) }
                        pending = info
                    }
                } else {
                    val meta = withContext(Dispatchers.IO) { DownloadCenter.check(u) }
                    val err = DownloadCenter.add(ctx, u, meta)
                    if (err != null) error = err else url = ""
                }
            } catch (e: Exception) {
                error = e.message ?: "URL tidak valid."
            }
            status = ""
            busy = false
        }
    }

    pending?.let { info ->
        val free = DownloadCenter.MAX_ITEMS - dlItems.size
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null; if (!DownloadCenter.holds(info.hash)) TorrApi.dropAsync(info.hash) },
            title = { Text("Pilih file (maks $free)") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(info.files, key = { it.id }) { f ->
                        val on = f.id in picked
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (on) picked.remove(f.id) else if (picked.size < free) picked.add(f.id)
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.Checkbox(checked = on, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(fmtBytes(f.length), fontSize = 11.sp, color = Muted)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    enabled = picked.isNotEmpty(),
                    onClick = {
                        val sel = info.files.filter { it.id in picked }
                        pending = null
                        val err = DownloadCenter.addTorrentFiles(ctx, info, sel)
                        if (err != null) error = err else url = ""
                    }
                ) { Text("Tambah") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    pending = null; if (!DownloadCenter.holds(info.hash)) TorrApi.dropAsync(info.hash)
                }) { Text("Batal") }
            }
        )
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        TopBar("Tool Download Manager", onBack)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = url, onValueChange = { url = it; error = null },
                label = { Text("Magnet torrent atau URL file") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (busy) Color(0xFF3A4252) else Accent)
                    .clickable(enabled = !busy) { check() },
                contentAlignment = Alignment.Center
            ) {
                if (busy) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                else Text("Check & Add", color = OnAccent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            if (status.isNotEmpty()) Text(status, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            error?.let { Text(it, color = Color(0xFFE88F8F), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Antrian ${dlItems.size}/${DownloadCenter.MAX_ITEMS} · maks ${DownloadCenter.MAX_ACTIVE} aktif", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(
                    "Anti mati", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                        try {
                            val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager
                            if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
                                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                            } else Toast.makeText(ctx, "Sudah dikecualikan dari penghemat baterai.", Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {
                            try { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
                        }
                    }.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(dlItems.toList(), key = { it.id }) { d ->
                    DlCard(
                        d,
                        onToggle = { if (d.state == DlState.PAUSED || d.state == DlState.FAILED) DownloadCenter.resume(ctx, d) else DownloadCenter.pause(ctx, d) },
                        onDelete = { DownloadCenter.delete(ctx, d) }
                    )
                }
            }
            if (dlItems.isEmpty()) {
                Text(
                    "Belum ada unduhan. Tempel link magnet (diunduh lewat TorrServer) atau URL file, lalu tekan Check & Add. Unduhan berjalan di latar dengan notifikasi progres dan tersimpan di folder Download/KlikTorrentEngine.",
                    color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp)
                )
            }
        }
    }
}
