package com.gidic.app

import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Sumber baca acak untuk MkvParser: file lokal atau stream HTTP (HTTP Range). */
interface RandomSource {
    fun size(): Long
    fun read(dst: ByteBuffer, pos: Long): Int
}

class FileSource(private val ch: FileChannel) : RandomSource {
    override fun size(): Long = ch.size()
    override fun read(dst: ByteBuffer, pos: Long): Int = ch.read(dst, pos)
}

/**
 * Membaca stream HTTP (mis. server Stremio http://127.0.0.1:11470/...) lewat header Range.
 * Hanya bagian yang dibutuhkan parser yang diminta. Server harus mendukung Range (balasan 206).
 */
class HttpSource(private val url: String) : RandomSource {
    private var total = -1L
    private var cStart = -1L
    private var cData = ByteArray(0)

    private fun open(from: Long, to: Long): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 60000          // torrent bisa menunggu potongan data datang
        c.instanceFollowRedirects = true
        c.setRequestProperty("Range", "bytes=$from-$to")
        return c
    }

    override fun size(): Long {
        if (total >= 0) return total
        total = 0L
        try {
            val c = open(0, 0)
            try {
                if (c.responseCode == 206) {
                    total = c.getHeaderField("Content-Range")?.substringAfter('/')?.trim()?.toLongOrNull() ?: 0L
                }
                c.inputStream.use { it.readBytes() }
            } catch (e: Exception) { c.disconnect() }
        } catch (_: Exception) {}
        return total
    }

    override fun read(dst: ByteBuffer, pos: Long): Int {
        val sz = size()
        if (pos < 0 || pos >= sz) return -1
        if (pos < cStart || pos >= cStart + cData.size) {
            val len = maxOf(dst.remaining(), 8192).toLong()
            val end = minOf(sz - 1, pos + len - 1)
            val c = try { open(pos, end) } catch (_: Exception) { return -1 }
            try {
                if (c.responseCode != 206) { c.disconnect(); return -1 }
                cData = c.inputStream.use { it.readBytes() }
                cStart = pos
            } catch (_: Exception) {
                c.disconnect()
                cData = ByteArray(0); cStart = -1L
                return -1
            }
            if (cData.isEmpty()) return -1
        }
        val off = (pos - cStart).toInt()
        val n = minOf(dst.remaining(), cData.size - off)
        dst.put(cData, off, n)
        return n
    }
}
