package com.gidic.app

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

data class Cue(val start: Double, val end: Double, val text: String)

private val TIME = Regex("(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})")
private val TAGS = Regex("<[^>]*>")
private val BRACES = Regex("\\{[^}]*\\}")

fun cleanSubText(s: String) = s.replace(TAGS, "").replace(BRACES, "").trim()

fun parseSrt(raw: String): List<Cue> {
    val out = ArrayList<Cue>()
    val text = raw.replace("\r", "").replace("\uFEFF", "").trim()
    for (b in text.split(Regex("\n\\s*\n"))) {
        val lines = b.split("\n")
        val ti = lines.indexOfFirst { it.contains("-->") }
        if (ti < 0) continue
        val g = (TIME.find(lines[ti]) ?: continue).groupValues
        fun sec(i: Int) = g[i].toInt() * 3600 + g[i + 1].toInt() * 60 + g[i + 2].toInt() + g[i + 3].toInt() / 1000.0
        out.add(Cue(sec(1), sec(5), cleanSubText(lines.drop(ti + 1).joinToString(" "))))
    }
    return out
}

/** Baca byte subtitle: UTF-8 bila valid, kalau tidak pakai Latin-1 (umum untuk srt lama). */
fun decodeSubtitle(b: ByteArray): String =
    try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: Exception) { String(b, Charsets.ISO_8859_1) }
