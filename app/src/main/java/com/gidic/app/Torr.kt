package com.gidic.app

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipFile

// ======================= Model =======================

const val T_ADDED = 0
const val T_GETINFO = 1
const val T_PRELOAD = 2
const val T_WORKING = 3
const val T_CLOSED = 4
const val T_INDB = 5

/** Satu file di dalam torrent. offset = posisi byte file ini di dalam seluruh torrent (untuk menghitung buffer). */
data class TorrFile(val id: Int, val path: String, val length: Long, val offset: Long) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = if (path.contains('/')) path.substringBeforeLast('/').substringAfterLast('/') else ""
    val ext: String get() = if (name.contains('.')) name.substringAfterLast('.').lowercase() else ""
    val title: String get() = if (name.contains('.')) name.substringBeforeLast('.') else name
}

data class TorrInfo(
    val hash: String,
    val title: String,
    val stat: Int,
    val statString: String,
    val activePeers: Int,
    val totalPeers: Int,
    val seeds: Int,
    val downSpeed: Double,      // byte per detik
    val upSpeed: Double,        // byte per detik
    val torrentSize: Long,
    val preloaded: Long,
    val preloadSize: Long,
    val files: List<TorrFile>,
    /** Akumulasi byte yang sudah terunduh dari peer sejak torrent ditambahkan (0 bila server tidak melaporkan). */
    val downloaded: Long = 0L
)

/**
 * Mode koneksi seperti Stremio. Dipetakan ke pengaturan TorrServer: jumlah koneksi peer + batas kecepatan unduh (KB/s).
 * - Soft: peer sedikit, batas kecil (hemat data, HP/router murah tidak hang).
 * - Default: ~55 koneksi, batas sedang untuk pemutaran biasa.
 * - Fast: peer lebih banyak + batas lebih tinggi supaya buffer cepat terisi.
 * - Ultra Fast: peer terbanyak, batas naik (soft limit 8 MB/s = 64 Mbps).
 */
enum class TorrMode(val id: String, val label: String, val connections: Int, val downKBs: Int, val upKBs: Int, val desc: String) {
    SOFT("soft", "Soft", 35, 3072, 128, "35 koneksi, maks 3 MB/s"),
    DEFAULT("default", "Default", 55, 4096, 256, "55 koneksi, maks 4 MB/s"),
    FAST("fast", "Fast", 200, 6144, 512, "200 koneksi, maks 6 MB/s"),
    ULTRA("ultra", "Ultra Fast", 400, 10240, 1024, "400 koneksi, batas naik sampai 8-10 MB/s");

    companion object {
        fun of(id: String?): TorrMode = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** Status cache TorrServer: potongan (piece) mana yang sudah selesai diunduh. */
class CacheState(val pieceLen: Long, val done: Set<Int>)

private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "mov", "m4v", "webm", "ts", "m2ts", "mts", "mpg", "mpeg", "wmv", "flv", "3gp", "ogv")
private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "ogg", "opus", "aac", "wav", "wma")

/** File yang bisa diputar, urut natural (E01, E02, ... E10). Bila tidak ada video, pakai audio. */
fun playableFiles(files: List<TorrFile>): List<TorrFile> {
    val big = 500L * 1024 * 1024
    val video = files.filter {
        it.ext in VIDEO_EXT && (it.ext != "ts" && it.ext != "m2ts" && it.ext != "mts" || it.length > big)
    }
    val list = if (video.isNotEmpty()) video else files.filter { it.ext in AUDIO_EXT }
    return list.sortedWith { a, b -> naturalCompare(a.path, b.path) }
}

fun fmtBytes(b: Long): String {
    if (b < 1024) return "%.1f B".format(b.toDouble())
    val units = "KMGTPE"
    var v = b / 1024.0
    var i = 0
    while (v >= 1024.0 && i < units.length - 1) { v /= 1024.0; i++ }
    return "%.1f %sB".format(v, units[i])
}

/** Kecepatan dalam byte: KB/s atau MB/s. */
fun fmtSpeed(bytesPerSec: Double): String = fmtRate(bytesPerSec)

fun statLabel(t: TorrInfo?): String = when (t?.stat) {
    T_ADDED -> "TORRENT ADDED"
    T_GETINFO -> "GETTING TORRENT INFO"
    T_PRELOAD -> "PRELOAD TORRENT"
    T_WORKING -> "TORRENT WORKING"
    T_CLOSED -> "TORRENT CLOSED"
    T_INDB -> "TORRENT IN DB"
    else -> (t?.statString ?: "").uppercase()
}

// ======================= HTTP API TorrServer =======================

object TorrApi {
    const val HOST = "http://127.0.0.1:8090"

    private fun request(method: String, path: String, body: String?, timeoutMs: Int): String {
        val c = URL(HOST + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 3000
            c.readTimeout = timeoutMs
            c.requestMethod = method
            c.useCaches = false
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            if (code != 200) {
                val err = try { c.errorStream?.bufferedReader()?.use { it.readText() } } catch (_: Exception) { null }
                throw IOException("HTTP $code" + if (!err.isNullOrBlank()) ": " + err.trim().take(160) else "")
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Versi server (mis. "MatriX.152"), atau string kosong bila server tidak berjalan. */
    fun echo(): String = try { request("GET", "/echo", null, 1500).trim() } catch (_: Exception) { "" }

    fun shutdown() {
        try { request("GET", "/shutdown", null, 2000) } catch (_: Exception) {}
    }

    // ---------- link ----------

    /** Hash torrent (hex huruf kecil) dari magnet / hash polos. Null bila tidak ditemukan. */
    fun hashOf(link: String): String? {
        val t = link.trim()
        val m = Regex("(?i)btih:([0-9a-z]{32,40})").find(t)
        val h = m?.groupValues?.get(1) ?: if (Regex("^[0-9a-fA-F]{40}$").matches(t)) t else return null
        if (h.length == 40) return h.lowercase()
        // base32 (32 karakter) -> hex
        val alpha = "abcdefghijklmnopqrstuvwxyz234567"
        var bits = 0L
        var n = 0
        val sb = StringBuilder()
        for (ch in h.lowercase()) {
            val v = alpha.indexOf(ch)
            if (v < 0) return null
            bits = (bits shl 5) or v.toLong()
            n += 5
            while (n >= 8) {
                n -= 8
                sb.append("%02x".format(((bits shr n) and 0xFF).toInt()))
            }
        }
        return if (sb.length == 40) sb.toString() else null
    }

    /** Rapikan masukan pengguna menjadi link yang dimengerti TorrServer. Null bila bukan link torrent. */
    fun normalizeLink(raw: String): String? {
        val t = raw.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        if (t.isEmpty()) return null
        if (t.startsWith("magnet:", true)) return t
        if (Regex("^[0-9a-fA-F]{40}$").matches(t)) return "magnet:?xt=urn:btih:" + t.lowercase()
        if (Regex("^[A-Za-z2-7]{32}$").matches(t)) return "magnet:?xt=urn:btih:$t"
        if (t.startsWith("http://", true) || t.startsWith("https://", true)) return t
        return null
    }

    // ---------- torrent ----------

    private fun parse(j: JSONObject): TorrInfo {
        val raw = ArrayList<Triple<Int, String, Long>>()
        val fs = j.optJSONArray("file_stats")
        if (fs != null) {
            for (i in 0 until fs.length()) {
                val o = fs.optJSONObject(i) ?: continue
                raw.add(Triple(o.optInt("id"), o.optString("path"), o.optLong("length")))
            }
        }
        raw.sortBy { it.first }
        val files = ArrayList<TorrFile>()
        var off = 0L
        for (t in raw) {
            files.add(TorrFile(t.first, t.second, t.third, off))
            off += t.third
        }
        return TorrInfo(
            hash = j.optString("hash"),
            title = j.optString("title").ifEmpty { j.optString("name") },
            stat = j.optInt("stat"),
            statString = j.optString("stat_string"),
            activePeers = j.optInt("active_peers"),
            totalPeers = j.optInt("total_peers"),
            seeds = j.optInt("connected_seeders"),
            downSpeed = j.optDouble("download_speed", 0.0).let { if (it.isNaN()) 0.0 else it },
            upSpeed = j.optDouble("upload_speed", 0.0).let { if (it.isNaN()) 0.0 else it },
            torrentSize = j.optLong("torrent_size"),
            preloaded = j.optLong("preloaded_bytes"),
            preloadSize = j.optLong("preload_size"),
            files = files,
            downloaded = maxOf(j.optLong("bytes_read_useful_data"), j.optLong("bytes_read_data"))
        )
    }

    /** Tambah torrent. Menunggu sampai info torrent didapat (bisa puluhan detik). */
    fun add(link: String): TorrInfo {
        val body = JSONObject().put("action", "add").put("link", link).put("title", "").put("poster", "")
            .put("category", "").put("data", "").put("save_to_db", false).toString()
        return parse(JSONObject(request("POST", "/torrents", body, 90_000)))
    }

    fun get(hash: String): TorrInfo {
        val body = JSONObject().put("action", "get").put("hash", hash).toString()
        return parse(JSONObject(request("POST", "/torrents", body, 6000)))
    }

    /** Buang torrent dari server, kecuali masih dipakai Download Manager. */
    fun drop(hash: String) {
        if (DownloadCenter.holds(hash)) return
        dropNow(hash)
    }

    fun dropAsync(hash: String) { Thread { dropNow(hash) }.start() }

    fun dropNow(hash: String) {
        try {
            request("POST", "/torrents", JSONObject().put("action", "drop").put("hash", hash).toString(), 6000)
        } catch (_: Exception) {}
    }

    /** Tunggu daftar file muncul (maksimal ~60 detik). Mengembalikan null bila gagal. */
    fun waitFiles(hash: String, alive: () -> Boolean): TorrInfo? {
        var n = 0
        while (alive() && n < 60) {
            try {
                val t = get(hash)
                if (t.files.isNotEmpty()) return t
            } catch (_: Exception) {}
            n++
            try { Thread.sleep(1000) } catch (_: InterruptedException) { return null }
        }
        return null
    }

    // ---------- viewed ----------

    fun viewed(hash: String): Set<Int> = try {
        val txt = request("POST", "/viewed", JSONObject().put("action", "list").put("hash", hash).toString(), 4000)
        val out = HashSet<Int>()
        if (txt.isNotBlank()) {
            val arr = JSONArray(txt)
            for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).optInt("file_index"))
        }
        out
    } catch (_: Exception) { emptySet() }

    fun setViewed(hash: String, index: Int) {
        try {
            request("POST", "/viewed", JSONObject().put("action", "set").put("hash", hash).put("file_index", index).toString(), 4000)
        } catch (_: Exception) {}
    }

    // ---------- stream & preload ----------

    fun streamUrl(hash: String, f: TorrFile): String = "$HOST/stream/${enc(f.name)}?link=$hash&index=${f.id}&play"

    /** Minta server memuat awal file (preload). Permintaan ini bisa tertahan lama, jadi dipanggil dari thread latar. */
    fun preload(hash: String, f: TorrFile) {
        try { request("GET", "/stream/${enc(f.name)}?link=$hash&index=${f.id}&preload", null, 8000) } catch (_: Exception) {}
    }

    // ---------- cache (untuk garis buffer di seek bar) ----------

    fun cache(hash: String): CacheState? = try {
        val j = JSONObject(request("POST", "/cache", JSONObject().put("action", "get").put("hash", hash).toString(), 3000))
        var pl = j.optLong("PiecesLength", 0L)
        if (pl <= 0L) pl = j.optLong("piecesLength", 0L)
        val ps = j.optJSONObject("Pieces") ?: j.optJSONObject("pieces")
        val done = HashSet<Int>()
        var maxLen = 0L
        if (ps != null) {
            val keys = ps.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = ps.optJSONObject(k) ?: continue
                val len = o.optLong("Length", 0L)
                val size = o.optLong("Size", 0L)
                if (len > maxLen) maxLen = len
                val ok = o.optBoolean("Completed", false) || (len > 0 && size >= len)
                if (ok) {
                    val id = o.optInt("Id", k.toIntOrNull() ?: -1)
                    if (id >= 0) done.add(id)
                }
            }
        }
        if (pl <= 0L) pl = maxLen
        if (pl <= 0L) null else CacheState(pl, done)
    } catch (_: Exception) { null }

    /**
     * Perkiraan batas data yang sudah terunduh di depan posisi putar (dalam ms).
     * Posisi waktu dipetakan ke posisi byte secara linear.
     */
    fun bufferEndMs(c: CacheState, f: TorrFile, posMs: Long, lenMs: Long): Long {
        if (lenMs <= 0 || f.length <= 0 || c.pieceLen <= 0) return posMs
        val fileEnd = f.offset + f.length
        val posByte = f.offset + (f.length * (posMs.toDouble() / lenMs)).toLong().coerceIn(0L, f.length - 1)
        var p = (posByte / c.pieceLen).toInt()
        val last = ((fileEnd - 1) / c.pieceLen).toInt()
        if (p !in c.done) return posMs
        while (p < last && (p + 1) in c.done) p++
        val endByte = minOf((p + 1) * c.pieceLen, fileEnd) - f.offset
        return (endByte.toDouble() / f.length * lenMs).toLong().coerceIn(posMs, lenMs)
    }

    /** Posisi byte (relatif ke seluruh torrent) untuk waktu putar tertentu; lenMs <= 0 -> awal file. */
    fun posByte(f: TorrFile, posMs: Long, lenMs: Long): Long {
        if (lenMs <= 0 || f.length <= 0) return f.offset
        return f.offset + (f.length * (posMs.toDouble() / lenMs)).toLong().coerceIn(0L, f.length - 1)
    }

    /** Byte yang sudah ada di cache secara berurutan: (di belakang posisi, di depan posisi). */
    fun cacheFill(c: CacheState, f: TorrFile, posByte: Long): Pair<Long, Long> {
        if (c.pieceLen <= 0 || f.length <= 0) return Pair(0L, 0L)
        val fileEnd = f.offset + f.length
        val first = (f.offset / c.pieceLen).toInt()
        val last = ((fileEnd - 1) / c.pieceLen).toInt()
        val p = (posByte / c.pieceLen).toInt().coerceIn(first, last)
        var ahead = 0L
        if (p in c.done) {
            var q = p
            while (q < last && (q + 1) in c.done) q++
            ahead = (minOf((q + 1) * c.pieceLen, fileEnd) - posByte).coerceAtLeast(0L)
        }
        var q = p - 1
        var behind = 0L
        if (q >= first && q in c.done) {
            while (q > first && (q - 1) in c.done) q--
            behind = (p * c.pieceLen - maxOf(q * c.pieceLen, f.offset)).coerceAtLeast(0L)
        }
        return Pair(behind, ahead)
    }

    // ---------- pengaturan ----------

    fun settings(): JSONObject = JSONObject(request("POST", "/settings", JSONObject().put("action", "get").toString(), 5000))

    /** Server mengganti seluruh pengaturan, jadi kirim balik semua kolom yang ada (yang tidak diubah tetap utuh). */
    /**
     * Pasang mode koneksi. Hanya menulis bila nilainya beda. PENTING: TorrServer membuang semua torrent aktif
     * setiap pengaturan diubah, jadi kembalikan true bila benar-benar diubah (pemanggil harus menambah ulang torrent).
     */
    fun applyMode(mode: TorrMode): Boolean {
        val j = settings()
        if (j.optInt("ConnectionsLimit") == mode.connections && j.optInt("DownloadRateLimit") == mode.downKBs &&
            j.optInt("UploadRateLimit") == mode.upKBs) return false
        j.put("ConnectionsLimit", mode.connections).put("DownloadRateLimit", mode.downKBs).put("UploadRateLimit", mode.upKBs)
        setSettings(j)
        return true
    }

    fun setSettings(sets: JSONObject) {
        request("POST", "/settings", JSONObject().put("action", "set").put("sets", sets).toString(), 8000)
    }
}

// ======================= Pengelolaan file & proses server =======================

data class RemoteVer(val version: String, val link: String)

object TorrServer {
    private const val REL_URL = "https://releases.yourok.ru/torr/server_release.json"
    private const val GH_LATEST = "https://api.github.com/repos/YouROK/TorrServer/releases/latest"

    fun file(ctx: Context) = File(ctx.filesDir, "torrserver")
    fun isInstalled(ctx: Context) = file(ctx).exists()
    private fun ffprobe(ctx: Context) = File(ctx.filesDir, "ffprobe")
    fun hasFfprobe(ctx: Context) = ffprobe(ctx).exists()
    private fun dataDir(ctx: Context) = File(ctx.filesDir, "torrserver_data").apply { mkdirs() }

    // ---------- penyimpanan permanen (tetap ada setelah app di-uninstall) ----------

    /** Folder di penyimpanan bersama; null bila belum ada izin tulis. */
    @Suppress("DEPRECATION")
    fun store(): File? = try {
        val d = File(android.os.Environment.getExternalStorageDirectory(), "KlikTorrentEngine")
        if (!d.exists()) d.mkdirs()
        val t = File(d, ".w")
        t.writeText("1"); t.delete()
        d
    } catch (_: Exception) { null }

    private fun copyFile(from: File, to: File) {
        val tmp = File(to.parentFile, to.name + ".tmp")
        from.inputStream().use { i -> FileOutputStream(tmp).use { i.copyTo(it) } }
        if (to.exists()) to.delete()
        if (!tmp.renameTo(to)) { tmp.delete(); throw IOException("Gagal menyalin ${to.name}") }
    }

    private fun backup(f: File, name: String) {
        try { val s = store() ?: return; copyFile(f, File(s, name)) } catch (_: Exception) {}
    }

    /** Salin server / ffprobe dari penyimpanan permanen ke app bila belum ada. Mengembalikan daftar yang dipulihkan. */
    fun restore(ctx: Context): List<String> {
        val out = ArrayList<String>()
        val s = store() ?: return out
        try {
            val sv = File(s, "torrserver")
            if (!file(ctx).exists() && sv.isFile && sv.length() > 1_000_000L) {
                copyFile(sv, file(ctx)); file(ctx).setExecutable(true, false); out.add("TorrServer")
            }
            val fp = File(s, "ffprobe")
            if (!ffprobe(ctx).exists() && fp.isFile && fp.length() > 100_000L) {
                copyFile(fp, ffprobe(ctx)); ffprobe(ctx).setExecutable(true, false); out.add("ffprobe")
            }
        } catch (_: Exception) {}
        return out
    }

    /** Ringkasan isi penyimpanan permanen: (server ada?, ffprobe ada?) atau null bila tidak ada izin. */
    fun storeInfo(): Pair<Boolean, Boolean>? {
        val s = store() ?: return null
        return Pair(File(s, "torrserver").isFile, File(s, "ffprobe").isFile)
    }

    /** Hapus semua data: server, ffprobe, data server, dan salinan permanen. */
    fun clearData(ctx: Context) {
        stop(ctx)
        file(ctx).delete()
        ffprobe(ctx).delete()
        File(ctx.filesDir, "torrserver_data").deleteRecursively()
        try { store()?.deleteRecursively() } catch (_: Exception) {}
    }

    @Suppress("DEPRECATION")
    fun arch(): String {
        val abi = if (Build.VERSION.SDK_INT >= 21) Build.SUPPORTED_ABIS[0] else Build.CPU_ABI
        return when (abi) {
            "arm64-v8a" -> "arm64"
            "armeabi-v7a" -> "arm7"
            "x86_64" -> "amd64"
            "x86" -> "386"
            else -> ""
        }
    }

    // ---------- jaringan ----------

    private fun openFollow(url: String): HttpURLConnection {
        var cur = url
        var hops = 0
        while (true) {
            val c = URL(cur).openConnection() as HttpURLConnection
            c.connectTimeout = 20000
            c.readTimeout = 30000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "KataKlik")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc == null || ++hops > 6) throw IOException("Pengalihan tidak valid")
                cur = URL(URL(cur), loc).toString()
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            return c
        }
    }

    private fun httpText(url: String): String {
        val c = openFollow(url)
        try { return c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
    }

    private fun downloadTo(url: String, dest: File, onProgress: (Int) -> Unit) {
        val c = openFollow(url)
        try {
            val total = c.contentLengthLong
            c.inputStream.use { ins ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                        }
                    }
                    out.flush()
                }
            }
        } finally { c.disconnect() }
    }

    /** Versi terbaru di internet (sumber utama seperti aplikasi TorrServe, cadangan GitHub). Blok: panggil dari thread latar. */
    fun checkRemote(): RemoteVer? {
        val arch = arch()
        if (arch.isEmpty()) return null
        try {
            val j = JSONObject(httpText(REL_URL))
            val v = j.optString("version")
            val link = j.optJSONObject("links")?.optString("android-$arch") ?: ""
            if (v.isNotEmpty() && link.isNotEmpty()) return RemoteVer(v, link)
        } catch (_: Exception) {}
        try {
            val j = JSONObject(httpText(GH_LATEST))
            val tag = j.optString("tag_name")
            val assets = j.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").equals("TorrServer-android-$arch", true)) {
                        val u = a.optString("browser_download_url")
                        if (tag.isNotEmpty() && u.isNotEmpty()) return RemoteVer(tag, u)
                    }
                }
            }
            if (tag.isNotEmpty()) return RemoteVer(tag, "https://github.com/YouROK/TorrServer/releases/download/$tag/TorrServer-android-$arch")
        } catch (_: Exception) {}
        return null
    }

    // ---------- pasang / hapus ----------

    fun install(ctx: Context, rv: RemoteVer, onProgress: (Int) -> Unit) {
        stop(ctx)
        val tmp = File(ctx.filesDir, "torrserver_update")
        try {
            downloadTo(rv.link, tmp, onProgress)
            if (tmp.length() < 1_000_000L) throw IOException("File server tidak lengkap")
            val dest = file(ctx)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) throw IOException("Gagal menulis file server")
            if (!dest.setExecutable(true, false)) {
                dest.delete()
                throw IOException("Gagal mengatur izin eksekusi")
            }
            backup(dest, "torrserver")
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun delete(ctx: Context) {
        stop(ctx)
        file(ctx).delete()
        try { store()?.let { File(it, "torrserver").delete() } } catch (_: Exception) {}
    }

    fun installFfprobe(ctx: Context, onProgress: (Int) -> Unit) {
        val base = "https://github.com/ffbinaries/ffbinaries-prebuilt/releases/download/v4.4.1/"
        val link = when (arch()) {
            "arm7" -> base + "ffprobe-4.4.1-linux-armhf-32.zip"
            "arm64" -> base + "ffprobe-4.4.1-linux-arm-64.zip"
            "386" -> base + "ffprobe-4.4.1-linux-32.zip"
            "amd64" -> base + "ffprobe-4.4.1-linux-64.zip"
            else -> throw IOException("Arsitektur tidak didukung")
        }
        val zip = File(ctx.filesDir, "ffprobe.zip")
        try {
            downloadTo(link, zip, onProgress)
            val root = ctx.filesDir.canonicalFile
            ZipFile(zip).use { z ->
                val en = z.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (e.isDirectory) continue
                    val out = File(root, e.name).canonicalFile
                    if (!out.path.startsWith(root.path + File.separator)) continue   // cegah path berbahaya
                    z.getInputStream(e).use { ins -> FileOutputStream(out).use { ins.copyTo(it) } }
                }
            }
            val f = ffprobe(ctx)
            if (!f.exists() || !f.setExecutable(true, false)) {
                f.delete()
                throw IOException("Gagal memasang FFProbe")
            }
            backup(f, "ffprobe")
        } finally {
            if (zip.exists()) zip.delete()
        }
    }

    fun deleteFfprobe(ctx: Context) {
        ffprobe(ctx).delete()
        try { store()?.let { File(it, "ffprobe").delete() } } catch (_: Exception) {}
    }

    // ---------- jalankan / hentikan ----------

    private fun sh(cmd: String) {
        try {
            val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
            try { p.outputStream.close() } catch (_: Exception) {}
            p.inputStream.use { it.readBytes() }
            p.waitFor()
        } catch (_: Exception) {}
    }

    /** Jalankan server di latar (bila belum jalan). Tidak menunggu sampai siap. */
    fun start(ctx: Context) {
        val f = file(ctx)
        if (!f.exists() || TorrApi.echo().isNotEmpty()) return
        val dir = ctx.filesDir.absolutePath
        val data = dataDir(ctx).absolutePath
        val log = File(ctx.filesDir, "torrserver.log").absolutePath
        val pid = File(ctx.filesDir, "torrserver.pid").absolutePath
        sh("export GODEBUG=madvdontneed=1; cd '$dir'; '${f.absolutePath}' -k --path '$data' --logpath '$log' >> '$log' 2>&1 & echo \$! > '$pid'")
    }

    /** Pastikan server berjalan dan menjawab. Blok sampai [timeoutSec] detik. */
    fun ensureRunning(ctx: Context, timeoutSec: Int): Boolean {
        if (TorrApi.echo().isNotEmpty()) return true
        if (!isInstalled(ctx)) restore(ctx)
        if (!isInstalled(ctx)) return false
        start(ctx)
        var n = 0
        while (n < timeoutSec * 2) {
            if (TorrApi.echo().isNotEmpty()) return true
            try { Thread.sleep(500) } catch (_: InterruptedException) { return false }
            n++
        }
        return false
    }

    fun stop(ctx: Context) {
        if (TorrApi.echo().isNotEmpty()) {
            TorrApi.shutdown()
            try { Thread.sleep(300) } catch (_: InterruptedException) {}
        }
        val pidFile = File(ctx.filesDir, "torrserver.pid")
        val pid = try { pidFile.readText().trim() } catch (_: Exception) { "" }
        if (Regex("^[0-9]+$").matches(pid)) sh("kill -9 $pid")
        sh("killall -9 torrserver")
        pidFile.delete()
    }
}

// ======================= Penanda bagian yang sudah ditonton =======================

object Ranges {
    private const val GAP = 1500L

    fun parse(s: String?): List<LongArray> {
        val out = ArrayList<LongArray>()
        if (s.isNullOrEmpty()) return out
        try {
            val a = JSONArray(s)
            for (i in 0 until a.length()) {
                val r = a.getJSONArray(i)
                out.add(longArrayOf(r.getLong(0), r.getLong(1)))
            }
        } catch (_: Exception) {}
        return out
    }

    fun encode(list: List<LongArray>): String {
        val a = JSONArray()
        for (r in list) a.put(JSONArray().put(r[0]).put(r[1]))
        return a.toString()
    }

    /** Tambah rentang [a, b] dan gabungkan dengan rentang yang bersentuhan. Mengembalikan daftar baru. */
    fun add(list: List<LongArray>, a0: Long, b0: Long): List<LongArray> {
        var a = minOf(a0, b0)
        var b = maxOf(a0, b0)
        val out = ArrayList<LongArray>()
        for (r in list) {
            if (r[0] <= b + GAP && r[1] >= a - GAP) {
                a = minOf(a, r[0]); b = maxOf(b, r[1])
            } else out.add(r)
        }
        out.add(longArrayOf(a, b))
        out.sortBy { it[0] }
        return out
    }
}
