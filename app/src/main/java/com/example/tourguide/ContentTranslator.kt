package com.example.tourguide

import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Translates the tour's own texts (descriptions and photo captions, written in English) on the tablet
 * with Google's offline translator (ML Kit). Each language needs a one-time model download (about 30 MB)
 * while the tablet is online; after that it works without internet. Finished translations are kept in a
 * file per language, so a text is translated only once.
 */
class ContentTranslator(private val context: Context) {
    private fun cacheFile(lang: Lang) = File(context.filesDir, "translations_${lang.code}.json")

    private fun curatedFile(lang: Lang) = File(context.filesDir, "curated_${lang.code}.json")

    private fun readMap(f: File): Map<String, String> {
        if (!f.isFile) return emptyMap()
        return try {
            val o = JSONObject(f.readText())
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) {
            Log.w(TAG, "Could not read ${f.name}: ${e.message}")
            emptyMap()
        }
    }

    /** The machine translations, overridden by the carefully made ones (downloaded from the "translations" branch) where those exist. */
    fun load(lang: Lang): Map<String, String> = readMap(cacheFile(lang)) + readMap(curatedFile(lang))

    /**
     * Downloads the carefully made translations for [lang] (file "<code>.json" on the "translations" branch,
     * English text -> translated text). Returns true if new ones were stored. Blocking: call off the main thread.
     */
    fun fetchCurated(lang: Lang): Boolean {
        val address = "https://raw.githubusercontent.com/$OWNER/$REPO/$BRANCH/${lang.code}.json?t=${System.currentTimeMillis()}"
        return try {
            val c = URL(address).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Cache-Control", "no-cache")
            try {
                if (c.responseCode != 200) return false
                val text = c.inputStream.bufferedReader().use { it.readText() }
                JSONObject(text) // throws if it is not valid
                val f = curatedFile(lang)
                if (f.isFile && f.readText() == text) return false
                val tmp = File(f.path + ".part")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) { "could not save curated file" } }
                true
            } finally {
                c.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Curated translations not fetched: ${e.message}")
            false
        }
    }

    private fun save(lang: Lang, map: Map<String, String>) {
        try {
            val tmp = File(cacheFile(lang).path + ".part")
            tmp.writeText(JSONObject(map).toString())
            if (!tmp.renameTo(cacheFile(lang))) { cacheFile(lang).delete(); check(tmp.renameTo(cacheFile(lang))) { "rename failed" } }
        } catch (e: Exception) {
            Log.w(TAG, "Could not save translations: ${e.message}")
        }
    }

    /**
     * Translates every text in [texts] that [have] does not contain yet. [onStatus] gets "Downloading..." /
     * progress text, [onTranslated] the new map after each text. Returns false if it could not finish (e.g. offline).
     */
    suspend fun translateMissing(
        lang: Lang,
        texts: List<String>,
        have: Map<String, String>,
        onStatus: (String?) -> Unit,
        onTranslated: (Map<String, String>) -> Unit
    ): Boolean {
        val code = lang.mlKitCode ?: return true
        val todo = texts.filter { it !in have }
        if (todo.isEmpty()) return true
        val translator = Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(code)
                .build()
        )
        val result = HashMap(have)
        return try {
            onStatus("Downloading ${lang.label}…")
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            todo.forEachIndexed { i, text ->
                onStatus("Translating ${i + 1} of ${todo.size}…")
                // Paragraph by paragraph, which keeps the layout and the translator's quality up.
                val parts = ArrayList<String>()
                for (line in text.split("\n")) parts += if (line.isBlank()) line else translator.translate(line).await()
                result[text] = parts.joinToString("\n")
                onTranslated(HashMap(result))
            }
            save(lang, result)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Translation to ${lang.label} stopped: ${e.message}")
            save(lang, result) // keep what was finished
            false
        } finally {
            onStatus(null)
            translator.close()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }

    private companion object {
        const val TAG = "ContentTranslator"
        const val OWNER = "tuk28lisboa"
        const val REPO = "tourguide"
        const val BRANCH = "translations"
    }
}
