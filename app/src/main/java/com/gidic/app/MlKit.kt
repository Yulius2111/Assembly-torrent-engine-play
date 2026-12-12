package com.gidic.app

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File

/** Google ML Kit On-Device Translation (Inggris -> Indonesia) + pengelolaan model unduhan. Diambil dari Kamus 3. */
object MlKit {
    val EN: String = TranslateLanguage.ENGLISH
    val ID: String = TranslateLanguage.INDONESIAN

    private var translator: Translator? = null

    private fun client(): Translator = synchronized(this) {
        translator ?: Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(EN).setTargetLanguage(ID).build()
        ).also { translator = it }
    }

    /** Terjemahkan teks Inggris -> Indonesia. Callback di main thread: (hasil, error). */
    fun translate(q: String, cb: (String?, String?) -> Unit) {
        try {
            client().translate(q)
                .addOnSuccessListener { cb(it, null) }
                .addOnFailureListener { cb(null, "Model terjemahan belum diunduh. Buka Pengaturan > Terjemahan offline.") }
        } catch (e: Exception) {
            cb(null, "Terjemahan gagal: ${e.message ?: "tidak diketahui"}")
        }
    }

    // ---------- pengelolaan model (callback di main thread) ----------

    private fun model(lang: String) = TranslateRemoteModel.Builder(lang).build()

    fun isDownloaded(lang: String, cb: (Boolean) -> Unit) {
        RemoteModelManager.getInstance().isModelDownloaded(model(lang))
            .addOnSuccessListener { cb(it) }
            .addOnFailureListener { cb(false) }
    }

    /** cb(null) = sukses, selain itu pesan error. */
    fun download(lang: String, wifiOnly: Boolean, cb: (String?) -> Unit) {
        val cond = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
        RemoteModelManager.getInstance().download(model(lang), cond)
            .addOnSuccessListener { cb(null) }
            .addOnFailureListener { cb(it.message ?: "gagal") }
    }

    fun delete(lang: String, cb: (String?) -> Unit) {
        RemoteModelManager.getInstance().deleteDownloadedModel(model(lang))
            .addOnSuccessListener { cb(null) }
            .addOnFailureListener { cb(it.message ?: "gagal") }
    }

    // ---------- ukuran di penyimpanan ----------

    private fun isModel(f: File): Boolean {
        val p = f.path.lowercase()
        return "translate" in p || "mlkit" in p
    }

    private fun modelFiles(ctx: Context): List<File> {
        val out = ArrayList<File>()
        for (root in listOf(ctx.noBackupFilesDir, ctx.filesDir, ctx.cacheDir)) {
            root.walkTopDown().filter { it.isFile && isModel(it) }.forEach { out.add(it) }
        }
        return out
    }

    /** Ukuran model satu bahasa (byte); 0 kalau tidak bisa dipastikan. */
    fun sizeOf(ctx: Context, lang: String): Long {
        val l = lang.lowercase()
        return modelFiles(ctx).filter { f ->
            f.path.lowercase().split('/').any { it == l || it.startsWith("$l-") || it.startsWith("${l}_") || it.endsWith("_$l") }
        }.sumOf { it.length() }
    }

    /** Total semua berkas model ML Kit (byte). */
    fun totalSize(ctx: Context): Long = modelFiles(ctx).sumOf { it.length() }
}
