package com.gidic.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Satu item yang diputar. Untuk torrent: [torrHash] dan [torrFile] terisi, [uri] = alamat stream TorrServer,
 * [path] = kunci tetap "torr:hash:index" (dipakai menyimpan posisi, subtitle, dan bagian yang sudah ditonton).
 */
data class VideoItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val path: String,
    val durationMs: Long,
    val torrHash: String = "",
    val torrFile: TorrFile? = null
)

internal fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            var ie = i
            while (ie < a.length && a[ie].isDigit()) ie++
            var je = j
            while (je < b.length && b[je].isDigit()) je++
            val na = a.substring(i, ie).trimStart('0')
            val nb = b.substring(j, je).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ie
            j = je
        } else {
            val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/** Izin akses file: hanya dipakai untuk menelusuri folder saat memilih subtitle (.srt) dari penyimpanan. */
object Library {
    /** Akses file mentah (untuk menelusuri folder & membaca .srt). */
    fun hasFileAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun storagePerm(): String = Manifest.permission.READ_EXTERNAL_STORAGE

    fun openAllFilesSettings(ctx: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
        } catch (_: Exception) {
            try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (_: Exception) {}
        }
    }
}

/** srt dianggap "senama" bila namanya sama dengan video, atau diawali nama video + titik (mis. Video.en.srt). */
internal fun isSameNameSub(f: File, videoBase: String): Boolean {
    val n = f.nameWithoutExtension
    return n.equals(videoBase, true) || n.startsWith("$videoBase.", true)
}

/** Cari subtitle otomatis: yang pernah dipilih untuk video ini, lalu srt senama di folder video (hanya video lokal). */
internal fun findAutoSub(saved: String?, v: VideoItem): Pair<String, ByteArray>? {
    if (!saved.isNullOrEmpty()) {
        val f = File(saved)
        if (f.isFile) try { return f.absolutePath to f.readBytes() } catch (_: Exception) {}
    }
    if (v.torrFile != null || v.uri.isRemote()) return null
    val base = v.name.substringBeforeLast('.')
    val dir = File(v.path).parentFile ?: return null
    val cands = dir.listFiles()?.filter { it.isFile && it.extension.lowercase() == "srt" && isSameNameSub(it, base) } ?: return null
    // Prioritas: persis senama, lalu bertag English (.en/.eng/.english), lalu sisanya.
    val enTag = Regex("\\.(en|eng|english)(\\.\\d+)?$", RegexOption.IGNORE_CASE)
    val best = cands.minByOrNull {
        val n = it.nameWithoutExtension
        when {
            n.equals(base, true) -> 0
            enTag.containsMatchIn(n) -> 1
            else -> 2
        }
    } ?: return null
    return try { best.absolutePath to best.readBytes() } catch (_: Exception) { null }
}
