package com.stremio.v3

import android.os.Handler
import android.os.Looper
import com.gidic.app.DownloadCenter
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Menyambungkan tab Library > Unduhan (UI) ke Download Manager engine.
 *
 * Aturan: Download Manager memproses maksimal 2 unduhan. Selama engine punya slot kosong, item PALING BAWAH
 * (tertua) di daftar Unduhan UI diambil dan dihapus dari daftar, lalu diproses engine. Satu selesai -> ambil satu lagi
 * dari UI -> hapus dari UI -> proses, begitu terus sampai daftar UI kosong.
 */
class DownloadFeeder(private val act: MainActivity) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var pending = false
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { step() } catch (_: Throwable) { pending = false }
            main.postDelayed(this, 3000)
        }
    }

    fun start() { if (running) return; running = true; main.postDelayed(tick, 4000) }
    fun stop() { running = false; main.removeCallbacks(tick) }

    private fun step() {
        if (pending) return
        if (DownloadCenter.busyCount() >= DownloadCenter.MAX_ACTIVE) return
        pending = true
        act.jsResult(TAKE_JS) { raw ->
            val text = try { JSONTokener(raw ?: "null").nextValue() as? String } catch (_: Throwable) { null }
            if (text.isNullOrEmpty()) { pending = false; return@jsResult }
            try {
                val o = JSONObject(text)
                val magnet = o.optString("magnet")
                val name = o.optString("description").lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: o.optString("title").ifBlank { "Torrent" }
                val idx = if (o.has("fileIdx") && !o.isNull("fileIdx")) o.optInt("fileIdx", -1).takeIf { it >= 0 } else null
                DownloadCenter.enqueueFromUi(act, magnet, name, idx) {
                    pending = false
                    main.post { if (running) try { step() } catch (_: Throwable) { pending = false } }
                }
            } catch (_: Throwable) { pending = false }
        }
    }

    companion object {
        // Ambil item paling bawah dari daftar Unduhan (localStorage 'v3Unduhan'), hapus, lalu beri tahu UI agar daftar diperbarui.
        private const val TAKE_JS = "(function(){try{var k='v3Unduhan',a=JSON.parse(localStorage.getItem(k)||'[]');" +
            "if(!Array.isArray(a)||!a.length)return '';var it=a.pop();localStorage.setItem(k,JSON.stringify(a));" +
            "window.dispatchEvent(new Event('v3unduhan'));return JSON.stringify(it);}catch(e){return ''}})()"
    }
}
