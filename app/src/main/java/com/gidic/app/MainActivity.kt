@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.gidic.app

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import com.stremio.v3.PlayerBridge
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

private val WORD = Regex("[\\w’'-]+")
private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Link torrent dari app lain: magnet:, atau link http(s) ke file .torrent. Null bila bukan permintaan torrent. */
private fun torrentLinkFrom(i: Intent?): String? {
    if (i == null || i.action != Intent.ACTION_VIEW) return null
    val d = i.data ?: return null
    val sc = d.scheme?.lowercase() ?: return null
    if (sc == "magnet") return d.toString()
    if ((sc == "http" || sc == "https") &&
        (i.type == "application/x-bittorrent" || (d.path ?: "").lowercase().endsWith(".torrent"))
    ) return d.toString()
    return null
}

/** Petunjuk file dari UI Stremio: file mana di dalam torrent yang harus diputar (tanpa menampilkan daftar). */
class TorrHint(
    val fileIdx: Int?,
    val filename: String?,
    val season: Int?,
    val episode: Int?,
    val mustInclude: List<String>
)

private fun hintFrom(i: Intent?): TorrHint? {
    if (i == null || !i.getBooleanExtra("from_ui", false)) return null
    val idx = if (i.hasExtra("hint_fileIdx")) i.getIntExtra("hint_fileIdx", -1).takeIf { it >= 0 } else null
    val season = if (i.hasExtra("hint_season")) i.getIntExtra("hint_season", -1).takeIf { it >= 0 } else null
    val episode = if (i.hasExtra("hint_episode")) i.getIntExtra("hint_episode", -1).takeIf { it >= 0 } else null
    return TorrHint(
        idx,
        i.getStringExtra("hint_filename")?.takeIf { it.isNotBlank() },
        season, episode,
        i.getStringArrayExtra("hint_must")?.toList() ?: emptyList()
    )
}

private fun isMkvName(n: String): Boolean {
    val l = n.lowercase()
    return l.endsWith(".mkv") || l.endsWith(".webm")
}

/** Subtitle .srt di dalam torrent yang paling cocok untuk video ini (nama sama / kode episode sama / satu-satunya). */
private fun pickTorrSub(files: List<TorrFile>, video: TorrFile): TorrFile? {
    val subs = files.filter { it.ext == "srt" }
    if (subs.isEmpty()) return null
    val base = video.title.lowercase()
    val ep = Regex("(?i)s\\d{1,2}e\\d{1,3}").find(video.name)?.value?.lowercase()
    var cand = subs.filter { f ->
        val p = f.path.lowercase()
        p.contains(base) || (ep != null && p.contains(ep))
    }
    if (cand.isEmpty() && subs.size == 1) cand = subs
    val en = Regex("(?i)(^|[^a-z])(en|eng|english)([^a-z]|$)")
    return cand.minByOrNull { if (en.containsMatchIn(it.name)) 0 else 1 }
}

class MainActivity : ComponentActivity() {
    /** Intent baru dari app lain (mis. browser dengan link magnet) saat KataKlik sudah terbuka. */
    var newIntentState by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread { try { TorrServer.restore(applicationContext) } catch (_: Exception) {} }.start()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) { KataKlikApp(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        newIntentState = intent
    }
}

@Composable
fun KataKlikApp(activity: MainActivity) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val libVLC = remember { VlcHolder.get(ctx) }   // instance bersama, sudah dihangatkan
    val player = remember { MediaPlayer(libVLC) }
    val pfdRef = remember { arrayOfNulls<ParcelFileDescriptor>(1) }
    DisposableEffect(Unit) {
        onDispose {
            try { player.stop(); player.detachViews(); player.release(); pfdRef[0]?.close() } catch (_: Exception) {}
        }
    }

    // Semua pengaturan tersimpan permanen (lihat AppSettings).
    val s = remember { AppSettings(ctx) }
    val prefs = remember { ctx.getSharedPreferences("kataklik", android.content.Context.MODE_PRIVATE) }

    // ---------- Navigasi: Home -> Player (landscape) ----------
    var fileAccess by remember { mutableStateOf(Library.hasFileAccess(ctx)) }
    // Dibuka dari UI Stremio: layar engine tertentu (server / downloads / settings / vocab) atau permintaan putar (from_ui).
    val initScreen = remember { activity.intent?.getStringExtra("screen") }
    var showVocab by remember { mutableStateOf(initScreen == "vocab") }
    var hubMode by remember { mutableStateOf(initScreen != null) }
    var fromUi by remember { mutableStateOf(activity.intent?.getBooleanExtra("from_ui", false) == true) }
    var hint by remember { mutableStateOf(hintFrom(activity.intent)) }
    var showSettings by remember { mutableStateOf(initScreen == "settings") }
    var showServer by remember { mutableStateOf(initScreen == "server") }
    var showDownloads by remember { mutableStateOf(initScreen == "downloads") }
    var linkText by remember { mutableStateOf(prefs.getString("lastLink", "") ?: "") }
    // Dibuka dari app lain sebagai external player (Stremio / Open with)? Langsung masuk player.
    val initialExt = remember { if (torrentLinkFrom(activity.intent) != null) null else External.parse(ctx, activity.intent) }
    var externalMode by remember { mutableStateOf(initialExt != null) }
    var extSubs by remember { mutableStateOf(initialExt?.subs ?: emptyList<Uri>()) }
    var extStartMs by remember { mutableLongStateOf(initialExt?.startMs ?: 0L) }
    var current by remember { mutableStateOf<VideoItem?>(initialExt?.item) }
    var subDialog by remember { mutableStateOf(false) }
    var onlineDialog by remember { mutableStateOf(false) }
    var brightness by remember { mutableFloatStateOf(s.brightness) }
    var panelOpen by remember { mutableStateOf(false) }
    val inPlayer = current != null

    // ---------- Sesi torrent ----------
    var adding by remember { mutableStateOf(false) }
    var addInfo by remember { mutableStateOf<TorrInfo?>(null) }
    var addMsg by remember { mutableStateOf("") }
    var addHash by remember { mutableStateOf("") }
    val addGen = remember { AtomicInteger(0) }
    var needInstall by remember { mutableStateOf(false) }
    var torr by remember { mutableStateOf<TorrInfo?>(null) }
    var playlist by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    var playIdx by remember { mutableIntStateOf(-1) }
    var playlistOpen by remember { mutableStateOf(false) }
    var torrViewed by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var preloading by remember { mutableStateOf(false) }
    var preload by remember { mutableStateOf<TorrInfo?>(null) }
    var statusVisible by remember { mutableStateOf(true) }
    var cacheCfg by remember { mutableStateOf<CacheCfg?>(null) }
    var fillBehind by remember { mutableLongStateOf(0L) }
    var fillAhead by remember { mutableLongStateOf(0L) }
    // Mode koneksi (Soft / Default / Fast / Ultra Fast) + link aktif (untuk menambah ulang torrent setelah ganti mode).
    var torrMode by remember { mutableStateOf(TorrMode.of(prefs.getString("torr_mode", "default"))) }
    var torrLink by remember { mutableStateOf("") }
    var reloadTick by remember { mutableIntStateOf(0) }
    val reloadHandled = remember { intArrayOf(0) }
    val torrStart = remember { LongArray(1) }          // posisi awal video torrent yang sedang dibuka (untuk coba ulang)
    val openRetries = remember { intArrayOf(0) }
    var errTick by remember { mutableIntStateOf(0) }
    // true setelah video benar-benar main. Selama false: loading tiga titik tampil, seek bar/kontrol disembunyikan.
    var videoReady by remember { mutableStateOf(false) }
    // true setelah buffer awal cukup dan video sedang dibuka: layar loading Stremio penuh (100%) sampai video main.
    var bufDone by remember { mutableStateOf(false) }
    // Layar player (hitam + loading + info) tampil langsung begitu magnet diterima - tanpa layar Home di belakangnya.
    val showShell = inPlayer || adding || (fromUi && torr != null && playlistOpen)

    // ---------- State player ----------
    var playing by remember { mutableStateOf(false) }
    var posMs by remember { mutableLongStateOf(0L) }
    var lenMs by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var endTick by remember { mutableIntStateOf(0) }
    var watched by remember { mutableStateOf<List<LongArray>>(emptyList()) }
    val lastTrack = remember { longArrayOf(-1L) }
    var bufferEnd by remember { mutableLongStateOf(0L) }
    val history = remember { History(ctx) }

    var cues by remember { mutableStateOf<List<Cue>>(emptyList()) }
    var caption by remember { mutableStateOf("") }
    var curIdx by remember { mutableIntStateOf(-1) }
    var videoName by remember { mutableStateOf(initialExt?.item?.name ?: "") }
    var showControls by remember { mutableStateOf(false) }
    var popupOpen by remember { mutableStateOf(false) }
    var popupWord by remember { mutableStateOf("") }
    var meaning by remember { mutableStateOf("") }
    var selRange by remember { mutableStateOf<IntRange?>(null) }
    var suppressTap by remember { mutableStateOf(false) }
    var modeToast by remember { mutableStateOf("") }
    LaunchedEffect(modeToast) { if (modeToast.isNotEmpty()) { delay(1200); modeToast = "" } }
    fun setFill(v: Boolean) {
        if (s.fill != v) {
            s.fill = v
            modeToast = if (v) "Fill" else "Fit"
        }
    }
    var captionRect by remember { mutableStateOf(Rect.Zero) }
    var popupRect by remember { mutableStateOf(Rect.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var wordAnchor by remember { mutableStateOf(Offset.Zero) }
    var pendingRows by remember { mutableStateOf<List<Entry>>(emptyList()) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    val cache = remember { HashMap<String, String>() }
    val attached = remember { booleanArrayOf(false) }
    val hasPlayed = remember { booleanArrayOf(false) }
    val startedSent = remember { booleanArrayOf(false) }

    // Track audio (muncul di panel Setting bila ada 2 atau lebih)
    var audioList by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var curAudio by remember { mutableIntStateOf(-1) }
    val audioDone = remember { booleanArrayOf(false) }
    fun readAudio() {
        try {
            audioList = player.audioTracks?.filter { it.id >= 0 }?.map { it.id to it.name } ?: emptyList()
            curAudio = player.audioTrack
        } catch (_: Exception) {}
    }
    LaunchedEffect(panelOpen) { if (panelOpen) readAudio() }

    // Subtitle bawaan video (MKV/WebM): track teks yang ditemukan + track terpilih
    var embTracks by remember { mutableStateOf<List<SubTrack>>(emptyList()) }
    var embSel by remember { mutableLongStateOf(-1L) }
    var embBusy by remember { mutableStateOf(false) }
    val embGen = remember { java.util.concurrent.atomic.AtomicInteger(0) }

    // Simpan posisi nonton + bagian yang sudah ditonton per video (lanjut dari situ saat dibuka lagi).
    fun savePos() {
        val v = current ?: return
        if (!hasPlayed[0]) return
        try { prefs.edit().putString("watch:${v.path}", Ranges.encode(watched)).apply() } catch (_: Exception) {}
        try {
            val t = player.time
            val len = player.length
            if (len > 0 && t >= 0) {
                val key = "pos:${v.path}"
                if (t < 5000 || t > len * 0.95) prefs.edit().remove(key).apply()
                else prefs.edit().putLong(key, t).apply()
            }
        } catch (_: Exception) {}
    }
    fun setBrightness(v: Float) {
        val lp = activity.window.attributes
        lp.screenBrightness = v
        activity.window.attributes = lp
    }

    // Izin akses file: hanya untuk menelusuri folder saat memilih subtitle .srt
    val reqPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        fileAccess = Library.hasFileAccess(ctx)
    }

    DisposableEffect(player) {
        player.setEventListener { ev ->
            if (ev.type == MediaPlayer.Event.Playing) player.setSpuTrack(-1)   // subtitle bawaan VLC dimatikan; hanya SRT yang dipakai
            else if (ev.type == MediaPlayer.Event.EndReached) endTick++
            else if (ev.type == MediaPlayer.Event.EncounteredError) errTick++
        }
        onDispose { player.setEventListener(null) }
    }

    LaunchedEffect(Unit) {
        var lastEmit = 0L
        while (true) {
            if (!seeking) { posMs = max(0L, player.time); lenMs = max(0L, player.length) }
            playing = player.isPlaying
            if (playing) hasPlayed[0] = true
            if (playing && !videoReady && current != null && player.time > 0L) videoReady = true
            // Dibuka dari UI Stremio: kirim "started" dan posisi tiap detik supaya progres tersimpan di UI.
            if (fromUi && current != null && playing) {
                if (!startedSent[0]) { startedSent[0] = true; PlayerBridge.started() }
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastEmit > 1000L) { lastEmit = nowMs; PlayerBridge.time(posMs, lenMs, true) }
            }
            // Tandai bagian yang ditonton: hanya saat memutar maju terus-menerus.
            if (playing && !seeking && current != null) {
                val t = posMs
                val last = lastTrack[0]
                if (last >= 0 && t > last && t - last <= 2500L) watched = Ranges.add(watched, last, t)
                lastTrack[0] = t
            } else if (!playing) {
                lastTrack[0] = -1L
            }
            // Setelah video jalan: pasang lagi track audio yang terakhir dipilih untuk video ini.
            if (playing && !audioDone[0]) {
                val tr: List<Int> = try {
                    player.audioTracks?.filter { it.id >= 0 }?.map { it.id } ?: emptyList()
                } catch (_: Exception) { emptyList() }
                if (tr.isNotEmpty()) {
                    audioDone[0] = true
                    val v = current
                    val saved = if (v != null) prefs.getInt("audio:${v.path}", -1) else -1
                    if (saved >= 0 && saved in tr) player.setAudioTrack(saved)
                }
            }
            delay(200)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            if (player.isPlaying) savePos()
        }
    }

    // Buffer di seek bar + isi bar cache + status torrent (peers, speed) selama diputar.
    LaunchedEffect(current, showControls, statusVisible) {
        val v = current
        val tf = v?.torrFile
        if (v == null || tf == null || !(showControls || statusVisible)) return@LaunchedEffect
        while (true) {
            val c = withContext(Dispatchers.IO) { TorrApi.cache(v.torrHash) }
            if (c != null) {
                bufferEnd = if (lenMs > 0) TorrApi.bufferEndMs(c, tf, posMs, lenMs) else posMs
                val f = TorrApi.cacheFill(c, tf, TorrApi.posByte(tf, posMs, lenMs))
                fillBehind = f.first; fillAhead = f.second
            } else bufferEnd = posMs
            if (!preloading && statusVisible) {
                val t = withContext(Dispatchers.IO) { try { TorrApi.get(v.torrHash) } catch (_: Exception) { null } }
                if (t != null) torr = t
            }
            delay(1000)
        }
    }

    // Mesin torrent selalu hangat: nyalakan saat app dibuka, jaga tetap hidup selama app terbuka / player menyala.
    // Default cache baku 60 MB / read ahead 90% / preload 10% dipasang sekali.
    LaunchedEffect(Unit) {
        while (true) {
            withContext(Dispatchers.IO) {
                try {
                    if (TorrServer.isInstalled(ctx) && TorrApi.echo().isEmpty()) TorrServer.ensureRunning(ctx, 25)
                    if (!prefs.getBoolean("torr_defaults_v2", false) && TorrApi.echo().isNotEmpty()) {
                        val j = TorrApi.settings()
                        j.put("CacheSize", 60L * 1048576L).put("ReaderReadAHead", 90).put("PreloadCache", 10)
                        TorrApi.setSettings(j)
                        prefs.edit().putBoolean("torr_defaults_v2", true).apply()
                    }
                } catch (_: Exception) {}
            }
            delay(if (inPlayer) 6000L else 15000L)
        }
    }

    LaunchedEffect(s.fill, inPlayer) {
        delay(250)
        player.setVideoScale(if (s.fill && inPlayer) MediaPlayer.ScaleType.SURFACE_FIT_SCREEN else MediaPlayer.ScaleType.SURFACE_BEST_FIT)
    }

    // Sinkronisasi subtitle SRT dengan posisi video (dibekukan selama popup terbuka).
    LaunchedEffect(cues) {
        while (true) {
            if (cues.isNotEmpty() && !popupOpen) {
                val t = player.time / 1000.0
                val idx = cues.indexOfFirst { t >= it.start && t <= it.end }
                if (idx != curIdx) {
                    curIdx = idx
                    caption = if (idx >= 0) cues[idx].text else ""
                    selRange = null
                }
            }
            delay(80)
        }
    }

    // Player = landscape penuh tanpa system bar. Di luar player = orientasi bebas.
    LaunchedEffect(showShell) {
        val w = activity.window
        val c = WindowCompat.getInsetsController(w, w.decorView)
        if (showShell) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
            if (brightness >= 0f) setBrightness(brightness)   // kecerahan terakhir berlaku untuk video baru
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        showControls = false
    }

    // Tombol Home / pindah app / layar dikunci: video otomatis pause. Kembali ke app: cek ulang izin.
    DisposableEffect(activity) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                savePos()
                try { if (player.isPlaying) player.pause() } catch (_: Exception) {}
            } else if (event == Lifecycle.Event.ON_RESUME) {
                fileAccess = Library.hasFileAccess(ctx)
            }
        }
        activity.lifecycle.addObserver(obs)
        onDispose { activity.lifecycle.removeObserver(obs) }
    }

    fun openMedia(uri: Uri, startMs: Long, autoPlay: Boolean) {
        try {
            pfdRef[0]?.close(); pfdRef[0] = null
            val media = if (uri.isRemote()) {
                val caching = if (current?.torrFile != null) 5000 else 3000   // torrent: buffer lebih besar
                Media(libVLC, uri).also { it.addOption(":network-caching=$caching") }
            } else {
                val pfd = ctx.contentResolver.openFileDescriptor(uri, "r")!!
                pfdRef[0] = pfd
                Media(libVLC, pfd.fileDescriptor)
            }
            media.setHWDecoderEnabled(!s.softwareDecode, false)
            if (startMs > 0) media.addOption(":start-time=${startMs / 1000.0}")
            player.media = media
            media.release()
            if (autoPlay) player.play()
            curIdx = -1
        } catch (e: Exception) {
            Toast.makeText(ctx, "Video gagal dibuka.", Toast.LENGTH_LONG).show()
        }
    }

    fun playVideo(v: VideoItem) {
        try { player.stop() } catch (_: Exception) {}
        videoName = v.name
        cues = emptyList(); caption = ""; curIdx = -1; selRange = null; popupOpen = false
        hasPlayed[0] = false
        startedSent[0] = false
        audioDone[0] = false; audioList = emptyList(); curAudio = -1
        embGen.incrementAndGet(); embTracks = emptyList(); embSel = -1L; embBusy = false
        onlineDialog = false; subDialog = false
        panelOpen = false
        watched = Ranges.parse(prefs.getString("watch:${v.path}", null))
        lastTrack[0] = -1L
        bufferEnd = 0L
        posMs = 0L; lenMs = 0L
        videoReady = false
        current = v
    }

    /** Selesai dengan torrent ini: buang dari server (membersihkan cache) dan tutup daftar putar. */
    fun endTorrent() {
        val h = torr?.hash
        torr = null; playlist = emptyList(); playIdx = -1; playlistOpen = false
        torrViewed = emptySet(); preload = null; preloading = false
        if (h != null) scope.launch(Dispatchers.IO) { TorrApi.drop(h) }
    }

    fun closePlayer() {
        val endPos = try { max(0L, player.time) } catch (_: Exception) { 0L }
        val endLen = try { max(0L, player.length) } catch (_: Exception) { 0L }
        savePos()
        try { player.stop() } catch (_: Exception) {}
        popupOpen = false; selRange = null; subDialog = false; onlineDialog = false; panelOpen = false
        embGen.incrementAndGet(); embBusy = false
        setBrightness(-1f)      // di luar player ikut kecerahan sistem; nilai terakhir tetap diingat
        cues = emptyList(); caption = ""; curIdx = -1
        playing = false; posMs = 0L; lenMs = 0L
        videoReady = false
        preloading = false; preload = null
        current = null
        LoadingArt.clear()
        if (fromUi) {
            PlayerBridge.closed(endPos, endLen, false)
            fromUi = false
            if (!externalMode) { endTorrent(); activity.finish(); return }
        }
        if (externalMode) {
            // Hasil untuk app pemanggil (format MX Player + VLC), lalu kembali ke app itu (Stremio).
            activity.setResult(
                Activity.RESULT_OK,
                Intent().putExtra("position", endPos.toInt()).putExtra("duration", endLen.toInt())
                    .putExtra("extra_position", endPos).putExtra("extra_duration", endLen)
                    .putExtra("end_by", "user")
            )
            activity.finish()
        } else if (torr != null) {
            // Torrent bundle: kembali ke daftar file. Torrent satu file: selesai.
            if (playlist.size > 1) playlistOpen = true else endTorrent()
        }
    }

    /** Putar file ke-[i] dari playlist torrent. */
    fun playTorrIndex(i: Int) {
        val t = torr ?: return
        val item = playlist.getOrNull(i) ?: return
        val f = item.torrFile ?: return
        if (current != null) savePos()
        playIdx = i
        playlistOpen = false
        prefs.edit().putInt("torrLast:${t.hash}", f.id).apply()
        torrViewed = torrViewed + f.id
        scope.launch(Dispatchers.IO) { TorrApi.setViewed(t.hash, f.id) }
        if (current == item) {
            // File yang sama sedang dibuka: cukup tutup daftar.
            return
        }
        playVideo(item)
    }

    /** Indeks file untuk tombol CONTINUE: lanjutkan file terakhir yang belum selesai, atau file setelahnya. */
    fun continueIndex(): Int {
        val t = torr ?: return 0
        val lastId = prefs.getInt("torrLast:${t.hash}", -1)
        val li = playlist.indexOfFirst { it.torrFile?.id == lastId }
        if (li >= 0) {
            val partial = prefs.getLong("pos:${playlist[li].path}", 0L) > 0L
            return if (partial) li else (li + 1).coerceAtMost(playlist.size - 1)
        }
        val firstNew = playlist.indexOfFirst { val id = it.torrFile?.id ?: -1; id !in torrViewed }
        return if (firstNew >= 0) firstNew else 0
    }

    fun cancelAdd() {
        addGen.incrementAndGet()
        adding = false
        val h = addHash
        addHash = ""
        if (h.isNotEmpty()) scope.launch(Dispatchers.IO) { TorrApi.drop(h) }
        if (fromUi) { PlayerBridge.closed(0L, 0L, false); fromUi = false; activity.finish() }
    }

    /** Gagal memulai: tampilkan pesan; bila permintaan datang dari UI Stremio, laporkan ke UI lalu tutup engine. */
    fun failTorr(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        if (fromUi) { PlayerBridge.error(msg); fromUi = false; activity.finish() }
    }

    /** Pilih file sesuai petunjuk UI (indeks file, nama, season/episode). -1 bila tidak ada petunjuk / tidak ketemu. */
    fun pickByHint(items: List<VideoItem>): Int {
        val h = hint ?: return -1
        hint = null
        val files = items.map { it.torrFile!! }
        if (h.fileIdx != null) {
            val i = files.indexOfFirst { it.id == h.fileIdx + 1 }   // id TorrServer = indeks libtorrent + 1
            if (i >= 0) return i
        }
        if (h.filename != null) {
            val i = files.indexOfFirst { it.name.equals(h.filename, true) }
            if (i >= 0) return i
        }
        var cand = files.indices.toList()
        if (h.season != null && h.episode != null) {
            val rx = Regex("(?i)(s0*${h.season}[\\s._-]*e0*${h.episode}(?!\\d))|((?<!\\d)0*${h.season}x0*${h.episode}(?!\\d))")
            val m = cand.filter { rx.containsMatchIn(files[it].path) }
            if (m.isNotEmpty()) cand = m else return -1
        } else if (h.mustInclude.isEmpty()) return -1
        if (h.mustInclude.isNotEmpty()) {
            val m = cand.filter { i -> h.mustInclude.all { files[i].path.contains(it, true) } }
            if (m.isNotEmpty()) cand = m
        }
        return cand.maxByOrNull { files[it].length } ?: -1
    }

    /** Tombol Play di Home: jalankan server, tambah torrent, lalu putar (atau tampilkan daftar bila banyak file). */
    fun startTorrent(raw: String) {
        if (adding) return
        val link = TorrApi.normalizeLink(raw)
        if (link == null) {
            failTorr("Masukkan link magnet, link .torrent, atau info hash yang valid.")
            return
        }
        if (!TorrServer.isInstalled(ctx)) { needInstall = true; return }
        prefs.edit().putString("lastLink", raw.trim()).apply()
        val gen = addGen.incrementAndGet()
        adding = true; addInfo = null; addMsg = "Menjalankan server"; addHash = ""
        playlistOpen = false
        torrLink = link
        videoReady = false
        statusVisible = s.showPreload
        fillBehind = 0L; fillAhead = 0L
        scope.launch {
            fun alive() = gen == addGen.get()
            try {
                val up = withContext(Dispatchers.IO) { TorrServer.ensureRunning(ctx, 25) }
                if (!alive()) return@launch
                if (!up) {
                    adding = false
                    failTorr("TorrServer tidak bisa dijalankan. Coba pasang ulang lewat menu TorrServer.")
                    return@launch
                }
                // Pasang mode koneksi + baca pengaturan cache (untuk bar buffer) SEBELUM torrent ditambah:
                // TorrServer membuang semua torrent aktif tiap pengaturan berubah.
                val cfg0 = withContext(Dispatchers.IO) {
                    try {
                        TorrApi.applyMode(torrMode)
                        val j = TorrApi.settings()
                        CacheCfg(j.optLong("CacheSize", 60L * 1048576L), j.optInt("ReaderReadAHead", 90), j.optInt("PreloadCache", 10))
                    } catch (_: Exception) { null }
                }
                if (!alive()) return@launch
                if (cfg0 != null) cacheCfg = cfg0
                // torrent sebelumnya dibuang dulu
                torr?.let { old -> launch(Dispatchers.IO) { TorrApi.drop(old.hash) } }
                torr = null; playlist = emptyList(); playIdx = -1

                addMsg = "Menambahkan torrent"
                val h = TorrApi.hashOf(link)
                addHash = h ?: ""
                // Selama menunggu info torrent, ambil statistik peers/seeds agar terlihat hidup.
                val poll = launch(Dispatchers.IO) {
                    while (isActive && h != null) {
                        try { val t = TorrApi.get(h); if (alive()) addInfo = t } catch (_: Exception) {}
                        delay(700)
                    }
                }
                var err: String? = null
                val added = try {
                    withContext(Dispatchers.IO) { TorrApi.add(link) }
                } catch (e: Exception) {
                    err = e.message
                    null
                } finally {
                    poll.cancel()
                }
                if (!alive()) {
                    added?.let { launch(Dispatchers.IO) { TorrApi.drop(it.hash) } }
                    return@launch
                }
                if (added == null) {
                    adding = false; addHash = ""
                    failTorr("Gagal menambahkan torrent: ${err ?: "tidak ada respons"}")
                    return@launch
                }
                addHash = added.hash
                val info = if (added.files.isNotEmpty()) added
                else withContext(Dispatchers.IO) { TorrApi.waitFiles(added.hash) { alive() } }
                if (!alive()) return@launch
                if (info == null) {
                    adding = false; addHash = ""
                    launch(Dispatchers.IO) { TorrApi.drop(added.hash) }
                    failTorr("Info torrent tidak didapat. Coba lagi nanti.")
                    return@launch
                }
                val items = playableFiles(info.files).map { f ->
                    VideoItem(
                        id = f.id.toLong(),
                        uri = Uri.parse(TorrApi.streamUrl(info.hash, f)),
                        name = f.name,
                        path = "torr:${info.hash}:${f.id}",
                        durationMs = 0L,
                        torrHash = info.hash,
                        torrFile = f
                    )
                }
                if (items.isEmpty()) {
                    adding = false; addHash = ""
                    launch(Dispatchers.IO) { TorrApi.drop(info.hash) }
                    failTorr("Tidak ada file video di torrent ini.")
                    return@launch
                }
                val viewed = withContext(Dispatchers.IO) { TorrApi.viewed(info.hash) }
                if (!alive()) return@launch
                torr = info; playlist = items; playIdx = -1; torrViewed = viewed
                adding = false; addHash = ""
                val hi = pickByHint(items)
                if (hi >= 0) playTorrIndex(hi) else if (items.size == 1) playTorrIndex(0) else playlistOpen = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (alive()) {
                    adding = false; addHash = ""
                    failTorr("Gagal: ${e.message ?: "kesalahan tidak diketahui"}")
                }
            }
        }
    }

    /** Ganti mode koneksi (tombol di panel info). Disimpan permanen; langsung berlaku untuk torrent yang sedang jalan. */
    fun changeMode(m: TorrMode) {
        if (m == torrMode) return
        torrMode = m
        prefs.edit().putString("torr_mode", m.id).apply()
        modeToast = "${m.label}: ${m.desc}"
        if (current?.torrFile != null) {
            // Sedang memutar: simpan posisi, hentikan, lalu siapkan ulang (torrent ditambah ulang, preload, lanjut dari posisi tadi).
            savePos()
            hasPlayed[0] = false
            try { player.stop() } catch (_: Exception) {}
            videoReady = false
            playing = false
            reloadTick++
        } else if (adding && linkText.isNotBlank()) {
            // Masih menunggu info torrent: mulai ulang penambahan dengan mode baru.
            addGen.incrementAndGet()
            val h = addHash
            addHash = ""
            if (h.isNotEmpty()) scope.launch(Dispatchers.IO) { TorrApi.drop(h) }
            adding = false
            startTorrent(linkText)
        }
    }

    // Daftar file torrent terbuka: segarkan statistik (peers, seeds, speed) tiap detik.
    LaunchedEffect(playlistOpen, torr?.hash) {
        val h = torr?.hash ?: return@LaunchedEffect
        while (playlistOpen) {
            val t = withContext(Dispatchers.IO) { try { TorrApi.get(h) } catch (_: Exception) { null } }
            if (t != null && playlistOpen) torr = t
            delay(1000)
        }
    }

    // Akhir video: lanjut ke file berikutnya di playlist, atau kembali ke daftar bila yang terakhir.
    LaunchedEffect(endTick) {
        if (endTick == 0) return@LaunchedEffect
        savePos()
        if (torr != null && playlist.size > 1) {
            if (playIdx + 1 < playlist.size) playTorrIndex(playIdx + 1) else closePlayer()
        }
    }

    /** Pasang subtitle. path = lokasi file (diingat untuk video ini). Mengembalikan false bila tidak valid. */
    fun applySrt(txt: String, path: String?): Boolean {
        val parsed = parseSrt(txt)
        if (parsed.isEmpty()) {
            Toast.makeText(ctx, "Subtitle kosong atau formatnya tidak dikenali.", Toast.LENGTH_LONG).show()
            return false
        }
        cues = parsed; curIdx = -1; caption = ""
        if (path != null) current?.let { prefs.edit().putString("sub:${it.path}", path).apply() }
        Toast.makeText(ctx, "Subtitle dimuat: ${parsed.size} baris", Toast.LENGTH_SHORT).show()
        subDialog = false
        onlineDialog = false
        player.play()
        return true
    }

    /** Baca subtitle teks bawaan satu track secara bertahap (muncul sambil file dipindai di latar). */
    fun startEmbedded(v: VideoItem, trackNo: Long) {
        val gen = embGen.incrementAndGet()
        embSel = trackNo
        cues = emptyList(); caption = ""; curIdx = -1
        embBusy = true
        scope.launch(Dispatchers.IO) {
            try {
                val remote = v.uri.isRemote()
                val pfd0 = if (remote) null else ctx.contentResolver.openFileDescriptor(v.uri, "r")
                try {
                    val src: RandomSource = if (remote) HttpSource(v.uri.toString())
                        else FileSource(java.io.FileInputStream(pfd0!!.fileDescriptor).channel)
                    val p = MkvParser(src, false, { }, { embGen.get() == gen })
                    p.onlyTrack = trackNo
                    var last = 0L
                    p.onCluster = {
                        val now = System.currentTimeMillis()
                        if (now - last > 1500) {
                            last = now
                            val t = p.trackFor(trackNo)
                            if (t != null && embGen.get() == gen) {
                                val list = parseSrt(SrtWriter.build(t))
                                if (list.isNotEmpty()) cues = list
                            }
                        }
                        // Stream: jangan memindai jauh melewati posisi nonton (hemat data/torrent), maju lagi saat video berjalan.
                        if (remote) {
                            while (embGen.get() == gen && p.lastClusterMs > max(0L, player.time) + 15 * 60_000L) {
                                try { Thread.sleep(1500) } catch (_: InterruptedException) { break }
                            }
                        }
                    }
                    p.parse()
                    val t = p.trackFor(trackNo)
                    if (t != null && embGen.get() == gen) {
                        val list = parseSrt(SrtWriter.build(t))
                        if (list.isNotEmpty()) cues = list
                    }
                } finally { try { pfd0?.close() } catch (_: Exception) {} }
            } catch (_: Throwable) {}
            if (embGen.get() == gen) embBusy = false
        }
    }

    // Simpan subtitle yang diunduh/dipilih manual ke file lalu pasang.
    fun storeSubtitle(v: VideoItem, bytes: ByteArray, online: Boolean) {
        val base = v.name.substringBeforeLast('.')
        var saved: File? = null
        if (online && v.torrFile == null && !v.uri.isRemote()) {
            val dir = File(v.path).parentFile
            if (dir != null) {
                var target = File(dir, "$base.srt")
                if (target.exists()) target = File(dir, "$base.en.srt")
                try { target.writeBytes(bytes); saved = target } catch (_: Exception) {}
            }
        }
        if (saved == null) {
            try {
                val d = File(ctx.filesDir, "subs").apply { mkdirs() }
                val f = File(d, "${v.path.hashCode()}.srt")
                f.writeBytes(bytes); saved = f
            } catch (_: Exception) {}
        }
        if (applySrt(decodeSubtitle(bytes), saved?.absolutePath) && online && saved != null) {
            Toast.makeText(ctx, "Tersimpan: ${saved.name}", Toast.LENGTH_SHORT).show()
        }
    }

    /** Muat subtitle untuk video: sumber "bawaan video" atau "subtitle luar" sesuai pengaturan. */
    suspend fun loadSubsFor(v: VideoItem) {
        // Subtitle kiriman app pemanggil / subtitle di dalam torrent dipakai lebih dulu.
        if (extSubs.isNotEmpty()) {
            val list = extSubs
            extSubs = emptyList()
            for (u in list) {
                val bytes = withContext(Dispatchers.IO) { External.readBytes(ctx, u) }
                if (bytes != null && bytes.isNotEmpty() && parseSrt(decodeSubtitle(bytes)).isNotEmpty()) {
                    applySrt(decodeSubtitle(bytes), null)
                    return
                }
            }
        }
        if (s.useEmbedded) {
            // Stream tidak punya ekstensi di URL, jadi tetap dicoba; parser yang menentukan.
            if (v.uri.isRemote() || isMkvName(v.name)) {
                val all: List<SubTrack> = withContext(Dispatchers.IO) {
                    try {
                        if (v.uri.isRemote()) {
                            MkvParser(HttpSource(v.uri.toString()), false, { }, { true }).probe()
                        } else {
                            ctx.contentResolver.openFileDescriptor(v.uri, "r")?.use { pfd ->
                                MkvParser(java.io.FileInputStream(pfd.fileDescriptor).channel, false, { }, { true }).probe()
                            } ?: emptyList()
                        }
                    } catch (_: Throwable) { emptyList() }
                }
                val texts = all.filter { it.isText }
                embTracks = texts
                if (texts.isNotEmpty()) {
                    val savedNo = prefs.getLong("emb:${v.path}", -1L)
                    val pick = texts.firstOrNull { it.number == savedNo } ?: texts.firstOrNull { it.isEnglish } ?: texts.first()
                    startEmbedded(v, pick.number)
                    player.play()
                    return
                }
                Toast.makeText(
                    ctx,
                    if (all.isEmpty()) "Video ini tidak punya subtitle bawaan. Memakai subtitle luar."
                    else "Subtitle bawaan berupa gambar atau format tidak didukung (${all.joinToString { it.codecLabel }}). Memakai subtitle luar.",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(ctx, "Subtitle bawaan hanya untuk MKV/WebM. Memakai subtitle luar.", Toast.LENGTH_LONG).show()
            }
        }
        val saved = prefs.getString("sub:${v.path}", null)
        val auto = withContext(Dispatchers.IO) { findAutoSub(saved, v) }
        if (auto != null && applySrt(decodeSubtitle(auto.second), auto.first)) return
        // Tidak ada di dalam video / file: langsung ambil dari addon OpenSubtitles (Stremio), tanpa bertanya.
        val hits = withContext(Dispatchers.IO) { try { OpenSubs.searchStremio(v) } catch (_: Exception) { emptyList() } }
        for (h in hits.take(3)) {
            val bytes = withContext(Dispatchers.IO) { try { OpenSubs.downloadHit(OpenSubs.creds(ctx), h) } catch (_: Exception) { null } }
            if (bytes != null && parseSrt(decodeSubtitle(bytes)).isNotEmpty()) {
                storeSubtitle(v, bytes, true)
                return
            }
        }
        // Addon tidak menemukan apa pun: baru tampilkan pilihan manual.
        subDialog = true
    }

    // Video torrent dibuka paralel dengan preload; bila VLC error sebelum data siap (mis. server masih mencari peer),
    // buka ulang otomatis (maks 8x, jeda 1,5 dtk) selama video belum main.
    LaunchedEffect(errTick) {
        val v = current
        if (errTick == 0 || v == null || v.torrFile == null || videoReady) return@LaunchedEffect
        if (openRetries[0] >= 8) return@LaunchedEffect
        openRetries[0]++
        delay(1500)
        if (current == v && !videoReady) openMedia(v.uri, torrStart[0], true)
    }

    // Video dipilih -> player muncul. Untuk torrent: preload dulu. Lalu lanjut dari posisi terakhir dan muat subtitle.
    LaunchedEffect(current, reloadTick) {
        val v = current
        bufDone = false
        if (v != null) {
            while (!attached[0]) delay(16)
            val tf = v.torrFile
            var opened = false
            if (tf != null) {
                // Mode diganti saat memutar: TorrServer membuang torrent aktif, jadi tambah ulang lalu preload lagi.
                if (reloadTick != reloadHandled[0]) {
                    reloadHandled[0] = reloadTick
                    withContext(Dispatchers.IO) {
                        try { TorrApi.applyMode(torrMode) } catch (_: Exception) {}
                        try { if (torrLink.isNotEmpty()) TorrApi.add(torrLink) } catch (_: Exception) {}
                    }
                }
                preloading = true
                preload = torr
                statusVisible = s.showPreload
                fillBehind = 0L; fillAhead = 0L
                val cfg = withContext(Dispatchers.IO) {
                    try {
                        val j = TorrApi.settings()
                        CacheCfg(j.optLong("CacheSize", 60L * 1048576L), j.optInt("ReaderReadAHead", 90), j.optInt("PreloadCache", 10))
                    } catch (_: Exception) { null }
                }
                cacheCfg = cfg
                val startByte = TorrApi.posByte(tf, 0L, 0L)
                try {
                    val job = scope.launch(Dispatchers.IO) { TorrApi.preload(v.torrHash, tf) }
                    delay(300)
                    // Layar loading Stremio tampil selama buffer terisi. Video dibuka SETELAH buffer cukup (lihat di bawah loop),
                    // jadi begitu loading selesai video langsung main tanpa tersendat.
                    val t0 = System.currentTimeMillis()
                    var sawPreload = false
                    var fails = 0
                    while (true) {
                        val t = withContext(Dispatchers.IO) { try { TorrApi.get(v.torrHash) } catch (_: Exception) { null } }
                        if (t == null) {
                            fails++
                            if (fails >= 15) break
                        } else {
                            fails = 0
                            preload = t; torr = t
                            val c = withContext(Dispatchers.IO) { TorrApi.cache(v.torrHash) }
                            if (c != null) {
                                val f = TorrApi.cacheFill(c, tf, startByte)
                                fillBehind = f.first; fillAhead = f.second
                                // Preload (mis. 2%) sudah terisi: langsung putar, tidak menunggu sisanya.
                                if (cfg != null && cfg.preloadPct > 0 && f.second >= cfg.bytes * cfg.preloadPct / 100) break
                            }
                            if (t.stat == T_PRELOAD) sawPreload = true
                            if (t.stat != T_PRELOAD && (job.isCompleted || (sawPreload && t.stat == T_WORKING))) break
                        }
                        if (System.currentTimeMillis() - t0 > 20 * 60_000L) break
                        delay(500)
                    }
                    if (fails >= 15) {
                        Toast.makeText(ctx, "TorrServer tidak merespons.", Toast.LENGTH_LONG).show()
                        closePlayer()
                        return@LaunchedEffect
                    }
                    // Buffer selesai: buka video sekarang dan langsung putar.
                    run {
                        val st = if (extStartMs > 0) extStartMs.also { extStartMs = 0L } else prefs.getLong("pos:${v.path}", 0L)
                        torrStart[0] = if (st > 3000) st - 3000 else 0L
                        openRetries[0] = 0
                        preloading = false
                        bufDone = true
                        openMedia(v.uri, torrStart[0], true)
                        if (st > 3000) Toast.makeText(ctx, "Lanjut dari ${fmtTime(st)}", Toast.LENGTH_SHORT).show()
                        opened = true
                    }
                } finally {
                    if (current == null || current == v) { preloading = false; preload = null }
                }
                // Info status TIDAK ditutup otomatis: tetap berjalan sampai player ditutup (bisa disembunyikan lewat Setting).
                // subtitle .srt yang ikut di dalam torrent
                val t = torr
                if (t != null && extSubs.isEmpty()) {
                    pickTorrSub(t.files, tf)?.let { extSubs = listOf(Uri.parse(TorrApi.streamUrl(v.torrHash, it))) }
                }
            }
            if (!opened) {
                val start = if (extStartMs > 0) extStartMs.also { extStartMs = 0L } else prefs.getLong("pos:${v.path}", 0L)
                openMedia(v.uri, if (start > 3000) start - 3000 else 0L, false)
                if (start > 3000) Toast.makeText(ctx, "Lanjut dari ${fmtTime(start)}", Toast.LENGTH_SHORT).show()
            }
            loadSubsFor(v)
        }
    }

    // App lain memutar video / membuka magnet saat KataKlik sudah terbuka.
    LaunchedEffect(activity.newIntentState) {
        val i = activity.newIntentState ?: return@LaunchedEffect
        activity.newIntentState = null
        val sc = i.getStringExtra("screen")
        if (sc != null) {
            hubMode = true
            showServer = sc == "server"; showDownloads = sc == "downloads"
            showSettings = sc == "settings"; showVocab = sc == "vocab"
            return@LaunchedEffect
        }
        val newFromUi = i.getBooleanExtra("from_ui", false)
        val newHint = hintFrom(i)
        val tl = torrentLinkFrom(i)
        if (tl != null) {
            if (current != null) { fromUi = false; closePlayer() }
            fromUi = newFromUi
            hint = newHint
            linkText = tl
            startTorrent(tl)
            return@LaunchedEffect
        }
        fromUi = newFromUi
        val e = External.parse(ctx, i) ?: return@LaunchedEffect
        if (current?.uri == e.item.uri) return@LaunchedEffect
        externalMode = true
        extSubs = e.subs
        extStartMs = e.startMs
        savePos()
        playVideo(e.item)
    }

    // Dibuka dari link magnet (browser / app torrent): langsung diputar.
    LaunchedEffect(Unit) {
        val tl = torrentLinkFrom(activity.intent)
        if (tl != null) {
            linkText = tl
            startTorrent(tl)
        }
    }

    /** Ganti sumber subtitle (luar / bawaan video) dari panel Setting. */
    fun switchSource(emb: Boolean) {
        val v = current ?: return
        s.useEmbedded = emb
        embGen.incrementAndGet(); embBusy = false; embTracks = emptyList(); embSel = -1L
        cues = emptyList(); caption = ""; curIdx = -1
        if (!emb) panelOpen = false
        scope.launch { loadSubsFor(v) }
    }

    val pickSrt = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                current?.let { storeSubtitle(it, bytes, false) }
            } catch (_: Exception) { Toast.makeText(ctx, "Subtitle gagal dibaca.", Toast.LENGTH_LONG).show() }
        }
    }
    val createXlsx = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(Xlsx.build(pendingRows)) }
                Toast.makeText(ctx, "Excel tersimpan", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) { Toast.makeText(ctx, "Gagal membuat file Excel", Toast.LENGTH_LONG).show() }
        }
    }

    // Ketuk kata -> terjemahan offline Google ML Kit (Inggris -> Indonesia).
    fun translate(word: String, range: IntRange) {
        val key = word.lowercase().replace('’', '\'').replace(Regex("^[^a-z]+|[^a-z']+$"), "")
        if (key.isEmpty()) return
        player.pause()                       // ketuk kata: selalu pause
        popupWord = word
        selRange = range
        popupOpen = true
        val hit = cache[key]
        if (hit != null) {
            meaning = hit
            history.save(word, hit)
            return
        }
        meaning = "…"
        MlKit.translate(key) { res, err ->
            val m = res?.trim().orEmpty()
            if (m.isNotEmpty()) { cache[key] = m; history.save(word, m) }
            if (popupWord == word) meaning = if (m.isNotEmpty()) m else (err ?: "null")
        }
    }

    fun closePopup() {
        if (!popupOpen) return
        popupOpen = false
        selRange = null
        player.play()                        // ketuk di luar: lanjutkan video
    }

    fun openSubDialog() {
        player.pause()
        panelOpen = false
        popupOpen = false; selRange = null
        subDialog = true
    }

    fun skipSubtitle() {
        subDialog = false
        player.play()
    }

    /** Mundur [back] subtitle. Status play/pause tidak diubah. */
    fun previousSubtitle(back: Int = 1) {
        if (cues.isEmpty()) { player.setTime(max(0L, player.time - 5000L * back)); return }
        val t = player.time / 1000.0
        var cur = cues.indexOfFirst { t >= it.start && t <= it.end }
        if (cur < 0) { cur = 0; for (i in cues.indices) { if (cues[i].start < t) cur = i else break } }
        player.setTime((cues[max(0, cur - back)].start * 1000).toLong())
        curIdx = -1
    }

    // Hitung ketukan beruntun (debounce 300 ms): 1x = play/pause, Nx = mundur (N-1) subtitle.
    val tapCount = remember { IntArray(1) }
    val tapJob = remember { arrayOfNulls<Job>(1) }
    val ripples = remember { mutableStateListOf<TapRippleData>() }
    val rippleSeq = remember { LongArray(1) }
    fun registerTap(pos: Offset) {
        if (suppressTap) { suppressTap = false; return }
        if (popupOpen) return
        rippleSeq[0]++
        ripples.add(TapRippleData(rippleSeq[0], pos))
        tapCount[0]++
        tapJob[0]?.cancel()
        tapJob[0] = scope.launch {
            delay(300)
            val n = tapCount[0]
            tapCount[0] = 0
            if (n == 1) { if (player.isPlaying) player.pause() else player.play() }
            else if (n >= 2) previousSubtitle(n - 1)
        }
    }

    fun setDecode(software: Boolean) {
        if (s.softwareDecode != software) {
            s.softwareDecode = software
            modeToast = if (software) "Dekode software" else "Dekode otomatis"
            audioDone[0] = false
            current?.let { openMedia(it.uri, player.time, true) }
        }
    }

    // ---------- Tombol Back ----------
    // Di player: hanya menutup player. Di Home: tanya "Tutup aplikasi?".
    BackHandler(true) {
        when {
            confirmExit -> confirmExit = false
            confirmClear -> confirmClear = false
            showShell && !inPlayer -> {
                if (adding) cancelAdd()
                else { endTorrent(); if (fromUi) { PlayerBridge.closed(0L, 0L, false); fromUi = false; activity.finish() } }
            }
            inPlayer -> if (panelOpen) panelOpen = false
                else if (onlineDialog) onlineDialog = false
                else if (subDialog) skipSubtitle()
                else if (popupOpen) closePopup()
                else closePlayer()
            hubMode -> activity.finish()
            showServer -> showServer = false
            showDownloads -> showDownloads = false
            showSettings -> showSettings = false
            showVocab -> showVocab = false
            else -> confirmExit = true
        }
    }

    @Composable
    fun Video(modifier: Modifier) {
        DisposableEffect(Unit) {
            onDispose { attached[0] = false; try { player.detachViews() } catch (_: Exception) {} }
        }
        AndroidView(
            factory = { c -> VLCVideoLayout(c).also { player.attachViews(it, null, false, true); attached[0] = true } },
            modifier = modifier
        )
    }

    /** Kontrol bawah: seek bar (merah = pernah diputar, titik = posisi, merah muda = buffer) di atas, tombol di bawahnya. */
    @Composable
    fun Controls(modifier: Modifier) {
        Column(
            modifier.background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 22.dp)
        ) {
            TorrSeekBar(
                posMs = posMs, lenMs = lenMs,
                bufferEndMs = if (current?.torrFile != null) bufferEnd else posMs,
                watched = watched,
                onSeeking = { seeking = true; posMs = it },
                onSeekDone = { player.setTime(it); posMs = it; seeking = false },
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.bounceClick {
                        if (suppressTap) suppressTap = false
                        else { if (player.isPlaying) player.pause() else player.play() }
                    }.size(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.animation.Crossfade(playing, animationSpec = tween(160), label = "pp") { p ->
                        if (p) PauseIcon(Color.White, 20.dp) else PlayIcon(Color.White, 20.dp)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text("${fmtTime(posMs)} / ${fmtTime(lenMs)}", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                if (playlist.size > 1) {
                    Box(
                        Modifier.padding(start = 6.dp).bounceClick { playlistOpen = true }.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF)),
                        contentAlignment = Alignment.Center
                    ) { ListIcon(Color.White) }
                }
                Box(
                    Modifier.padding(start = 6.dp).bounceClick { setDecode(!s.softwareDecode) }.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF)),
                    contentAlignment = Alignment.Center
                ) { Text(if (s.softwareDecode) "SW" else "HW", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                Box(
                    Modifier.padding(start = 6.dp).bounceClick { setFill(!s.fill) }.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x33FFFFFF)),
                    contentAlignment = Alignment.Center
                ) { FitFillIcon(s.fill, Color.White) }
            }
        }
    }

    @Composable
    fun CaptionView(modifier: Modifier, size: TextUnit) {
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        val annotated = remember(caption, selRange) {
            buildAnnotatedString {
                append(caption)
                selRange?.let { if (it.last < caption.length) addStyle(SpanStyle(color = Accent), it.first, it.last + 1) }
            }
        }
        val outline = s.capOutline
        Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp))
                    .background(if (s.capBg) Color.Black.copy(alpha = s.capBgAlpha) else Color.Transparent)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                if (outline > 0) {
                    // Lapisan bawah: garis tepi hitam (tebal diatur di Setting)
                    Text(
                        caption, fontSize = size, lineHeight = size * 1.3f, textAlign = TextAlign.Center,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(
                            color = Color.Black,
                            drawStyle = Stroke(width = outline * 2f * 2.5f, join = StrokeJoin.Round)
                        )
                    )
                }
                Text(
                    annotated, color = Color.White, fontSize = size, lineHeight = size * 1.3f, textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    style = if (outline > 0) TextStyle() else TextStyle(shadow = Shadow(Color.Black, Offset(2f, 2f), 8f)),
                    onTextLayout = { layout = it },
                    modifier = Modifier
                        .onGloballyPositioned { captionRect = it.boundsInWindow() }
                        .pointerInput(caption) {
                            detectTapGestures { pos ->
                                val l = layout ?: return@detectTapGestures
                                val off = l.getOffsetForPosition(pos)
                                val m = WORD.findAll(caption).firstOrNull { off in it.range || off == it.range.last + 1 } ?: return@detectTapGestures
                                val a = l.getBoundingBox(m.range.first)
                                val z = l.getBoundingBox(m.range.last)
                                val cx = if (a.top == z.top) (a.left + z.right) / 2f else a.center.x
                                wordAnchor = Offset(captionRect.left + cx, captionRect.top + a.top)
                                translate(m.value, m.range)
                            }
                        }
                )
            }
        }
    }

    @Composable
    fun Popup() {
        var psize by remember { mutableStateOf(IntSize.Zero) }
        val density = LocalDensity.current
        val margin = with(density) { 8.dp.toPx() }
        val gap = with(density) { 8.dp.toPx() }
        val ax = wordAnchor.x - rootOrigin.x
        val x = (ax - psize.width / 2f).coerceIn(margin, max(margin, rootSize.width - psize.width - margin))
        val y = max(margin, wordAnchor.y - rootOrigin.y - psize.height - gap)
        val arrowStart = with(density) { (ax - x - 9.dp.toPx()).coerceIn(10.dp.toPx(), max(10.dp.toPx(), psize.width - 28.dp.toPx())).toDp() }
        Column(
            Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .alpha(if (psize == IntSize.Zero) 0f else 1f)
                .onSizeChanged { psize = it }
                .onGloballyPositioned { popupRect = it.boundsInWindow() }
                .widthIn(max = 340.dp)
                .pointerInput(Unit) { detectTapGestures { player.pause() } }
        ) {
            Column(
                Modifier.clip(RoundedCornerShape(14.dp)).background(BubbleBg).padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Pesan panjang (mis. model belum diunduh) memakai huruf lebih kecil
                Text(meaning, color = Color.White, fontSize = if (meaning.length > 40) 14.sp else 22.sp, textAlign = TextAlign.Center)
            }
            Canvas(Modifier.padding(start = arrowStart).size(width = 18.dp, height = 9.dp)) {
                drawPath(Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }, BubbleBg)
            }
        }
    }

    // ======================= UI =======================
    Box(Modifier.fillMaxSize().background(Bg)) {
        when {
            showShell -> Box(
                Modifier.fillMaxSize().background(Color.Black)
                    .onGloballyPositioned { rootOrigin = it.positionInWindow() }
                    .onSizeChanged { rootSize = it }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent(PointerEventPass.Initial)
                                if (e.changes.any { it.changedToDown() }) {
                                    if (popupOpen) {
                                        val p = e.changes.first().position + rootOrigin
                                        if (!captionRect.contains(p) && !popupRect.contains(p)) { closePopup(); suppressTap = true }
                                    } else suppressTap = false
                                }
                            }
                        }
                    }
            ) {
                Video(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize()) {
                    // Layar loading asli Stremio (background + judul berdenyut yang makin terang sesuai buffer).
                    // Menggantikan titik loading bawaan; hilang (fade) begitu video benar-benar main.
                    AnimatedVisibility(visible = !videoReady, enter = fadeIn(tween(120)), exit = fadeOut(tween(350))) {
                        val c = cacheCfg
                        val pre = if (c != null) (c.bytes * c.preloadPct.coerceIn(0, 100) / 100).coerceAtLeast(1L) else 0L
                        val loadProg = when {
                            bufDone -> 1f                                                        // buffer sudah cukup, video sedang dibuka
                            c != null && pre > 0 -> (fillAhead.toFloat() / pre).coerceIn(0f, 1f)
                            else -> 0f
                        }
                        StremioLoading(progress = loadProg, fallbackTitle = videoName)
                    }
                    Box(
                        Modifier.fillMaxSize()
                            .pointerInput(Unit) {
                                // Ketukan satu jari saja (cubit 2 jari / geser / tekan lama tidak dihitung)
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val slop = viewConfiguration.touchSlop
                                    var tap = true
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        if (ev.changes.size > 1) tap = false
                                        val c = ev.changes.firstOrNull { it.id == down.id }
                                        if (c != null) {
                                            if ((c.position - down.position).getDistance() > slop) tap = false
                                            if (c.uptimeMillis - down.uptimeMillis > 400L) tap = false
                                        }
                                        if (!ev.changes.any { it.pressed }) break
                                    }
                                    if (tap) registerTap(down.position)
                                }
                            }
                            .pointerInput(Unit) {
                                // Geser vertikal di 20% sisi kiri layar = kecerahan
                                var active = false
                                detectVerticalDragGestures(
                                    onDragStart = { pos ->
                                        active = pos.x < size.width * 0.2f
                                        if (active && brightness < 0f) {
                                            val cur = activity.window.attributes.screenBrightness
                                            brightness = if (cur >= 0f) cur else try {
                                                Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                                            } catch (_: Exception) { 0.5f }
                                        }
                                    },
                                    onDragEnd = { active = false; s.brightness = brightness },
                                    onDragCancel = { active = false; s.brightness = brightness },
                                    onVerticalDrag = { change, dy ->
                                        if (active) {
                                            change.consume()
                                            brightness = (brightness - dy / size.height).coerceIn(0.02f, 1f)
                                            setBrightness(brightness)
                                            modeToast = "Kecerahan ${(brightness * 100).roundToInt()}%"
                                        }
                                    }
                                )
                            }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var total = 1f
                                    do {
                                        val ev = awaitPointerEvent()
                                        if (ev.changes.size > 1) {
                                            total *= ev.calculateZoom()
                                            if (total > 1.18f) setFill(true) else if (total < 0.82f) setFill(false)
                                        }
                                    } while (ev.changes.any { it.pressed })
                                }
                            }
                    )
                    for (r in ripples.toList()) key(r.id) { TapRipple(r.pos) { ripples.remove(r) } }
                    AnimatedVisibility(
                        visible = showControls && videoReady,
                        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 3 },
                        exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 3 },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    ) {
                        Controls(Modifier.fillMaxWidth())
                    }
                    if (modeToast.isNotEmpty()) {
                        Text(
                            modeToast, color = Color.White, fontSize = 15.sp,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                                .clip(RoundedCornerShape(10.dp)).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                    if (caption.isNotEmpty()) {
                        CaptionView(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = s.capBottom.dp + animateDpAsState(if (showControls) 96.dp else 0.dp, tween(200), label = "capOff").value).fillMaxWidth(0.94f),
                            s.capSize.sp
                        )
                    }
                    // Status torrent (nama, peers/seeds, speed, size, bar cache). Tampil/sembunyi lewat Setting paling atas.
                    // Sebelum video dibuka (menambah torrent): panel tetap tampil dengan info yang sudah ada.
                    val curTf = current?.torrFile
                    if (statusVisible && (curTf != null || (current == null && (adding || torr != null)))) {
                        TorrStatusPanel(
                            t = if (current == null) (addInfo ?: torr) else torr,
                            title = if (current != null) videoName else "Torrent…",
                            size = curTf?.length ?: 0L, cfg = cacheCfg,
                            behind = fillBehind, ahead = fillAhead,
                            mode = torrMode, onMode = { changeMode(it) }, ready = videoReady,
                            fallbackLabel = addMsg,
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 8.dp)
                        )
                    }
                    if (current == null) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clickable {
                                if (adding) cancelAdd()
                                else { endTorrent(); if (fromUi) { PlayerBridge.closed(0L, 0L, false); fromUi = false; activity.finish() } }
                            },
                            contentAlignment = Alignment.Center
                        ) { CloseIcon(Color(0xB3FFFFFF)) }
                    }
                    Row(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (current != null && s.showTools) {
                            // Satu tombol "Setting": buka subtitle, posisi, ukuran, track audio, dekode, layar, preload
                            Row(
                                Modifier.bounceClick { panelOpen = true; showControls = false }.height(36.dp).clip(RoundedCornerShape(18.dp))
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GearIcon(Color(0xB3FFFFFF))
                                Spacer(Modifier.width(5.dp))
                                Text("Setting", color = Color(0xB3FFFFFF), fontSize = 13.sp)
                            }
                            TextButton(onClick = { showControls = !showControls }, modifier = Modifier.size(36.dp), contentPadding = PaddingValues(0.dp)) {
                                Text(if (showControls) "-" else "+", color = Color(0xB3FFFFFF), fontSize = 16.sp)
                            }
                        }
                        // Titik dua: hanya tampil/sembunyikan tombol di sebelah kirinya
                        if (current != null) Box(
                            Modifier.size(40.dp).clickable { s.showTools = !s.showTools; if (!s.showTools) showControls = false },
                            contentAlignment = Alignment.Center
                        ) { ColonIcon(Color(0xB3FFFFFF)) }
                    }

                    // Overlay Setting dari samping (transparan, ala MX Player). Ketuk di luar panel = tutup.
                    if (panelOpen) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { panelOpen = false } })
                    }
                    AnimatedVisibility(
                        visible = panelOpen,
                        enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                        exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Box(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                            PlayerSettingsPanel(
                                s = s,
                                isTorrent = current?.torrFile != null,
                                statusVisible = statusVisible,
                                onStatusVisible = { statusVisible = it },
                                audioTracks = audioList,
                                curAudio = curAudio,
                                onPickAudio = { id ->
                                    player.setAudioTrack(id)
                                    curAudio = id
                                    current?.let { prefs.edit().putInt("audio:${it.path}", id).apply() }
                                },
                                onOpenSub = { openSubDialog() },
                                onSetDecode = { setDecode(it) },
                                onSetSource = { switchSource(it) },
                                embTracks = embTracks.map { t ->
                                    t.number to listOf(t.name, t.lang).filter { x -> x.isNotBlank() }.joinToString(" · ").ifEmpty { "Track ${t.number}" }
                                },
                                curEmb = embSel,
                                embBusy = embBusy,
                                onPickEmb = { no ->
                                    current?.let { v ->
                                        prefs.edit().putLong("emb:${v.path}", no).apply()
                                        startEmbedded(v, no)
                                    }
                                },
                                onClose = { panelOpen = false }
                            )
                        }
                    }
                }
                if (popupOpen) Popup()
            }

            showServer -> ServerScreen(onBack = { showServer = false })
            showSettings -> SettingsScreen(
                s = s,
                onBack = { showSettings = false },
                onServer = { showSettings = false; showServer = true }
            )

            showVocab -> VocabScreen(
                history = history,
                selected = selected,
                onBack = { showVocab = false },
                onExport = {
                    val rows = history.items.filter { it.word.lowercase() in selected }
                    if (rows.isEmpty()) Toast.makeText(ctx, "Centang minimal satu kata terlebih dahulu.", Toast.LENGTH_SHORT).show()
                    else {
                        pendingRows = rows
                        val base = if (videoName.isNotEmpty()) videoName.substringBeforeLast('.') else "KataKlik_Offline"
                        createXlsx.launch("$base.xlsx")
                    }
                },
                onClear = { if (history.items.isNotEmpty()) confirmClear = true }
            )

            else -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (showDownloads) DownloadScreen(onBack = { showDownloads = false })
                    else HomeScreen(
                        link = linkText,
                        onLinkChange = { linkText = it },
                        onPlay = { startTorrent(linkText) },
                        onVocab = { showVocab = true },
                        onSettings = { showSettings = true },
                        onServer = { showServer = true },
                        onDownloads = { showDownloads = true }
                    )
                }
                HomeTabs(selected = if (showDownloads) 1 else 0, onSelect = { showDownloads = it == 1 })
            }
        }
    }

    // Popup pencarian subtitle: tampil bila belum ada subtitle otomatis & saat tombol CC ditekan.
    val cur = current
    if (subDialog && cur != null && !onlineDialog) {
        SubtitleDialog(
            startDir = if (cur.torrFile != null || cur.uri.isRemote()) "/storage/emulated/0" else (File(cur.path).parent ?: "/storage/emulated/0"),
            videoBase = cur.name.substringBeforeLast('.'),
            fileAccess = fileAccess,
            onNeedAccess = {
                if (android.os.Build.VERSION.SDK_INT >= 30) Library.openAllFilesSettings(ctx)
                else reqPerm.launch(Library.storagePerm())
            },
            onPick = { path ->
                try { applySrt(decodeSubtitle(File(path).readBytes()), path) }
                catch (_: Exception) { Toast.makeText(ctx, "Subtitle gagal dibaca. Coba \"Pilih file…\".", Toast.LENGTH_LONG).show() }
            },
            onManual = { pickSrt.launch(arrayOf("*/*")) },
            onOnline = { onlineDialog = true },
            onSkip = { skipSubtitle() }
        )
    }
    if (onlineDialog && cur != null) {
        OnlineSubtitleDialog(
            video = cur,
            onBack = { onlineDialog = false },
            onDownloaded = { bytes -> storeSubtitle(cur, bytes, true) }
        )
    }

    // Daftar file torrent (bundle banyak file)
    val tInfo = torr
    if (playlistOpen && tInfo != null) {
        PlaylistDialog(
            info = tInfo,
            files = playlist.mapNotNull { it.torrFile },
            viewed = torrViewed,
            currentId = if (inPlayer) (current?.torrFile?.id ?: -1) else -1,
            onPlay = { playTorrIndex(it) },
            onPlayAll = { playTorrIndex(0) },
            onContinue = { playTorrIndex(continueIndex()) },
            onDismiss = { if (inPlayer) playlistOpen = false else { endTorrent(); if (fromUi) { PlayerBridge.closed(0L, 0L, false); fromUi = false; activity.finish() } } }
        )
    }

    if (needInstall) {
        AlertDialog(
            onDismissRequest = { needInstall = false; if (fromUi) { PlayerBridge.error("TorrServer belum terpasang."); fromUi = false; activity.finish() } },
            title = { Text("TorrServer belum terpasang") },
            text = { Text("Pemutaran torrent memakai TorrServer di perangkat ini. Pasang dulu lewat layar TorrServer.") },
            confirmButton = { TextButton(onClick = { needInstall = false; if (fromUi) { PlayerBridge.error("Pasang TorrServer dulu, lalu putar lagi."); fromUi = false; hubMode = true }; showServer = true }) { Text("Pasang sekarang") } },
            dismissButton = { TextButton(onClick = { needInstall = false; if (fromUi) { PlayerBridge.error("TorrServer belum terpasang."); fromUi = false; activity.finish() } }) { Text("Batal") } }
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Tutup aplikasi?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    try { player.pause() } catch (_: Exception) {}
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            torr?.let { TorrApi.drop(it.hash) }
                            TorrServer.stop(ctx)
                        }
                        activity.finishAndRemoveTask()
                    }
                }) { Text("Ya") }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Tidak") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hapus semua riwayat kata?") },
            confirmButton = { TextButton(onClick = { history.clear(); selected.clear(); confirmClear = false }) { Text("Hapus") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Batal") } }
        )
    }
}
