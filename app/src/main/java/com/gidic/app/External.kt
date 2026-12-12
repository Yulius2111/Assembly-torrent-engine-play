package com.gidic.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/** Hasil membaca Intent dari app lain (Stremio, file manager, browser) yang memakai KataKlik sebagai external player. */
data class ExternalPlay(val item: VideoItem, val startMs: Long, val subs: List<Uri>)

/** Stream jaringan (mis. server lokal Stremio http://127.0.0.1:11470/...). */
fun Uri.isRemote(): Boolean = scheme.let { it == "http" || it == "https" || it == "rtsp" }

object External {
    /** Mengembalikan null bila Intent bukan permintaan memutar video. */
    @Suppress("DEPRECATION")
    fun parse(ctx: Context, intent: Intent?): ExternalPlay? {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val sc = uri.scheme ?: return null
        if (sc !in listOf("http", "https", "rtsp", "content", "file")) return null

        val extras = intent.extras
        val titleExtra = try { extras?.getString("title") } catch (_: Exception) { null }
        val name = (titleExtra?.takeIf { it.isNotBlank() } ?: displayName(ctx, uri)).ifBlank { "Video" }

        // Kunci penyimpan posisi/subtitle: untuk stream pakai URL tanpa query supaya "lanjut dari menit terakhir" tetap jalan.
        val path = when (sc) {
            "file" -> uri.path ?: uri.toString()
            "content" -> realPath(ctx, uri) ?: uri.toString()
            else -> uri.buildUpon().clearQuery().fragment(null).build().toString()
        }

        // Posisi awal dari app pemanggil (format MX Player: Int milidetik, VLC: Long).
        var start = 0L
        try {
            if (extras != null) for (k in listOf("position", "extra_position")) {
                if (extras.containsKey(k)) {
                    val o = extras.get(k)
                    val n = (o as? Number)?.toLong() ?: 0L
                    if (n > 0) { start = n; break }
                }
            }
        } catch (_: Exception) {}

        // Subtitle yang dikirim pemanggil (format MX Player: "subs" = array Uri).
        val subs = ArrayList<Uri>()
        try {
            extras?.getParcelableArray("subs")?.forEach { (it as? Uri)?.let { u -> subs.add(u) } }
            if (subs.isEmpty()) (extras?.getParcelable<android.os.Parcelable>("subs") as? Uri)?.let { subs.add(it) }
        } catch (_: Exception) {}

        return ExternalPlay(VideoItem(-1L, uri, name, path, 0L), start, subs)
    }

    private fun displayName(ctx: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            try {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) { val n = it.getString(0); if (!n.isNullOrBlank()) return n }
                }
            } catch (_: Exception) {}
        }
        val seg = uri.lastPathSegment ?: return ""
        return try { URLDecoder.decode(seg, "UTF-8") } catch (_: Exception) { seg }
    }

    /** Path file asli (agar subtitle .srt senama di folder yang sama ikut terbaca). */
    private fun realPath(ctx: Context, uri: Uri): String? {
        try {
            ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use {
                if (it.moveToFirst()) { val p = it.getString(0); if (!p.isNullOrBlank() && java.io.File(p).exists()) return p }
            }
        } catch (_: Exception) {}
        return null
    }

    /** Baca file subtitle dari Uri (http/https/content/file). Panggil dari thread latar. */
    fun readBytes(ctx: Context, uri: Uri): ByteArray? = try {
        if (uri.isRemote()) {
            val c = URL(uri.toString()).openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.instanceFollowRedirects = true
            c.inputStream.use { it.readBytes() }
        } else ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (_: Exception) { null }
}
