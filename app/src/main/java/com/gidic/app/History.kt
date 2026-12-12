package com.gidic.app

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Entry(val word: String, val meaning: String)

class History(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("kataklik", Context.MODE_PRIVATE)
    val items = mutableStateListOf<Entry>()

    init {
        try {
            val arr = JSONArray(prefs.getString("wordHistory", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val w = o.optString("word"); val m = o.optString("meaning")
                if (w.isNotEmpty() && m.isNotEmpty()) items.add(Entry(w, m))
            }
        } catch (_: Exception) {}
    }

    fun save(word: String, meaning: String) {
        if (word.isEmpty() || meaning.isEmpty()) return
        val idx = items.indexOfFirst { it.word.lowercase() == word.lowercase() }
        if (idx >= 0) items[idx] = Entry(word, meaning) else items.add(Entry(word, meaning))
        persist()
    }

    fun clear() { items.clear(); persist() }

    fun remove(word: String) {
        items.removeAll { it.word.lowercase() == word.lowercase() }
        persist()
    }

    private fun persist() {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("word", it.word).put("meaning", it.meaning)) }
        prefs.edit().putString("wordHistory", arr.toString()).apply()
    }
}

object Xlsx {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    fun build(rows: List<Entry>): ByteArray {
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val sb = StringBuilder()
        rows.forEachIndexed { i, e ->
            val r = i + 1
            sb.append("<row r=\"$r\"><c r=\"A$r\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(e.word)}</t></is></c>")
            sb.append("<c r=\"B$r\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(e.meaning)}</t></is></c></row>")
        }
        val files = listOf(
            "[Content_Types].xml" to head + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>",
            "_rels/.rels" to head + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to head + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"KataKlik\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to head + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to head + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>$sb</sheetData></worksheet>"
        )
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((name, data) in files) {
                z.putNextEntry(ZipEntry(name)); z.write(data.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
