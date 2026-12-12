package com.gidic.app

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.zip.Inflater

class RawCue(val startMs: Long, val durMs: Long, val data: ByteArray)

class SubTrack {
    var number = -1L
    var type = 0L
    var codec = ""
    var lang = "eng"
    var name = ""
    var compAlgo = -1L
    var compSettings: ByteArray? = null
    val cues = ArrayList<RawCue>()

    val isText: Boolean
        get() = type == 17L && (codec == "S_TEXT/UTF8" || codec == "S_TEXT/ASCII" ||
                codec == "S_TEXT/ASS" || codec == "S_TEXT/SSA" ||
                codec == "S_ASS" || codec == "S_SSA" || codec == "S_TEXT/WEBVTT" ||
                codec == "D_WEBVTT/SUBTITLES" || codec == "D_WEBVTT/CAPTIONS")
    val isAss: Boolean
        get() = codec == "S_TEXT/ASS" || codec == "S_TEXT/SSA" || codec == "S_ASS" || codec == "S_SSA"
    val isVtt: Boolean
        get() = codec == "S_TEXT/WEBVTT" || codec.startsWith("D_WEBVTT/")
    /** Nama format untuk pesan error/info. */
    val codecLabel: String
        get() = codec.removePrefix("S_TEXT/").removePrefix("D_").ifEmpty { "?" }
    val isEnglish: Boolean
        get() {
            val l = lang.lowercase()
            return l == "eng" || l == "en" || l.startsWith("en-") || name.contains("english", true)
        }
}

/**
 * Pembaca MKV/WebM minimal: hanya membongkar track subtitle teks, tanpa decode video.
 * Membaca lewat FileChannel (posisi acak), jadi video besar tidak dimuat ke memori.
 */
class MkvParser(
    private val ch: RandomSource,
    private val onlyEnglish: Boolean,
    private val progress: (Float) -> Unit,
    private val alive: () -> Boolean
) {
    constructor(f: FileChannel, onlyEnglish: Boolean, progress: (Float) -> Unit, alive: () -> Boolean) :
        this(FileSource(f), onlyEnglish, progress, alive)

    /** Waktu (ms) cluster yang terakhir selesai dibaca. */
    val lastClusterMs: Long get() = clusterTc * timecodeScale / 1_000_000L

    /** Kalau >= 0, hanya track bernomor ini yang dibaca (dipakai untuk subtitle bawaan di player). */
    var onlyTrack = -1L

    /** Dipanggil tiap selesai satu cluster (untuk menampilkan subtitle bertahap selagi file dipindai). */
    var onCluster: (() -> Unit)? = null

    fun trackFor(n: Long): SubTrack? = tracks[n]

    private companion object {
        const val UNKNOWN = -1L
        const val ERR = -2L
        const val ID_SEGMENT = 0x18538067L
        const val ID_INFO = 0x1549A966L
        const val ID_TIMESCALE = 0x2AD7B1L
        const val ID_TRACKS = 0x1654AE6BL
        const val ID_TRACKENTRY = 0xAEL
        const val ID_TRACKNUMBER = 0xD7L
        const val ID_TRACKTYPE = 0x83L
        const val ID_CODECID = 0x86L
        const val ID_LANGUAGE = 0x22B59CL
        const val ID_LANGUAGE_BCP47 = 0x22B59DL
        const val ID_NAME = 0x536EL
        const val ID_ENCODINGS = 0x6D80L
        const val ID_ENCODING = 0x6240L
        const val ID_COMPRESSION = 0x5034L
        const val ID_COMPALGO = 0x4254L
        const val ID_COMPSETTINGS = 0x4255L
        const val ID_CLUSTER = 0x1F43B675L
        const val ID_CUES = 0x1C53BB6BL
        const val ID_TIMECODE = 0xE7L
        const val ID_SIMPLEBLOCK = 0xA3L
        const val ID_BLOCKGROUP = 0xA0L
        const val ID_BLOCK = 0xA1L
        const val ID_BLOCKDURATION = 0x9BL
    }

    private class Pending(val track: SubTrack, val startMs: Long, val data: ByteArray)

    private val fileSize = ch.size()
    private val buf = ByteArray(4096)
    private var bufStart = 0L
    private var bufLen = 0
    private var pos = 0L

    private var timecodeScale = 1_000_000L
    private var clusterTc = 0L
    private val tracks = LinkedHashMap<Long, SubTrack>()
    private var wanted: Map<Long, SubTrack>? = null

    // ---------- baca byte ----------
    private fun fill(): Boolean {
        val bb = ByteBuffer.wrap(buf)
        val n = ch.read(bb, pos)
        if (n <= 0) {
            bufLen = 0
            bufStart = pos
            return false
        }
        bufStart = pos
        bufLen = n
        return true
    }

    private fun readByte(): Int {
        if (pos < bufStart || pos >= bufStart + bufLen) {
            if (!fill()) return -1
        }
        val b = buf[(pos - bufStart).toInt()].toInt() and 0xFF
        pos++
        return b
    }

    private fun readBytes(n: Int): ByteArray {
        val out = ByteArray(n)
        var off = 0
        while (off < n) {
            if (pos < bufStart || pos >= bufStart + bufLen) {
                if (!fill()) break
            }
            val idx = (pos - bufStart).toInt()
            val c = minOf(n - off, bufLen - idx)
            System.arraycopy(buf, idx, out, off, c)
            off += c
            pos += c
        }
        return out
    }

    private fun readId(): Long {
        val b0 = readByte()
        if (b0 < 0) return -1
        var len = 1
        var mask = 0x80
        while (len <= 4 && (b0 and mask) == 0) {
            len++
            mask = mask shr 1
        }
        if (len > 4) return -1
        var v = b0.toLong()
        for (i in 1 until len) {
            val b = readByte()
            if (b < 0) return -1
            v = (v shl 8) or b.toLong()
        }
        return v
    }

    private fun readVint(allowUnknown: Boolean): Long {
        val b0 = readByte()
        if (b0 < 0) return ERR
        var len = 1
        var mask = 0x80
        while (len <= 8 && (b0 and mask) == 0) {
            len++
            mask = mask shr 1
        }
        if (len > 8) return ERR
        var v = (b0 and (mask - 1)).toLong()
        var ones = (b0 and (mask - 1)) == (mask - 1)
        for (i in 1 until len) {
            val b = readByte()
            if (b < 0) return ERR
            if (b != 0xFF) ones = false
            v = (v shl 8) or b.toLong()
        }
        return if (allowUnknown && ones) UNKNOWN else v
    }

    private fun readUInt(n: Long): Long {
        if (n <= 0 || n > 8) return 0
        var v = 0L
        for (b in readBytes(n.toInt())) v = (v shl 8) or (b.toLong() and 0xFF)
        return v
    }

    private fun readString(n: Long): String {
        if (n <= 0 || n > 4096) return ""
        return String(readBytes(n.toInt()), Charsets.UTF_8).trimEnd('\u0000')
    }

    /** Iterasi anak-anak elemen. handler(id, size, posData) -> false untuk berhenti. */
    private fun eachChild(end: Long, handler: (Long, Long, Long) -> Boolean) {
        while (pos < end && alive()) {
            val id = readId()
            if (id < 0) return
            val sz = readVint(true)
            if (sz < 0) return
            val dp = pos
            if (!handler(id, sz, dp)) return
            pos = dp + sz
        }
    }

    // ---------- struktur MKV ----------
    fun parse(): List<SubTrack> {
        pos = 0
        while (pos < fileSize && alive()) {
            val id = readId()
            if (id < 0) break
            val sz = readVint(true)
            if (sz == ERR) break
            if (id == ID_SEGMENT) {
                val end = if (sz == UNKNOWN) fileSize else minOf(fileSize, pos + sz)
                parseSegment(end)
                pos = end
            } else {
                if (sz < 0) break
                pos += sz
            }
        }
        return tracks.values.toList()
    }

    /**
     * Pindai cepat: hanya membaca daftar track (di awal file), berhenti sebelum cluster pertama.
     * Dipakai untuk menandai video yang punya subtitle di dalamnya.
     */
    fun probe(): List<SubTrack> {
        pos = 0
        while (pos < fileSize && alive()) {
            val id = readId()
            if (id < 0) break
            val sz = readVint(true)
            if (sz == ERR) break
            if (id == ID_SEGMENT) {
                val end = if (sz == UNKNOWN) fileSize else minOf(fileSize, pos + sz)
                probeSegment(end)
                break
            }
            if (sz < 0) break
            pos += sz
        }
        return tracks.values.toList()
    }

    private fun probeSegment(end: Long) {
        while (pos < end && alive()) {
            val id = readId()
            if (id < 0) return
            val sz = readVint(true)
            if (sz == ERR) return
            val dp = pos
            if (id == ID_TRACKS && sz >= 0) {
                eachChild(dp + sz) { i, s, d ->
                    if (i == ID_TRACKENTRY) parseTrackEntry(d + s)
                    true
                }
                return
            }
            if (id == ID_CLUSTER) return
            if (sz < 0) return
            pos = dp + sz
        }
    }

    private fun decideWanted() {
        if (wanted != null) return
        val m = LinkedHashMap<Long, SubTrack>()
        for (t in tracks.values) {
            if (!t.isText) continue
            if (onlyTrack >= 0) { if (t.number == onlyTrack) m[t.number] = t }
            else if (!onlyEnglish || t.isEnglish) m[t.number] = t
        }
        wanted = m
    }

    private fun parseSegment(end: Long) {
        while (pos < end && alive()) {
            val id = readId()
            if (id < 0) return
            val sz = readVint(true)
            if (sz == ERR) return
            val dp = pos
            if (id == ID_INFO && sz >= 0) {
                eachChild(dp + sz) { i, s, _ ->
                    if (i == ID_TIMESCALE) timecodeScale = readUInt(s)
                    true
                }
            } else if (id == ID_TRACKS && sz >= 0) {
                eachChild(dp + sz) { i, s, d ->
                    if (i == ID_TRACKENTRY) parseTrackEntry(d + s)
                    true
                }
                decideWanted()
            } else if (id == ID_CLUSTER) {
                decideWanted()
                val w = wanted
                if (w == null || w.isEmpty()) return
                val cend = if (sz == UNKNOWN) end else minOf(end, dp + sz)
                parseCluster(cend, sz == UNKNOWN, w)
                if (sz != UNKNOWN) pos = cend
                progress(pos.toFloat() / fileSize.toFloat())
                onCluster?.invoke()
                continue
            }
            if (sz < 0) return
            pos = dp + sz
        }
    }

    private fun parseTrackEntry(end: Long) {
        val t = SubTrack()
        var lang = ""
        var bcp = ""
        eachChild(end) { id, sz, dp ->
            when (id) {
                ID_TRACKNUMBER -> t.number = readUInt(sz)
                ID_TRACKTYPE -> t.type = readUInt(sz)
                ID_CODECID -> t.codec = readString(sz)
                ID_LANGUAGE -> lang = readString(sz)
                ID_LANGUAGE_BCP47 -> bcp = readString(sz)
                ID_NAME -> t.name = readString(sz)
                ID_ENCODINGS -> parseEncodings(dp + sz, t)
            }
            true
        }
        val l = if (bcp.isNotEmpty()) bcp else lang
        if (l.isNotEmpty()) t.lang = l
        if (t.type == 17L && t.number >= 0) tracks[t.number] = t
    }

    private fun parseEncodings(end: Long, t: SubTrack) {
        eachChild(end) { id, sz, dp ->
            if (id == ID_ENCODING) {
                eachChild(dp + sz) { id2, sz2, dp2 ->
                    if (id2 == ID_COMPRESSION) {
                        eachChild(dp2 + sz2) { id3, sz3, _ ->
                            if (id3 == ID_COMPALGO) t.compAlgo = readUInt(sz3)
                            if (id3 == ID_COMPSETTINGS && sz3 >= 1 && sz3 <= 4096) t.compSettings = readBytes(sz3.toInt())
                            true
                        }
                    }
                    true
                }
            }
            true
        }
    }

    private fun parseCluster(end: Long, unknownSize: Boolean, w: Map<Long, SubTrack>) {
        while (pos < end && alive()) {
            val start = pos
            val id = readId()
            if (id < 0) {
                pos = end
                return
            }
            if (unknownSize && (id == ID_CLUSTER || id == ID_CUES)) {
                pos = start
                return
            }
            val sz = readVint(true)
            if (sz < 0) {
                pos = end
                return
            }
            val dp = pos
            when (id) {
                ID_TIMECODE -> clusterTc = readUInt(sz)
                ID_SIMPLEBLOCK -> {
                    val p = readBlock(dp, sz, w)
                    if (p != null) p.track.cues.add(RawCue(p.startMs, -1L, p.data))
                }
                ID_BLOCKGROUP -> {
                    var pend: Pending? = null
                    var dur = -1L
                    eachChild(dp + sz) { i2, s2, d2 ->
                        if (i2 == ID_BLOCK) pend = readBlock(d2, s2, w)
                        else if (i2 == ID_BLOCKDURATION) dur = readUInt(s2)
                        true
                    }
                    val p = pend
                    if (p != null) {
                        val durMs = if (dur > 0) dur * timecodeScale / 1_000_000L else -1L
                        p.track.cues.add(RawCue(p.startMs, durMs, p.data))
                    }
                }
            }
            pos = dp + sz
        }
    }

    private fun readBlock(dp: Long, sz: Long, w: Map<Long, SubTrack>): Pending? {
        pos = dp
        val trackNo = readVint(false)
        if (trackNo < 0) return null
        val t = w[trackNo] ?: return null
        val hi = readByte()
        val lo = readByte()
        val flags = readByte()
        if (flags < 0) return null
        if ((flags and 0x06) != 0) return null // lacing: tidak dipakai untuk subtitle
        val rel = ((hi shl 8) or lo).toShort().toInt()
        val payload = (sz - (pos - dp)).toInt()
        if (payload <= 0 || payload > 1_000_000) return null
        val data = decode(t, readBytes(payload))
        val ms = (clusterTc + rel) * timecodeScale / 1_000_000L
        return Pending(t, ms, data)
    }

    private fun decode(t: SubTrack, d: ByteArray): ByteArray {
        return when (t.compAlgo) {
            0L -> inflate(d)
            3L -> (t.compSettings ?: ByteArray(0)) + d
            else -> d
        }
    }

    private fun inflate(d: ByteArray): ByteArray {
        return try {
            val inf = Inflater()
            inf.setInput(d)
            val out = ByteArrayOutputStream()
            val tmp = ByteArray(4096)
            while (!inf.finished()) {
                val n = inf.inflate(tmp)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(tmp, 0, n)
            }
            inf.end()
            out.toByteArray()
        } catch (e: Exception) {
            d
        }
    }
}
