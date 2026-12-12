package com.gidic.app

import android.content.Context
import org.videolan.libvlc.LibVLC

/**
 * LibVLC dibuat sekali dan dipakai bersama (tetap "hangat"). Dipanggil lebih awal dari UI Stremio (warm) sehingga
 * saat magnet masuk dan player dibuka, engine VLC sudah siap dan tidak perlu diinisialisasi lagi.
 */
object VlcHolder {
    @Volatile private var inst: LibVLC? = null

    fun get(ctx: Context): LibVLC = inst ?: synchronized(this) {
        inst ?: LibVLC(ctx.applicationContext, arrayListOf("--no-spu")).also { inst = it }
    }

    fun warm(ctx: Context) {
        if (inst != null) return
        val app = ctx.applicationContext
        Thread { try { get(app) } catch (_: Throwable) {} }.start()
    }
}
