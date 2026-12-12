package com.gidic.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

// ======================= Kosakata (menu titik 3 di Home) =======================

@Composable
fun VocabScreen(
    history: History,
    selected: MutableList<String>,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onClear: () -> Unit
) {
    val list = history.items.reversed()
    Column(Modifier.fillMaxSize().background(Bg)) {
        TopBar("Kosakata", onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (list.isEmpty()) item { Text("Belum ada kata yang diterjemahkan.", color = Muted, fontSize = 14.sp) }
            items(list, key = { it.word.lowercase() }) { item ->
                val k = item.word.lowercase()
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(RowBg)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GreenCheck(k in selected) { if (it) selected.add(k) else selected.remove(k) }
                    Spacer(Modifier.width(14.dp))
                    Text(item.word, color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(100.dp))
                    Text("=", color = Muted, fontSize = 14.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(item.meaning, color = Muted, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box(Modifier.clickable { history.remove(item.word); selected.remove(k) }.padding(4.dp)) { TrashIcon(Muted) }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(14.dp)).background(Accent).clickable(onClick = onExport),
                contentAlignment = Alignment.Center
            ) { Text("Export Excel", color = OnAccent, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A3548)).clickable(onClick = onClear),
                contentAlignment = Alignment.Center
            ) { Text("Hapus Riwayat", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

// ======================= Popup cari subtitle (gambar 3) =======================

@Composable
private fun DlgRow(onClick: () -> Unit, highlight: Boolean, icon: @Composable () -> Unit, text: String) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) { icon() }
        Spacer(Modifier.width(14.dp))
        Text(text, color = if (highlight) Accent else Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SubtitleDialog(
    startDir: String,
    videoBase: String,
    fileAccess: Boolean,
    onNeedAccess: () -> Unit,
    onPick: (String) -> Unit,
    onManual: () -> Unit,
    onOnline: () -> Unit,
    onSkip: () -> Unit
) {
    var dir by remember(startDir) { mutableStateOf(startDir) }
    val entries: Pair<List<File>, List<File>> = remember(dir, fileAccess) {
        if (!fileAccess) Pair(emptyList<File>(), emptyList<File>())
        else {
            val all = File(dir).listFiles()?.toList() ?: emptyList()
            val dirs = all.filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name.lowercase() }
            val subs = all.filter { it.isFile && it.extension.lowercase() == "srt" }
                .sortedWith(compareByDescending<File> { isSameNameSub(it, videoBase) }.thenBy { it.name.lowercase() })
            Pair(dirs, subs)
        }
    }
    val canUp = dir != "/" && dir != "/storage" && File(dir).parent != null

    Dialog(onDismissRequest = onSkip, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.88f).widthIn(max = 520.dp).fillMaxHeight(0.9f)
                .clip(RoundedCornerShape(26.dp)).background(Color(0xFF26282E))
        ) {
            Text(
                "Pilih subtitle", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 6.dp)
            )
            Text(
                dir, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)
            )
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (!fileAccess) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "Untuk menelusuri folder dan membaca .srt, izinkan akses semua file. Atau pilih file secara manual.",
                                color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable(onClick = onNeedAccess)
                                    .padding(horizontal = 22.dp, vertical = 10.dp)
                            ) { Text("Beri akses file", color = OnAccent, fontWeight = FontWeight.Medium) }
                        }
                    }
                } else {
                    if (canUp) item {
                        DlgRow({ dir = File(dir).parent ?: dir }, false, { BackIcon(Color.White) }, "(Folder up)")
                    }
                    items(entries.first, key = { it.absolutePath }) { f ->
                        DlgRow({ dir = f.absolutePath }, false, { FolderIcon(Color(0xFFB9BEC9), Modifier.size(width = 26.dp, height = 22.dp)) }, f.name)
                    }
                    items(entries.second, key = { it.absolutePath }) { f ->
                        DlgRow({ onPick(f.absolutePath) }, isSameNameSub(f, videoBase), { CCIcon(Accent) }, f.name)
                    }
                    if (entries.first.isEmpty() && entries.second.isEmpty()) item {
                        Text("Tidak ada subfolder atau file .srt di sini.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onManual) { Text("Pilih file…", color = Color.White) }
                TextButton(onClick = onOnline) { Text("Cari online", color = Color.White) }
                TextButton(onClick = onSkip) { Text("Tanpa subtitle", color = Accent) }
            }
        }
    }
}
