package com.stremio.v3

import android.os.Handler
import android.os.Looper
import com.gidic.app.DlPrefs
import com.gidic.app.DownloadCenter
import com.gidic.app.DownloadService
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Menyambungkan halaman Unduhan (UI) ke Download Manager engine.
 *
 * Aturan: Download Manager memproses maksimal 2 unduhan. Selama engine punya slot kosong, item PALING ATAS
 * di daftar Antrean UI diambil dan dihapus dari daftar, lalu diproses engine. Satu selesai / dihapus / dibatalkan ->
 * slot kosong terisi item di bawahnya (naik satu per satu), begitu terus sampai antrean UI kosong.
 * Item baru masuk di paling bawah antrean, jadi yang lebih dulu masuk diproses lebih dulu.
 */
class DownloadFeeder(private val act: MainActivity) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var pending = false
    private var running = false
    private var serviceAsked = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { step() } catch (_: Throwable) { pending = false }
            main.postDelayed(this, 3000)
        }
    }

    fun start() { if (running) return; running = true; main.postDelayed(tick, 4000) }
    fun stop() { running = false; main.removeCallbacks(tick); DownloadCenter.keepAlive = false }

    /** Sinkronkan "antrean UI masih menunggu" ke service latar: selama ada, proses tetap hidup (bila Run in background aktif). */
    private fun syncKeepAlive(waiting: Boolean) {
        val on = waiting && DlPrefs.background(act.applicationContext)
        DownloadCenter.keepAlive = on
        if (on && !serviceAsked) { serviceAsked = true; DownloadService.start(act.applicationContext) }
        if (!on) serviceAsked = false
    }

    private fun step() {
        if (pending) return
        if (DownloadCenter.busyCount() >= DownloadCenter.MAX_ACTIVE) {
            // Slot penuh: tetap catat apakah antrean UI masih berisi (untuk keep-alive).
            act.jsResult(COUNT_JS) { raw -> syncKeepAlive((raw?.trim('"')?.toIntOrNull() ?: 0) > 0) }
            return
        }
        pending = true
        // 1) Intip item paling atas (belum dihapus dari antrean).
        act.jsResult(PEEK_JS) { raw ->
            val text = try { JSONTokener(raw ?: "null").nextValue() as? String } catch (_: Throwable) { null }
            if (text.isNullOrEmpty()) { pending = false; syncKeepAlive(false); return@jsResult }
            try {
                val o = JSONObject(text)
                val uiId = o.optString("id").ifBlank { null }
                val magnet = o.optString("magnet")
                val firstLine = o.optString("description").lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }
                val name = firstLine ?: o.optString("title").ifBlank { "Torrent" }
                val idx = if (o.has("fileIdx") && !o.isNull("fileIdx")) o.optInt("fileIdx", -1).takeIf { it >= 0 } else null
                val keys = HashSet<String>()
                if (uiId != null) keys.add(uiId.lowercase())
                hashOf(magnet)?.let { keys.add(it) }
                if (firstLine != null) keys.add("n:$firstLine")
                // 2) Tandai "sedang diperiksa" dulu, baru hapus dari antrean UI: sorotan hijau tidak berkedip dan tidak bisa dimasukkan dobel.
                DownloadCenter.markPending(keys)
                act.jsResult(removeJs(uiId ?: "")) {
                    syncKeepAlive(true)
                    // Penanda dilepas oleh enqueueFromUi begitu item sudah masuk daftar engine (atau gagal).
                    DownloadCenter.enqueueFromUi(act, magnet, name, idx, uiId?.lowercase(), keys) {
                        pending = false
                        main.post { if (running) try { step() } catch (_: Throwable) { pending = false } }
                    }
                }
            } catch (_: Throwable) { pending = false }
        }
    }

    companion object {
        private val HASH = Regex("xt=urn:btih:([^&]+)", RegexOption.IGNORE_CASE)
        fun hashOf(magnet: String): String? = HASH.find(magnet)?.groupValues?.get(1)?.lowercase()

        // Item PALING ATAS dari daftar Unduhan (localStorage 'v3Unduhan'), tanpa menghapusnya.
        private const val PEEK_JS = "(function(){try{var a=JSON.parse(localStorage.getItem('v3Unduhan')||'[]');" +
            "if(!Array.isArray(a)||!a.length)return '';return JSON.stringify(a[0]);}catch(e){return ''}})()"

        private const val COUNT_JS = "(function(){try{var a=JSON.parse(localStorage.getItem('v3Unduhan')||'[]');return String(Array.isArray(a)?a.length:0);}catch(e){return '0'}})()"

        // Hapus item itu dari antrean UI lalu beri tahu UI agar daftar diperbarui.
        private fun removeJs(id: String): String {
            val q = JSONObject.quote(id)
            return "(function(){try{var k='v3Unduhan',a=JSON.parse(localStorage.getItem(k)||'[]'),id=$q;" +
                "a=a.filter(function(x){return String(x.id).toLowerCase()!==id.toLowerCase()});" +
                "localStorage.setItem(k,JSON.stringify(a));window.dispatchEvent(new Event('v3unduhan'));return 'ok';}catch(e){return ''}})()"
        }
    }
}
