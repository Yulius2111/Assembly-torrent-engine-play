package com.stremio.v3

import android.content.Context

/** Singleton: server lokal (menyajikan UI web + API server stream). Pemutaran & unduhan torrent ada di engine KataKlik (com.gidic.app); libtorrent ini hanya jalan bila diminta (mis. parsing Ext.to). */
object Core {
    @Volatile private var engine: TorrentEngine? = null
    @Volatile private var server: LocalServer? = null

    @Synchronized
    fun ensure(ctx: Context): Boolean {
        val app = ctx.applicationContext
        if (engine == null) engine = TorrentEngine(app)
        if (server == null) server = LocalServer(app, engine!!)
        return server!!.start()
    }

    fun engine(): TorrentEngine = engine!!
}
