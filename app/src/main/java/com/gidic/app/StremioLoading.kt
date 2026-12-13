package com.gidic.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Gambar untuk layar loading ala Stremio: background film + logo judul. Diisi dari halaman player web
 * (NativeBridge.play / NativeBridge.loadingArt); dibaca layar loading di player native.
 */
object LoadingArt {
    var background by mutableStateOf("")
        private set
    var logo by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set

    fun set(bg: String, logo: String, title: String) {
        this.background = bg; this.logo = logo; this.title = title
    }

    /** Metadata sering tiba setelah player dibuka: isi yang kosong, jangan hapus yang sudah ada. */
    fun update(bg: String, logo: String) {
        if (bg.isNotBlank()) this.background = bg
        if (logo.isNotBlank()) this.logo = logo
    }

    fun clear() { background = ""; logo = ""; title = "" }
}

private val artCache = object : android.util.LruCache<String, ImageBitmap>(6) {}

private fun fetchBitmap(url: String, maxSide: Int): Bitmap? {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return null
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10000; c.readTimeout = 15000
    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) StremioV3")
    try {
        if (c.responseCode !in 200..299) return null
        val bytes = c.inputStream.use { it.readBytes() }
        if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } finally { try { c.disconnect() } catch (_: Throwable) {} }
}

@Composable
private fun rememberRemoteImage(url: String, maxSide: Int): ImageBitmap? {
    val st = produceState<ImageBitmap?>(artCache.get(url), url) {
        if (url.isBlank()) { value = null; return@produceState }
        artCache.get(url)?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            try { fetchBitmap(url, maxSide)?.asImageBitmap()?.also { artCache.put(url, it) } } catch (_: Throwable) { null }
        }
    }
    return st.value
}

/** Bagian yang dipotong dari kiri sebesar [fill] (0..1): bagian "terang" yang tumbuh seiring buffer terisi. */
private fun Modifier.revealFrom(fill: Float): Modifier = drawWithContent {
    clipRect(left = 0f, top = 0f, right = size.width * fill.coerceIn(0f, 1f), bottom = size.height) {
        this@drawWithContent.drawContent()
    }
}

/**
 * Layar loading yang sama dengan loading bawaan Stremio: background film (redup), logo judul berdenyut,
 * dan warna judul makin terang dari kiri ke kanan sesuai [progress] buffer (0..1). Tanpa logo: judul sebagai teks
 * dengan perlakuan sama. Hilang begitu video benar-benar main.
 */
@Composable
fun StremioLoading(progress: Float, fallbackTitle: String, modifier: Modifier = Modifier) {
    val bg = rememberRemoteImage(LoadingArt.background, 1280)
    val logo = rememberRemoteImage(LoadingArt.logo, 700)
    val fill by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "loadFill")

    // Denyut persis seperti Stremio: opacity 0.4 -> 1 -> 0.4 dan skala 1 -> 1.05 -> 1, siklus 2 dtk.
    val tr = rememberInfiniteTransition(label = "loadPulse")
    val pulse by tr.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    val alpha = 0.4f + 0.6f * pulse
    val scale = 1f + 0.05f * pulse

    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (bg != null) {
            Image(bg, null, Modifier.fillMaxSize().alpha(0.6f), contentScale = ContentScale.Crop)
        }
        Box(Modifier.align(Alignment.Center).graphicsLayer { scaleX = scale; scaleY = scale }) {
            if (logo != null) {
                val ratio = logo.width.toFloat() / logo.height.coerceAtLeast(1)
                val logoMod = Modifier.widthIn(max = 280.dp).heightIn(max = 150.dp).aspectRatio(ratio)
                Image(logo, null, logoMod.alpha(0.2f), contentScale = ContentScale.Fit)
                Image(logo, null, logoMod.alpha(alpha).revealFrom(fill), contentScale = ContentScale.Fit)
            } else {
                val title = LoadingArt.title.ifBlank { fallbackTitle }.ifBlank { "Memuat…" }
                val tw = Modifier.fillMaxWidth(0.7f).padding(horizontal = 8.dp)
                Box(tw) {
                    Text(
                        title, color = Color.White.copy(alpha = 0.2f), fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        title, color = Color.White.copy(alpha = alpha), fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().revealFrom(fill)
                    )
                }
            }
        }
    }
}
