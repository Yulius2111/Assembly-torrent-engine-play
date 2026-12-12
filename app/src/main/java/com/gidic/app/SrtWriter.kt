package com.gidic.app

private class SrtLine(val start: Long, var end: Long, val text: String)

object SrtWriter {
    private val assOverride = Regex("\\{[^}]*\\}")
    private val assDrawing = Regex("\\{[^}]*\\\\p[1-9][^}]*\\}")
    private val vttSettings = Regex("^((vertical|line|position|size|align|region):\\S+\\s*)+$")
    private val vttTag = Regex("<(?!/?[ibu]>)[^>]*>")

    fun build(t: SubTrack): String {
        val lines = ArrayList<SrtLine>()
        for (c in t.cues) {
            val raw = String(c.data, Charsets.UTF_8)
            val text = clean(t, raw) ?: continue
            if (text.isBlank()) continue
            lines.add(SrtLine(c.startMs, if (c.durMs > 0) c.startMs + c.durMs else -1L, text))
        }
        if (lines.isEmpty()) return ""
        lines.sortBy { it.start }
        for (i in lines.indices) {
            val l = lines[i]
            if (l.end <= l.start) {
                val nextStart = if (i + 1 < lines.size) lines[i + 1].start else Long.MAX_VALUE
                l.end = minOf(l.start + 3000, if (nextStart > l.start) nextStart else l.start + 3000)
            }
        }
        val sb = StringBuilder()
        for ((i, l) in lines.withIndex()) {
            sb.append(i + 1).append('\n')
            sb.append(fmt(l.start)).append(" --> ").append(fmt(l.end)).append('\n')
            sb.append(l.text).append("\n\n")
        }
        return sb.toString()
    }

    private fun clean(t: SubTrack, raw: String): String? {
        var s = raw.replace("\r\n", "\n").replace('\r', '\n')
        if (t.isAss) {
            val parts = s.split(",", limit = 9)
            if (parts.size < 9) return null
            s = parts[8]
            if (assDrawing.containsMatchIn(s)) return null
            s = s.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            s = assOverride.replace(s, "")
        } else if (t.isVtt) {
            // Blok WebVTT di MKV/WebM bisa berformat "identifier\nsettings\npayload" (kosong = baris kosong):
            // buang baris kosong dan baris pengaturan (align:, position:, line:, size:, vertical:, region:) di awal.
            var ls = s.split("\n")
            if (t.codec == "S_TEXT/WEBVTT" && ls.size >= 3 && !ls[0].contains("-->")) ls = ls.drop(2)
            var k = 0
            while (k < ls.size && (ls[k].isBlank() || vttSettings.matches(ls[k].trim()))) k++
            s = ls.drop(k).joinToString("\n")
            s = vttTag.replace(s, "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        }
        return s.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun fmt(ms: Long): String {
        val v = if (ms < 0) 0L else ms
        val h = v / 3_600_000
        val m = (v / 60_000) % 60
        val s = (v / 1000) % 60
        val x = v % 1000
        return String.format("%02d:%02d:%02d,%03d", h, m, s, x)
    }
}
