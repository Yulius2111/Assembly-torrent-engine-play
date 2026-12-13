package com.stremio.v3

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Tuan rumah UI stremio-web (WebView). Pemutaran & unduhan torrent dialihkan ke engine KataKlik (com.gidic.app) lewat NativeBridge. */
class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var splash: TextView
    private var lastBack = 0L
    private var loaded = false
    var ext: ExtEngine? = null

    /** Jalankan JavaScript dan terima hasilnya (callback di thread utama). */
    fun jsResult(code: String, cb: (String?) -> Unit) {
        web.post { try { web.evaluateJavascript(code) { cb(it) } } catch (_: Throwable) { cb(null) } }
    }

    private var feeder: DownloadFeeder? = null

    /** Pemilih folder (tombol Add di tab Offline). Folder dipakai sebagai path biasa, jadi butuh akses semua file. */
    private val folderPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        val detail = org.json.JSONObject()
        if (uri == null) detail.put("cancelled", true)
        else {
            val path = OfflineScan.treeUriToPath(uri)
            if (path == null) detail.put("error", "Folder ini tidak bisa dibaca sebagai path.")
            else {
                OfflineScan.addCustomFolder(applicationContext, path)
                detail.put("added", path)
            }
        }
        js("window.dispatchEvent(new CustomEvent('offlinefolders',{detail:$detail}))")
    }

    /** Pemilih folder tujuan unduhan (Settings > Engine > Download Manager). Hasil dikirim sebagai event 'dlfolder'. */
    private val dlFolderPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        val detail = org.json.JSONObject()
        if (uri == null) detail.put("cancelled", true)
        else {
            val path = OfflineScan.treeUriToPath(uri)
            if (path == null) detail.put("error", "Folder ini tidak bisa dipakai sebagai tujuan unduhan.")
            else {
                com.gidic.app.DlPrefs.setDir(applicationContext, path)
                detail.put("path", path)
            }
        }
        js("window.dispatchEvent(new CustomEvent('dlfolder',{detail:$detail}))")
    }

    fun pickDownloadFolder() {
        try { dlFolderPicker.launch(null) } catch (_: Throwable) {
            js("window.dispatchEvent(new CustomEvent('dlfolder',{detail:{error:'Pemilih folder tidak tersedia.'}}))")
        }
    }

    fun pickFolder() {
        try { folderPicker.launch(null) } catch (_: Throwable) {
            js("window.dispatchEvent(new CustomEvent('offlinefolders',{detail:{error:'Pemilih folder tidak tersedia.'}}))")
        }
    }

    /** Jalankan JavaScript di WebView (aman dipanggil dari thread mana pun). */
    fun js(code: String) {
        web.post { try { web.evaluateJavascript(code, null) } catch (_: Throwable) {} }
    }

    private fun openMagnet(i: android.content.Intent?) {
        val m = i?.dataString ?: return
        if (m.startsWith("magnet:")) web.postDelayed({ web.evaluateJavascript("window.dispatchEvent(new CustomEvent('extopen',{detail:${org.json.JSONObject.quote(m)}}))", null) }, 1500)
    }

    /** Ketuk notifikasi unduhan: buka halaman Unduhan di UI (logo unduhan), bukan layar engine. */
    private fun openDownloadsPage(i: android.content.Intent?) {
        if (i?.getBooleanExtra("open_downloads", false) != true) return
        i.removeExtra("open_downloads")
        web.postDelayed({
            try {
                web.evaluateJavascript("(function(){try{if(window.__extClose)window.__extClose();}catch(e){}location.hash='#/downloads';})()", null)
            } catch (_: Throwable) {}
        }, 350)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openMagnet(intent)
        openDownloadsPage(intent)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { com.gidic.app.VlcHolder.warm(this) } catch (_: Throwable) {}   // LibVLC dihangatkan di latar sejak app dibuka
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.parseColor("#0C0B11")
        window.navigationBarColor = Color.parseColor("#0C0B11")

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0C0B11"))
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0C0B11"))
        splash = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = android.view.Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0C0B11"))
        }
        root.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.addView(splash, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setContentView(root)
        ext = ExtEngine(this, root, web)

        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.userAgentString = s.userAgentString + " StremioV3 StremioV1"
        WebView.setWebContentsDebuggingEnabled(true)

        web.addJavascriptInterface(NativeBridge(this), "StremioNative")
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                android.util.Log.d("V3Web", "${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                return true
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!loaded) { loaded = true; splash.visibility = View.GONE; openMagnet(intent); openDownloadsPage(intent) }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    splash.visibility = View.VISIBLE
                    splash.text = "Gagal memuat UI: ${error.description}\nKetuk untuk ulangi."
                    splash.setOnClickListener { startWeb() }
                }
            }
        }

        // Jembatan event dari player native -> web
        PlayerBridge.listener = PlayerBridge.Listener { json ->
            web.post { web.evaluateJavascript("window.__stremioNative&&window.__stremioNative.event($json)", null) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript(
                    "(function(){if(window.__extClose){window.__extClose();return 'ext';}var h=location.hash||'';return (h===''||h==='#/'||h==='#')?'root':'sub';})()"
                ) { r ->
                    if (r != null && r.contains("ext")) {
                    } else if (r != null && r.contains("root")) {
                        val now = System.currentTimeMillis()
                        if (now - lastBack < 2000) finishAndRemoveTask()
                        else { lastBack = now; Toast.makeText(this@MainActivity, "Tekan sekali lagi untuk keluar", Toast.LENGTH_SHORT).show() }
                    } else if (web.canGoBack()) web.goBack()
                    else { lastBack = System.currentTimeMillis(); web.loadUrl("${LocalServer.BASE}/index.html#/") }
                }
            }
        })

        startWeb()

        // Engine dipanaskan di latar supaya klik torrent langsung siap; penyuap antrean Unduhan UI -> Download Manager engine.
        Thread {
            try {
                com.gidic.app.TorrServer.restore(applicationContext)
                if (com.gidic.app.TorrServer.isInstalled(applicationContext)) com.gidic.app.TorrServer.ensureRunning(applicationContext, 25)
            } catch (_: Throwable) {}
        }.start()
        feeder = DownloadFeeder(this).also { it.start() }

        // Pustaka lokal: izin akses file TIDAK diminta di sini lagi - diminta saat tab Offline dibuka (UI web).
        // Kalau sudah diizinkan, pindai di latar supaya daftar siap.
        try { if (OfflineScan.hasAccess(this)) OfflineScan.warm(this) } catch (_: Throwable) {}
    }

    private fun startWeb() {
        splash.text = ""
        Thread {
            val ok = Core.ensure(this)
            runOnUiThread {
                if (ok) web.loadUrl("${LocalServer.BASE}/index.html#/")
                else {
                    splash.text = "Stremio v1: server lokal gagal mulai (port ${LocalServer.PORT} dipakai app lain?).\nKetuk untuk ulangi."
                    splash.setOnClickListener { startWeb() }
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        // Kembali dari layar izin: mulai pindai latar.
        try { if (OfflineScan.hasAccess(this)) OfflineScan.warm(this) } catch (_: Throwable) {}
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.show(WindowInsetsCompat.Type.systemBars())
    }

    override fun onDestroy() {
        PlayerBridge.listener = null
        feeder?.stop()
        try { web.removeJavascriptInterface("StremioNative"); web.destroy() } catch (_: Throwable) {}
        super.onDestroy()
    }
}
