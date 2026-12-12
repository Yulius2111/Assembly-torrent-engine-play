package com.stremio.v3

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.URLEncoder

/** Objek JS `StremioNative` di WebView. Dipakai oleh NativeVideo (stremio-web) untuk memutar lewat engine KataKlik. */
class NativeBridge(activity: Activity) {
    private val ref = WeakReference(activity)

    @JavascriptInterface
    fun version(): String = "stremio-v1"

    /**
     * req: {url?, infoHash?, fileIdx?, trackers[], title, startMs, season?, episode?, filename?, mustInclude[]}
     * Semua klik torrent (daftar stream addon maupun hasil parsing Ext.to) berakhir di sini, lalu diputar oleh engine KataKlik
     * (TorrServer + LibVLC). Untuk Ext.to, UI sudah mem-parsing magnet dan memilih file; yang dikirim ke sini adalah infoHash + fileIdx hasil parsing.
     */
    @JavascriptInterface
    fun play(json: String) {
        val act = ref.get()
        if (act == null) { PlayerBridge.error("Aplikasi tidak aktif."); return }
        try {
            val j = JSONObject(json)
            val title = j.optString("title", "Video")
            val start = j.optLong("startMs", 0L)
            val hash = j.optString("infoHash", "").trim()
            val url = j.optString("url", "").trim()
            val i = Intent(act, com.gidic.app.MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            i.putExtra("from_ui", true).putExtra("title", title)
            if (start > 0) i.putExtra("position", start.toInt())
            if (hash.isNotEmpty()) {
                val sb = StringBuilder("magnet:?xt=urn:btih:").append(hash)
                j.optJSONArray("trackers")?.let { a ->
                    for (k in 0 until a.length()) {
                        val t = a.optString(k).removePrefix("tracker:")
                        if (t.startsWith("udp") || t.startsWith("http") || t.startsWith("wss")) sb.append("&tr=").append(URLEncoder.encode(t, "UTF-8"))
                    }
                }
                sb.append("&dn=").append(URLEncoder.encode(title, "UTF-8"))
                i.data = Uri.parse(sb.toString())
                // Petunjuk file untuk engine: indeks file (0-based), nama file, season/episode, kata wajib.
                if (j.has("fileIdx") && !j.isNull("fileIdx")) i.putExtra("hint_fileIdx", j.optInt("fileIdx"))
                j.optString("filename", "").takeIf { it.isNotEmpty() }?.let { i.putExtra("hint_filename", it) }
                if (j.has("season") && !j.isNull("season")) i.putExtra("hint_season", j.optInt("season"))
                if (j.has("episode") && !j.isNull("episode")) i.putExtra("hint_episode", j.optInt("episode"))
                j.optJSONArray("mustInclude")?.let { a ->
                    val must = Array(a.length()) { k -> a.optString(k) }
                    if (must.isNotEmpty()) i.putExtra("hint_must", must)
                }
            } else if (url.isNotEmpty()) {
                i.setDataAndType(Uri.parse(url), "video/*")
            } else {
                PlayerBridge.error("Stream tidak punya URL.")
                return
            }
            act.runOnUiThread {
                try { act.startActivity(i) } catch (t: Throwable) { PlayerBridge.error("Gagal membuka engine: ${t.message}") }
            }
        } catch (t: Throwable) {
            PlayerBridge.error("Gagal memutar: ${t.message}")
        }
    }

    /** Buka layar engine (menu titik tiga KataKlik yang dipindah ke Settings): downloads | server | settings | vocab. */
    @JavascriptInterface
    fun openEngine(screen: String) {
        val act = ref.get() ?: return
        act.runOnUiThread {
            try { act.startActivity(Intent(act, com.gidic.app.MainActivity::class.java).putExtra("screen", screen)) } catch (_: Throwable) {}
        }
    }

    /** Batalkan persiapan yang sedang berjalan (mis. pengguna kembali sebelum buffer siap). */
    @JavascriptInterface
    fun stop() {
        PlayerBridge.generation++
    }

    @JavascriptInterface
    fun extSearch(q: String) { (ref.get() as? MainActivity)?.ext?.search(q) }

    @JavascriptInterface
    fun extPick(i: Int) { (ref.get() as? MainActivity)?.ext?.pick(i) }

    @JavascriptInterface
    fun extFiles(m: String) { (ref.get() as? MainActivity)?.ext?.files(m) }

    @JavascriptInterface
    fun extWeb(on: Boolean) { (ref.get() as? MainActivity)?.ext?.show(on) }

    // ---- Tab Offline (eksperimen, terisolasi) ----
    @JavascriptInterface
    fun offlineAccess(): Boolean = try { ref.get()?.let { OfflineScan.hasAccess(it) } ?: false } catch (_: Throwable) { false }

    @JavascriptInterface
    fun offlineRequest() {
        val a = ref.get() ?: return
        a.runOnUiThread { try { OfflineScan.request(a) } catch (_: Throwable) {} }
    }

    /** Pindai inkremental (durasi hanya dihitung untuk file baru). Hasil dikirim sebagai event 'offlinescan' {files:[...]} atau {error}. */
    @JavascriptInterface
    fun offlineScan() {
        val act = ref.get() as? MainActivity ?: return
        Thread {
            val detail = try {
                JSONObject().put("files", OfflineScan.scan(act.applicationContext))
            } catch (t: Throwable) {
                JSONObject().put("files", JSONArray()).put("error", t.message ?: "gagal memindai")
            }
            act.js("window.dispatchEvent(new CustomEvent('offlinescan',{detail:$detail}))")
        }.start()
    }

    /** Daftar folder pindai (JSON): [{path, builtin, exists}] - bawaan + tambahan pengguna. */
    @JavascriptInterface
    fun offlineFolders(): String = try {
        ref.get()?.let { OfflineScan.foldersJson(it.applicationContext).toString() } ?: "[]"
    } catch (_: Throwable) { "[]" }

    /** Tombol Add: buka pemilih folder. Hasilnya dikirim sebagai event 'offlinefolders' {added|error}. */
    @JavascriptInterface
    fun offlineAddFolder() {
        val act = ref.get() as? MainActivity ?: return
        act.runOnUiThread { try { act.pickFolder() } catch (_: Throwable) {} }
    }

    @JavascriptInterface
    fun offlineRemoveFolder(path: String) {
        val act = ref.get() ?: return
        try { OfflineScan.removeCustomFolder(act.applicationContext, path) } catch (_: Throwable) {}
    }

    // ---- Download Manager (daftar progres di halaman Unduhan UI) ----
    /** JSON: [{id,name,state,label,total,downloaded,speed,eta,error}], terbaru di atas. */
    @JavascriptInterface
    fun dlList(): String = try {
        val a = JSONArray()
        for (d in com.gidic.app.DownloadCenter.items.toList()) {
            a.put(JSONObject().put("id", d.id.toString()).put("name", d.name).put("state", d.state.name).put("label", d.state.label)
                .put("total", d.total).put("downloaded", d.downloaded).put("speed", d.speed).put("eta", d.etaSec).put("error", d.error))
        }
        a.toString()
    } catch (_: Throwable) { "[]" }

    private fun dl(id: String, f: (android.content.Context, com.gidic.app.DlItem) -> Unit) {
        val act = ref.get() ?: return
        act.runOnUiThread {
            try { com.gidic.app.DownloadCenter.items.firstOrNull { it.id.toString() == id }?.let { f(act.applicationContext, it) } } catch (_: Throwable) {}
        }
    }

    @JavascriptInterface
    fun dlPause(id: String) = dl(id) { c, d -> com.gidic.app.DownloadCenter.pause(c, d) }

    @JavascriptInterface
    fun dlResume(id: String) = dl(id) { c, d -> com.gidic.app.DownloadCenter.resume(c, d) }

    /** Hapus dari daftar sekaligus menghapus file aslinya. */
    @JavascriptInterface
    fun dlDelete(id: String) = dl(id) { c, d -> com.gidic.app.DownloadCenter.delete(c, d) }

    @JavascriptInterface
    fun exitApp() {
        ref.get()?.runOnUiThread { ref.get()?.finishAndRemoveTask() }
    }
}
