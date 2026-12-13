package com.gidic.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean

enum class DlState(val label: String) { QUEUED("Queued"), DOWNLOADING("Downloading"), PAUSED("Paused"), COMPLETED("Completed"), CANCELED("Canceled"), FAILED("Failed") }

class DlItem(
    val id: Long, val url: String, val name: String, val total: Long, val dest: File, val torrHash: String? = null,
    /** Id item dari antrean UI (hash atau hash:fileIdx) dan semua kunci penanda (hash, id, "n:nama") untuk sorotan hijau di UI. */
    val uiId: String? = null, val keys: Set<String> = emptySet()
) {
    var state by mutableStateOf(DlState.QUEUED)
    var downloaded by mutableStateOf(0L)
    var speed by mutableStateOf(0.0)          // byte per detik
    var error by mutableStateOf("")
    val cancelFlag = AtomicBoolean(false)
    val pauseFlag = AtomicBoolean(false)
    val percent: Int get() = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
    val etaSec: Long get() = if (state == DlState.DOWNLOADING && speed > 1.0 && total > 0) ((total - downloaded) / speed).toLong() else -1L
}

fun fmtMB(b: Long): String = "%.1f".format(b / 1048576.0)

/** Kecepatan dalam byte: KB/s di bawah 1 MB/s, selain itu MB/s. */
fun fmtRate(bytesPerSec: Double): String =
    if (bytesPerSec >= 1048576.0) "%.1f MB/s".format(bytesPerSec / 1048576.0) else "%.0f KB/s".format(bytesPerSec / 1024.0)

fun fmtEta(sec: Long): String = when {
    sec < 0 -> "--"
    sec < 60 -> "${sec}s"
    sec < 3600 -> "${sec / 60}m ${sec % 60}s"
    else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
}

/** Pengaturan Download Manager: folder tujuan, jalan di latar belakang. */
object DlPrefs {
    private const val P = "dl_settings"
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences(P, Context.MODE_PRIVATE)

    /** Folder pilihan pengguna; null = pakai bawaan (Download/KlikTorrentEngine). */
    fun dir(ctx: Context): String? = p(ctx).getString("dir", null)?.takeIf { it.isNotBlank() }
    fun setDir(ctx: Context, path: String?) { p(ctx).edit().apply { if (path.isNullOrBlank()) remove("dir") else putString("dir", path) }.apply() }

    /** Jalankan unduhan di latar belakang (service latar depan + wake lock). Bawaan: nyala. */
    fun background(ctx: Context): Boolean = p(ctx).getBoolean("bg", true)
    fun setBackground(ctx: Context, on: Boolean) { p(ctx).edit().putBoolean("bg", on).apply() }
}

object DownloadCenter {
    const val MAX_ITEMS = 10
    const val MAX_ACTIVE = 2

    /**
     * Urutan antrian: item baru masuk di BAWAH, yang paling ATAS diproses lebih dulu. Selesai / dihapus / dibatalkan =
     * slot kosong terisi item di bawahnya (naik satu per satu sampai habis). Diubah hanya dari thread utama.
     */
    val items = mutableStateListOf<DlItem>()

    /** Kunci item UI yang sedang diperiksa engine (sudah diambil dari antrean UI, belum jadi item). Supaya sorotan tidak hilang di antaranya. */
    private val pendingKeys = HashMap<String, Int>()

    /** true selama antrean UI masih berisi item menunggu: service latar tetap hidup walau belum ada unduhan aktif. */
    @Volatile var keepAlive = false

    private fun live(d: DlItem) = d.state == DlState.QUEUED || d.state == DlState.DOWNLOADING || d.state == DlState.PAUSED

    /** Semua kunci penanda untuk item yang masih di antrian / diunduh / dijeda (+ yang sedang diperiksa). Dibaca UI untuk sorotan hijau. */
    fun liveKeys(): Set<String> {
        val out = HashSet<String>()
        synchronized(pendingKeys) { out.addAll(pendingKeys.keys) }
        for (d in items.toList()) if (live(d)) out.addAll(d.keys)
        return out
    }

    /** Dipanggil penyuap antrean SEBELUM item dihapus dari antrean UI; dilepas lagi oleh [enqueueFromUi]. Dihitung per kunci (bisa dipakai dua item sekaligus). */
    fun markPending(keys: Collection<String>) { synchronized(pendingKeys) { for (k in keys) pendingKeys[k] = (pendingKeys[k] ?: 0) + 1 } }
    fun unmarkPending(keys: Collection<String>) {
        synchronized(pendingKeys) { for (k in keys) { val n = (pendingKeys[k] ?: 0) - 1; if (n <= 0) pendingKeys.remove(k) else pendingKeys[k] = n } }
    }
    private val main = Handler(Looper.getMainLooper())
    private var nextId = 1L
    private const val UA = "Mozilla/5.0 (Linux; Android) KlikTorrentEngine/6.2"

    class Meta(val total: Long, val name: String, val finalUrl: String)

    private fun open(url: String, method: String, range: String?, readMs: Int = 20000): HttpURLConnection {
        var u = url
        for (i in 0 until 6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = readMs
            c.instanceFollowRedirects = false
            c.requestMethod = method
            c.setRequestProperty("User-Agent", UA)
            if (range != null) c.setRequestProperty("Range", range)
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw Exception("Redirect tanpa tujuan")
                u = URL(URL(u), loc).toString()
                continue
            }
            return c
        }
        throw Exception("Terlalu banyak redirect")
    }

    private fun nameFrom(c: HttpURLConnection, url: String): String {
        val cd = c.getHeaderField("Content-Disposition") ?: ""
        Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(cd)?.let {
            val n = try { URLDecoder.decode(it.groupValues[1], "UTF-8") } catch (_: Exception) { it.groupValues[1] }
            if (n.isNotBlank()) return clean(n)
        }
        val p = try { URL(c.url.toString()).path } catch (_: Exception) { URL(url).path }
        val n = try { URLDecoder.decode(p.substringAfterLast('/'), "UTF-8") } catch (_: Exception) { p.substringAfterLast('/') }
        return clean(n.ifBlank { "download-${System.currentTimeMillis()}" })
    }

    private fun clean(n: String) = n.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120).ifEmpty { "download" }

    /** Cek URL: format benar, HEAD 200 OK (cadangan: GET Range 0-0), ambil ukuran total. Panggil dari thread latar. */
    fun check(url: String): Meta {
        val u = url.trim()
        val parsed = try { URL(u) } catch (_: Exception) { throw Exception("Format URL tidak valid.") }
        if (parsed.protocol != "http" && parsed.protocol != "https") throw Exception("URL harus diawali http:// atau https://")
        var c = try { open(u, "HEAD", null) } catch (e: Exception) { throw Exception("Tidak bisa terhubung: ${e.message ?: "kesalahan jaringan"}") }
        try {
            var total = c.contentLengthLong
            var code = c.responseCode
            if (code != 200) {
                // Beberapa server menolak HEAD: coba GET 1 byte.
                c.disconnect()
                c = open(u, "GET", "bytes=0-0")
                code = c.responseCode
                if (code != 200 && code != 206) throw Exception("Server membalas HTTP $code (file tidak bisa diunduh).")
                val cr = c.getHeaderField("Content-Range") ?: ""
                total = cr.substringAfterLast('/').toLongOrNull() ?: c.contentLengthLong
            }
            if (total <= 0) throw Exception("Ukuran file tidak diketahui oleh server.")
            return Meta(total, nameFrom(c, u), c.url.toString())
        } finally { c.disconnect() }
    }

    /** Folder bawaan: Download/KlikTorrentEngine (cadangan: folder data app). */
    fun defaultDir(ctx: Context): File {
        try {
            @Suppress("DEPRECATION")
            val d = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "KlikTorrentEngine")
            d.mkdirs()
            val t = File(d, ".w"); t.writeText("1"); t.delete()
            return d
        } catch (_: Exception) {}
        return (ctx.getExternalFilesDir(null) ?: ctx.filesDir).also { it.mkdirs() }
    }

    /** Folder tujuan unduhan: pilihan pengguna (Pengaturan > Download Manager) bila bisa ditulis, kalau tidak folder bawaan. */
    fun destDir(ctx: Context): File {
        DlPrefs.dir(ctx)?.let { p ->
            try {
                val d = File(p)
                d.mkdirs()
                val t = File(d, ".w"); t.writeText("1"); t.delete()
                return d
            } catch (_: Exception) {}
        }
        return defaultDir(ctx)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists() && items.none { it.dest == f }) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (true) {
            f = File(dir, "$base ($i)$ext")
            if (!f.exists() && items.none { it.dest == f }) return f
            i++
        }
    }

    fun isTorrentInput(s: String): Boolean {
        val t = s.trim()
        if (t.startsWith("magnet:", true)) return true
        if (Regex("^[0-9a-fA-F]{40}$").matches(t) || Regex("^[A-Za-z2-7]{32}$").matches(t)) return true
        return try { URL(t).path.endsWith(".torrent", true) } catch (_: Exception) { false }
    }

    /** Tahan torrent di server selama masih ada unduhan yang memakainya. */
    fun holds(hash: String): Boolean = items.any {
        it.torrHash.equals(hash, true) && (it.state == DlState.QUEUED || it.state == DlState.DOWNLOADING || it.state == DlState.PAUSED)
    }

    /** Tambahkan magnet ke TorrServer lalu ambil daftar file. Panggil dari thread latar. */
    fun checkMagnet(ctx: Context, raw: String): TorrInfo {
        val link = TorrApi.normalizeLink(raw) ?: throw Exception("Link magnet / torrent tidak valid.")
        if (!TorrServer.isInstalled(ctx)) throw Exception("TorrServer belum terpasang. Pasang lewat menu titik tiga > TorrServer.")
        if (!TorrServer.ensureRunning(ctx, 25)) throw Exception("TorrServer tidak bisa dijalankan.")
        val added = try { TorrApi.add(link) } catch (e: Exception) { throw Exception("Gagal menambahkan torrent: ${e.message ?: "tidak ada respons"}") }
        val info = if (added.files.isNotEmpty()) added else TorrApi.waitFiles(added.hash) { true }
        if (info == null || info.files.isEmpty()) {
            TorrApi.dropNow(added.hash)
            throw Exception("Info torrent tidak didapat (tidak ada peer?). Coba lagi.")
        }
        return info
    }

    /** Tambah file-file torrent (hasil checkMagnet) ke antrian. Mengembalikan pesan error bila ada file yang tidak muat. Thread utama. */
    fun addTorrentFiles(ctx: Context, info: TorrInfo, files: List<TorrFile>): String? {
        var added = 0
        var dup = 0
        for (f in files) {
            val u = TorrApi.streamUrl(info.hash, f)
            if (items.any { live(it) && it.url == u }) { dup++; continue }   // sudah ada di antrian: tolak, jangan dobel
            if (items.size >= MAX_ITEMS) break
            val dest = uniqueFile(destDir(ctx), clean(f.name))
            items.add(DlItem(nextId++, u, f.name, f.length, dest, info.hash))
            added++
        }
        if (added == 0) {
            if (!holds(info.hash)) TorrApi.dropAsync(info.hash)
            return if (dup > 0) "Sudah ada di antrian." else "Antrian penuh (maksimal $MAX_ITEMS). Hapus salah satu dulu."
        }
        pump(ctx.applicationContext)
        return if (added + dup < files.size) "Hanya $added dari ${files.size} file yang muat di antrian." else null
    }

    private fun releaseTorrent(it: DlItem) {
        val h = it.torrHash ?: return
        if (!holds(h)) TorrApi.dropAsync(h)
    }

    /** Tambah ke atas antrian. Thread utama. */
    fun add(ctx: Context, url: String, meta: Meta): String? {
        if (items.any { live(it) && it.url == url.trim() }) return "Sudah ada di antrian."
        if (items.size >= MAX_ITEMS) return "Antrian penuh (maksimal $MAX_ITEMS). Hapus salah satu dulu."
        val it = DlItem(nextId++, url.trim(), meta.name, meta.total, uniqueFile(destDir(ctx), meta.name))
        items.add(it)
        pump(ctx.applicationContext)
        return null
    }

    fun cancel(ctx: Context, it: DlItem) {
        if (it.state == DlState.QUEUED || it.state == DlState.DOWNLOADING) {
            it.cancelFlag.set(true)
            if (it.state == DlState.QUEUED) { it.state = DlState.CANCELED; releaseTorrent(it) }
        }
        pump(ctx.applicationContext)
    }

    /** Jeda: item antre langsung PAUSED; yang sedang jalan berhenti di loop baca dan file .part dipertahankan. */
    fun pause(ctx: Context, it: DlItem) {
        when (it.state) {
            DlState.QUEUED -> it.state = DlState.PAUSED
            DlState.DOWNLOADING -> it.pauseFlag.set(true)
            else -> {}
        }
        pump(ctx.applicationContext)
    }

    /** Lanjut dari byte terakhir (Range). Juga dipakai sebagai "coba lagi" untuk item gagal. */
    fun resume(ctx: Context, it: DlItem) {
        if (it.state == DlState.DOWNLOADING && it.pauseFlag.get()) { it.pauseFlag.set(false); return }
        if (it.state == DlState.PAUSED || (it.state == DlState.FAILED && it.url.isNotEmpty())) {
            it.pauseFlag.set(false); it.cancelFlag.set(false); it.error = ""
            it.state = DlState.QUEUED
            pump(ctx.applicationContext)
        }
    }

    /** Hapus dari daftar DAN hapus file aslinya (hasil unduhan maupun sisa .part). */
    fun delete(ctx: Context, it: DlItem) {
        it.cancelFlag.set(true)
        if (it.state == DlState.QUEUED || it.state == DlState.PAUSED) it.state = DlState.CANCELED
        items.remove(it)
        val paths = ArrayList<String>()
        try { val part = File(it.dest.path + ".part"); if (part.exists()) part.delete() } catch (_: Exception) {}
        try { if (it.dest.exists() && it.dest.delete()) paths.add(it.dest.path) } catch (_: Exception) {}
        if (paths.isNotEmpty()) try { android.media.MediaScannerConnection.scanFile(ctx.applicationContext, paths.toTypedArray(), null, null) } catch (_: Exception) {}
        releaseTorrent(it)
        pump(ctx.applicationContext)
    }

    /** Jumlah unduhan yang sedang jalan atau antre (dipakai penyuap antrean UI Stremio). Thread utama. */
    fun busyCount(): Int = items.count { it.state == DlState.QUEUED || it.state == DlState.DOWNLOADING }

    /** Tambah file torrent dari antrean UI. Batas 10 item tidak menolak: item selesai terlama (paling atas) dibuang dulu. File yang sudah ada di antrian dilewati (anti dobel). Thread utama. */
    private fun addForced(app: Context, info: TorrInfo, files: List<TorrFile>, uiId: String?, keys: Set<String>) {
        val fresh = files.filter { f -> val u = TorrApi.streamUrl(info.hash, f); items.none { live(it) && it.url == u } }
        if (fresh.isEmpty()) {
            if (!holds(info.hash)) TorrApi.dropAsync(info.hash)
            return
        }
        var k = 0
        while (items.size + fresh.size > MAX_ITEMS && k < items.size) {
            val d = items[k]
            if (d.state == DlState.COMPLETED || d.state == DlState.CANCELED || d.state == DlState.FAILED) items.removeAt(k) else k++
        }
        for (f in fresh) {
            items.add(DlItem(nextId++, TorrApi.streamUrl(info.hash, f), f.name, f.length, uniqueFile(destDir(app), clean(f.name)), info.hash, uiId, keys))
        }
        pump(app)
    }

    /** Catat kegagalan supaya kelihatan di Download Manager (item UI sudah diambil dari antrean). Thread utama. */
    private fun addFailed(app: Context, name: String, msg: String) {
        val d = DlItem(nextId++, "", clean(name.ifBlank { "Torrent" }), 0L, File(destDir(app), clean(name.ifBlank { "Torrent" })))
        d.state = DlState.FAILED
        d.error = msg
        items.add(d)
        while (items.size > MAX_ITEMS) {
            val k = items.indexOfFirst { it.state == DlState.COMPLETED || it.state == DlState.CANCELED || it.state == DlState.FAILED }
            if (k < 0 || k >= items.size - 1) break
            items.removeAt(k)
        }
    }

    /**
     * Dari antrean Unduhan di UI Stremio: tambah magnet ke TorrServer, pilih file (fileIdx dari UI, kalau tidak ada = semua file video),
     * lalu masukkan ke antrian engine. Dipanggil dari thread mana pun; [onDone] dipanggil di thread utama.
     */
    fun enqueueFromUi(ctx: Context, magnet: String, name: String, fileIdx: Int?, uiId: String?, keys: Set<String>, onDone: () -> Unit) {
        val app = ctx.applicationContext
        Thread {
            try {
                val info = checkMagnet(app, magnet)
                var pick: List<TorrFile> = emptyList()
                if (fileIdx != null) pick = info.files.filter { it.id == fileIdx + 1 }   // id TorrServer = indeks libtorrent + 1
                if (pick.isEmpty()) pick = playableFiles(info.files)
                if (pick.isEmpty()) pick = info.files.maxByOrNull { it.length }?.let { listOf(it) } ?: emptyList()
                if (pick.isEmpty()) throw Exception("Torrent tidak punya file.")
                main.post { addForced(app, info, pick, uiId, keys); unmarkPending(keys); onDone() }
            } catch (e: Exception) {
                main.post { unmarkPending(keys); addFailed(app, name, e.message ?: "Gagal"); onDone() }
            }
        }.start()
    }

    fun hasWork(): Boolean = items.any { it.state == DlState.QUEUED || it.state == DlState.DOWNLOADING }

    /** Service latar depan perlu hidup: ada unduhan jalan/antre, atau antrean UI masih menunggu. */
    fun needsService(): Boolean = hasWork() || keepAlive

    /** Jalankan item antrian dari paling ATAS ke bawah, maksimal 2 aktif: slot kosong diisi item di bawahnya, naik satu per satu. Thread utama. */
    fun pump(app: Context) {
        var active = items.count { it.state == DlState.DOWNLOADING }
        var i = 0
        while (active < MAX_ACTIVE && i < items.size) {
            val it = items[i]
            if (it.state == DlState.QUEUED) {
                it.state = DlState.DOWNLOADING
                active++
                Thread { run(app, it) }.start()
            }
            i++
        }
        if (needsService()) DownloadService.start(app)
    }

    private fun run(app: Context, it: DlItem) {
        val part = File(it.dest.path + ".part")
        var conn: HttpURLConnection? = null
        try {
            var from = 0L
            if (it.downloaded > 0 && part.exists() && part.length() == it.downloaded) from = it.downloaded else it.downloaded = 0L
            conn = open(it.url, "GET", if (from > 0) "bytes=$from-" else null, if (it.torrHash != null) 180_000 else 20000)
            if (conn.responseCode != 200 && conn.responseCode != 206) throw Exception("HTTP ${conn.responseCode}")
            if (from > 0 && conn.responseCode == 200) { from = 0L; it.downloaded = 0L }   // server mengabaikan Range: mulai dari awal
            var lastT = System.currentTimeMillis()
            var lastB = it.downloaded
            var ema = 0.0
            val buf = ByteArray(64 * 1024)
            conn.inputStream.use { ins ->
                FileOutputStream(part, from > 0).use { out ->
                    while (true) {
                        if (it.cancelFlag.get() || it.pauseFlag.get()) break
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        it.downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastT >= 500) {
                            val inst = (it.downloaded - lastB) * 1000.0 / (now - lastT)
                            ema = if (ema == 0.0) inst else ema * 0.6 + inst * 0.4
                            it.speed = ema
                            lastT = now; lastB = it.downloaded
                        }
                    }
                }
            }
            if (it.cancelFlag.get()) {
                part.delete()
                it.state = DlState.CANCELED
            } else if (it.pauseFlag.get()) {
                it.state = DlState.PAUSED
            } else {
                if (it.total > 0 && it.downloaded < it.total) throw Exception("Terputus sebelum selesai")
                if (it.dest.exists()) it.dest.delete()
                if (!part.renameTo(it.dest)) throw Exception("Gagal menyimpan file")
                it.state = DlState.COMPLETED
                try {
                    android.media.MediaScannerConnection.scanFile(app, arrayOf(it.dest.path), null, null)
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            if (it.pauseFlag.get() && !it.cancelFlag.get()) {
                it.state = DlState.PAUSED   // putus karena dijeda: .part dipertahankan
            } else {
                part.delete()
                it.error = e.message ?: "Gagal"
                it.state = if (it.cancelFlag.get()) DlState.CANCELED else DlState.FAILED
            }
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
            it.speed = 0.0
            main.post { releaseTorrent(it); pump(app) }
        }
    }
}

/**
 * Service latar depan: menjaga proses tetap hidup selama ada unduhan (wake lock + wifi lock),
 * dan menampilkan progres di notifikasi (MB/s atau KB/s).
 */
class DownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!DownloadCenter.needsService() || !DlPrefs.background(this@DownloadService)) { stopSelf(); return }
            notify(build())
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            ensureChannel()
            startForeground(NOTIF_ID, build())
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kliktorrent:download").apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
                @Suppress("DEPRECATION")
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "kliktorrent:download").apply { setReferenceCounted(false); acquire() }
            } catch (_: Exception) {}
            handler.postDelayed(tick, 1000)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        try { wake?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        try { wifi?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        running = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Download", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }

    private fun notify(n: Notification) {
        try { (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, n) } catch (_: Exception) {}
    }

    private fun build(): Notification {
        val list = DownloadCenter.items.toList()
        val active = list.filter { it.state == DlState.DOWNLOADING }
        val queued = list.count { it.state == DlState.QUEUED }
        val speed = active.sumOf { it.speed }
        val total = active.sumOf { it.total }
        val done = active.sumOf { it.downloaded }
        val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val idle = active.isEmpty() && queued == 0
        val title = if (idle) "Antrian unduhan menunggu" else "Download ${active.size} aktif" + if (queued > 0) " · $queued antre" else ""
        val text = if (idle) "Menunggu giliran diproses…" else "${fmtRate(speed)} · $pct% · ${fmtMB(done)} / ${fmtMB(total)} MB"
        val lines = active.joinToString("\n") { "${it.name.take(28)}  ${it.percent}%  ${fmtRate(it.speed)}  ETA ${fmtEta(it.etaSec)}" }
        // Ketuk notifikasi = buka UI Stremio di halaman Unduhan (logo unduhan, progres), bukan layar engine KataKlik.
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, com.stremio.v3.MainActivity::class.java)
                .setAction("com.stremio.v3.OPEN_DOWNLOADS")
                .putExtra("open_downloads", true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (lines.isEmpty()) text else "$text\n$lines"))
            .setProgress(100, pct, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "dl"
        private const val NOTIF_ID = 4107

        fun start(ctx: Context) {
            if (!DlPrefs.background(ctx)) return   // "Run in background" dimatikan: tanpa service latar depan
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) } catch (_: Exception) {}
        }
    }
}
