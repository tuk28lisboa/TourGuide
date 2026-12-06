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

    fun load(lang: Lang): Map<String, String> {
        val f = cacheFile(lang)
        if (!f.isFile) return emptyMap()
        return try {
            val o = JSONObject(f.readText())
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun save(lang: Lang, map: Map<String, String>) {
        try {
            val tmp = File(cacheFile(lang).path + ".part")
            tmp.writeText(JSONObject(map).toString())
            tmp.renameTo(cacheFile(lang))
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
    }
}
