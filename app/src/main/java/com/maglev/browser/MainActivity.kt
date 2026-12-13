package com.maglev.browser

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.maglev.engine.browser.MaglevBrowserView
import expo.modules.kotlin.AppContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var browser: MaglevBrowserView
    private lateinit var address: EditText
    private lateinit var bar: LinearLayout
    private lateinit var star: TextView
    private val prefs by lazy { getSharedPreferences("shell", MODE_PRIVATE) }
    private var canBack = false
    private var curUrl = ""
    private var curTitle = ""
    private val home = "https://www.google.com/"
    private var barHeight = 0
    private var barShown = true
    private var barAnim: ValueAnimator? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        browser = MaglevBrowserView(this, AppContext(this))
        browser.orientation = LinearLayout.VERTICAL
        browser.onEvent = { name, data -> runOnUiThread { event(name, data as? Map<*, *>) } }

        address = EditText(this).apply {
            hint = "Cari atau ketik alamat"
            setSingleLine()
            setSelectAllOnFocus(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply { setColor(0xFF2B2B2B.toInt()); cornerRadius = dp(20).toFloat() }
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> browser.loadTyped(toUrl(text.toString())); clearFocus(); true }
        }
        fun icon(label: String, click: () -> Unit, long: (() -> Unit)? = null) = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setOnClickListener { click() }
            if (long != null) setOnLongClickListener { long(); true }
        }
        star = icon("☆", { bookmarkMenu() })
        val homeBtn = icon("⌂", { browser.loadTyped(home) }, { settings() })

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF161616.toInt())
            setPadding(dp(8), dp(4), dp(4), dp(4))
            addView(address, LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(star, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(homeBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        barHeight = dp(52)

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(bar, LinearLayout.LayoutParams(-1, barHeight))
            addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        })

        browser.onScrollDelta = { dy, y ->
            runOnUiThread {
                when {
                    y <= 0 || dy < -6 -> showBar(true)
                    dy > 6 && !address.hasFocus() -> showBar(false)
                }
            }
        }

        browser.setTabId("main")
        apply()
        browser.setActive(true)
        browser.setUrlSource("link")
        browser.setUrl(intent?.dataString ?: home)
        browser.applyProps()
    }

    /** Bar atas naik keluar layar saat digulir turun, muncul lagi saat digulir naik. */
    private fun showBar(show: Boolean) {
        if (show == barShown) return
        barShown = show
        barAnim?.cancel()
        val lp = bar.layoutParams as LinearLayout.LayoutParams
        val from = lp.topMargin
        val to = if (show) 0 else -barHeight
        barAnim = ValueAnimator.ofInt(from, to).apply {
            duration = 180
            addUpdateListener { lp.topMargin = it.animatedValue as Int; bar.layoutParams = lp }
            start()
        }
    }

    private fun apply() {
        browser.setAdBlock(prefs.getBoolean("ads", true))
        browser.setBlockVideo(prefs.getBoolean("mp4", true))
        browser.setPopupPolicy("block")
        browser.setBlockThirdPartyCookies(true)
        browser.setHttpsFirst(true)
    }

    private fun event(name: String, data: Map<*, *>?) {
        val url = data?.get("url") as? String ?: return
        if (name == "onPage") {
            canBack = data["canGoBack"] == true
            curUrl = url
            curTitle = (data["title"] as? String)?.takeIf { it.isNotBlank() } ?: url
            if (!address.hasFocus()) address.setText(url)
            refreshStar()
        }
        if (name == "onBlockedPage") AlertDialog.Builder(this).setTitle("Halaman diblokir").setMessage(url)
            .setPositiveButton("Tetap buka") { _, _ -> browser.openAnyway(url) }
            .setNegativeButton("Tutup", null).show()
    }

    // ---- Bookmark ----
    private fun loadBookmarks(): JSONArray = try { JSONArray(prefs.getString("bookmarks", "[]")) } catch (_: Exception) { JSONArray() }
    private fun saveBookmarks(a: JSONArray) = prefs.edit().putString("bookmarks", a.toString()).apply()
    private fun isBookmarked(url: String): Boolean {
        val a = loadBookmarks()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("url") == url) return true
        return false
    }
    private fun refreshStar() { star.text = if (isBookmarked(curUrl)) "★" else "☆" }

    private fun bookmarkMenu() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val scroll = ScrollView(this).apply { addView(col) }
        val dialog = AlertDialog.Builder(this).setView(scroll).create()
        fun rebuild() {
            col.removeAllViews()
            col.addView(TextView(this).apply {
                text = "＋  Simpan halaman ini"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(Color.WHITE)
                setPadding(dp(12), dp(14), dp(12), dp(14))
                setOnClickListener {
                    if (curUrl.isBlank()) return@setOnClickListener
                    if (isBookmarked(curUrl)) Toast.makeText(context, "Sudah tersimpan", Toast.LENGTH_SHORT).show()
                    else {
                        val a = loadBookmarks()
                        a.put(JSONObject().put("title", curTitle).put("url", curUrl))
                        saveBookmarks(a)
                        refreshStar()
                        Toast.makeText(context, "Tersimpan", Toast.LENGTH_SHORT).show()
                        rebuild()
                    }
                }
            })
            val a = loadBookmarks()
            if (a.length() == 0) col.addView(TextView(this).apply {
                text = "Belum ada bookmark"; setTextColor(Color.GRAY); setPadding(dp(12), dp(10), dp(12), dp(10))
            })
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(TextView(this).apply {
                    text = o.optString("title").ifBlank { o.optString("url") }
                    setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(Color.WHITE)
                    setPadding(dp(12), dp(12), dp(8), dp(12))
                    setOnClickListener { browser.loadTyped(o.optString("url")); dialog.dismiss() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply {
                    text = "🗑"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); gravity = Gravity.CENTER
                    setOnClickListener {
                        val cur = loadBookmarks(); val out = JSONArray()
                        for (j in 0 until cur.length()) if (j != i) out.put(cur.getJSONObject(j))
                        saveBookmarks(out); refreshStar(); rebuild()
                    }
                }, LinearLayout.LayoutParams(dp(48), dp(44)))
                col.addView(row)
            }
        }
        rebuild()
        dialog.show()
    }

    private fun toUrl(input: String): String {
        val t = input.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            '.' in t && ' ' !in t -> "https://$t"
            else -> "https://www.google.com/search?q=" + Uri.encode(t)
        }
    }

    /** Setelan: tekan lama tombol ⌂. */
    private fun settings() {
        val keys = arrayOf("ads", "mp4")
        AlertDialog.Builder(this).setTitle("Setelan")
            .setMultiChoiceItems(arrayOf("Blokir iklan", "Blokir video MP4"),
                BooleanArray(2) { prefs.getBoolean(keys[it], true) }) { _, i, v -> prefs.edit().putBoolean(keys[i], v).apply() }
            .setPositiveButton("Terapkan") { _, _ -> apply(); browser.reload() }
            .show()
    }

    override fun onDestroy() {
        browser.destroyBrowser()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (canBack) browser.goBack() else super.onBackPressed()
    }
}
