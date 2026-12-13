package com.stremio.v3

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Pustaka lokal (tab Offline): memindai folder video di HP.
 * Default: folder film/unduhan umum di penyimpanan internal DAN kartu SD (dicocokkan tanpa peduli huruf besar/kecil);
 * semuanya bisa dihapus pengguna (tidak ada yang permanen), dan bisa ditambah lewat tombol Add.
 *
 * Hemat: hasil pindai (path, ukuran, tanggal ubah, durasi) disimpan di filesDir/offline_index.json.
 * Pindai berikutnya hanya membaca daftar file (murah); durasi hanya dihitung untuk file BARU atau yang berubah.
 * Penyaringan menit/MB dilakukan di UI (bisa diubah tanpa pindai ulang), jadi di sini semua video >= FLOOR dikirim.
 *
 * Sengaja berdiri sendiri: tidak menyentuh torrent engine, server stream, maupun player.
 */
object OfflineScan {
    val VIDEO_EXT = setOf("mkv", "mp4", "avi", "m4v", "ts", "mov", "webm", "wmv", "flv", "mpg", "mpeg", "3gp")
    private const val MAX_DEPTH = 14
    /** Di bawah ini bukan film/episode (stiker, klip chat) - tidak pernah dipindai agar cepat. */
    const val FLOOR_BYTES = 20L * 1048576L
    private const val INDEX_FILE = "offline_index.json"

    private val lock = Any()
    @Volatile private var lastWarm = 0L

    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Buka layar "Akses semua file" untuk app ini (Android 11+), atau minta izin baca (Android 10 ke bawah). */
    fun request(act: Activity) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                act.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${act.packageName}")))
            } else {
                act.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 77)
            }
        } catch (_: Throwable) {
            try { act.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (_: Throwable) {}
        }
    }

    /** Pindai di latar saat app dibuka supaya perpustakaan sudah siap ketika tab dibuka. */
    fun warm(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastWarm < 30_000) return
        lastWarm = now
        val app = ctx.applicationContext
        Thread { try { scan(app) } catch (_: Throwable) {} }.start()
    }

    /** Folder bawaan (relatif terhadap akar penyimpanan internal). Dipindai otomatis bila ada. */
    val DEFAULT_INTERNAL = listOf(
        "Movies", "Movie", "Films", "Film", "Bioskop", "Sinema", "Nonton", "Videos", "Video",
        "Download", "Downloads", "Unduhan", "Unduh", "Media/Video",
        "Series", "TV Series", "Anime", "Drama",
        "ADM", "1DM", "UCDownloads", "Opera/downloads", "Opera/unduhan",
        "Telegram/Telegram Video", "Download/Telegram",
        "Android/data/com.android.chrome/files/Download",
        "Download/Browser", "Unduhan/Browser", "Unduhan/Film", "Download/Film"
    )

    /** Folder bawaan di kartu SD / penyimpanan eksternal (/storage/XXXX-XXXX/...): nama umum yang sama dengan internal. */
    val DEFAULT_SD = listOf(
        "Movies", "Movie", "Films", "Film", "Bioskop", "Sinema", "Nonton", "Videos", "Video",
        "Download", "Downloads", "Unduhan", "Unduh", "Series", "TV Series", "Anime", "Drama",
        "Telegram/Telegram Video", "Download/Telegram"
    )

    private const val PREFS = "offline_folders"
    private const val KEY_CUSTOM = "custom"
    private const val KEY_REMOVED = "removed"   // folder bawaan yang dihapus pengguna

    private fun internalRoot(): File? = try { Environment.getExternalStorageDirectory() } catch (_: Throwable) { null }

    private fun sdRoots(): List<File> = try {
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() } ?: emptyList()
    } catch (_: Throwable) { emptyList() }

    /** Cocokkan nama folder tanpa peduli huruf besar/kecil: "movie" di kartu SD cocok dengan "Movie" / "Movies" di daftar. */
    private fun matchIn(root: File, names: List<String>, out: MutableList<File>) {
        val kids = try { root.listFiles() } catch (_: Throwable) { null }
        for (n in names) {
            val top = n.substringBefore('/')
            val rest = if (n.contains('/')) n.substringAfter('/') else ""
            val dir = kids?.firstOrNull { it.isDirectory && it.name.equals(top, ignoreCase = true) } ?: File(root, top)
            out.add(if (rest.isEmpty()) dir else File(dir, rest))
        }
    }

    /** Semua folder bawaan yang benar-benar ada di HP ini (internal + semua kartu SD), termasuk yang sudah dihapus pengguna. */
    private fun allDefaultFolders(): List<File> {
        val out = ArrayList<File>()
        internalRoot()?.let { matchIn(it, DEFAULT_INTERNAL, out) }
        for (sd in sdRoots()) matchIn(sd, DEFAULT_SD, out)
        val seen = HashSet<String>()
        return out.filter { try { it.isDirectory } catch (_: Throwable) { false } }.filter { seen.add(it.absolutePath.lowercase()) }
    }

    fun removedDefaults(ctx: Context): List<String> = try {
        val arr = JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_REMOVED, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
    } catch (_: Throwable) { emptyList() }

    private fun saveRemoved(ctx: Context, list: List<String>) {
        val arr = JSONArray()
        list.distinct().forEach { arr.put(it) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_REMOVED, arr.toString()).apply()
    }

    /** Folder bawaan yang masih aktif (belum dihapus pengguna). */
    fun defaultFolders(ctx: Context): List<File> {
        val removed = removedDefaults(ctx)
        return allDefaultFolders().filter { it.absolutePath !in removed }
    }

    /** Kembalikan semua folder bawaan yang pernah dihapus. */
    fun resetDefaults(ctx: Context) = saveRemoved(ctx, emptyList())

    fun customFolders(ctx: Context): List<String> = try {
        val arr = JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CUSTOM, "[]"))
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
    } catch (_: Throwable) { emptyList() }

    private fun saveCustom(ctx: Context, list: List<String>) {
        val arr = JSONArray()
        list.distinct().forEach { arr.put(it) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CUSTOM, arr.toString()).apply()
    }

    /** Tambah folder. Bila itu folder bawaan yang pernah dihapus, cukup diaktifkan lagi. */
    fun addCustomFolder(ctx: Context, path: String) {
        if (path in removedDefaults(ctx)) saveRemoved(ctx, removedDefaults(ctx).filter { it != path })
        else if (allDefaultFolders().none { it.absolutePath == path }) saveCustom(ctx, customFolders(ctx) + path)
    }

    /** Hapus folder dari daftar pindai: folder tambahan dibuang, folder bawaan dicatat sebagai "dihapus" (tidak ada yang permanen). */
    fun removeCustomFolder(ctx: Context, path: String) {
        saveCustom(ctx, customFolders(ctx).filter { it != path })
        if (allDefaultFolders().any { it.absolutePath == path }) saveRemoved(ctx, removedDefaults(ctx) + path)
    }

    /** Alamat folder hasil pemilih folder (SAF) -> path file biasa (butuh akses semua file). Null bila tidak dikenali. */
    fun treeUriToPath(uri: Uri): String? = try {
        val id = android.provider.DocumentsContract.getTreeDocumentId(uri)   // "primary:Movies" / "1234-ABCD:Film"
        val vol = id.substringBefore(':')
        val rel = id.substringAfter(':', "")
        val base = if (vol.equals("primary", true)) (internalRoot()?.absolutePath ?: "/storage/emulated/0") else "/storage/$vol"
        if (rel.isEmpty()) base else "$base/$rel"
    } catch (_: Throwable) { null }

    /** Daftar folder untuk UI: [{path, builtin, exists}]. */
    fun foldersJson(ctx: Context): JSONArray {
        val out = JSONArray()
        defaultFolders(ctx).forEach { out.put(JSONObject().put("path", it.absolutePath).put("builtin", true).put("exists", true)) }
        customFolders(ctx).forEach { out.put(JSONObject().put("path", it).put("builtin", false).put("exists", File(it).isDirectory)) }
        return out
    }

    /** Folder yang dipindai: bawaan + tambahan pengguna; folder di dalam folder lain dibuang supaya tidak dipindai dua kali. */
    private fun roots(ctx: Context): List<File> {
        val all = (defaultFolders(ctx) + customFolders(ctx).map { File(it) }).filter { try { it.isDirectory && it.canRead() } catch (_: Throwable) { false } }
        val paths = all.map { try { it.canonicalPath } catch (_: Throwable) { it.absolutePath } }.distinct().sortedBy { it.length }
        val keep = ArrayList<String>()
        for (p in paths) if (keep.none { p == it || p.startsWith("$it/") }) keep.add(p)
        return keep.map { File(it) }
    }

    private class Found(val path: String, val name: String, val size: Long, val mtime: Long) { var dur: Long = -1 }

    private fun loadIndex(ctx: Context): Map<String, JSONObject> {
        val out = HashMap<String, JSONObject>()
        try {
            val f = File(ctx.filesDir, INDEX_FILE)
            if (!f.exists()) return out
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) { val o = arr.optJSONObject(i) ?: continue; out[o.optString("path")] = o }
        } catch (_: Throwable) {}
        return out
    }

    private fun saveIndex(ctx: Context, list: List<Found>) {
        try {
            val arr = JSONArray()
            for (f in list) arr.put(JSONObject().put("path", f.path).put("size", f.size).put("mtime", f.mtime).put("dur", f.dur))
            val tmp = File(ctx.filesDir, "$INDEX_FILE.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(File(ctx.filesDir, INDEX_FILE))
        } catch (_: Throwable) {}
    }

    private fun duration(path: String): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) { 0L } finally { try { r.release() } catch (_: Throwable) {} }
    }

    /** Hasil: [{path,name,size,mtime,dur}] (dur dalam ms, 0 = tidak diketahui). */
    fun scan(ctx: Context): JSONArray = synchronized(lock) {
        val found = ArrayList<Found>()
        val seen = HashSet<String>()
        for (root in roots(ctx)) walk(root, 0, found, seen)

        val cached = loadIndex(ctx)
        val todo = ArrayList<Found>()
        for (f in found) {
            val c = cached[f.path]
            if (c != null && c.optLong("size") == f.size && c.optLong("mtime") == f.mtime && c.has("dur")) f.dur = c.optLong("dur")
            else todo.add(f)
        }
        if (todo.isNotEmpty()) {
            val pool = Executors.newFixedThreadPool(4)
            try {
                pool.invokeAll(todo.map { f -> Callable { f.dur = duration(f.path); Unit } })
            } finally { pool.shutdown() }
        }
        // Cache selalu ditulis ulang dari daftar terkini: file yang sudah dihapus ikut hilang.
        if (todo.isNotEmpty() || cached.size != found.size) saveIndex(ctx, found)

        val out = JSONArray()
        for (f in found) out.put(JSONObject().put("path", f.path).put("name", f.name).put("size", f.size).put("mtime", f.mtime).put("dur", f.dur))
        out
    }

    private fun walk(dir: File, depth: Int, out: MutableList<Found>, seen: HashSet<String>) {
        if (depth > MAX_DEPTH) return
        val kids = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
        for (f in kids) {
            val name = f.name
            if (f.isDirectory) {
                if (name.startsWith(".")) continue
                walk(f, depth + 1, out, seen)
            } else {
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in VIDEO_EXT) continue
                val size = f.length()
                if (size < FLOOR_BYTES) continue
                if (!seen.add(f.absolutePath)) continue
                out.add(Found(f.absolutePath, name, size, f.lastModified()))
            }
        }
    }
}
