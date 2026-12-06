package com.example.tourguide

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps the tablet's content up to date over the internet.
 *
 * The admin page's "Publish to tablet" button stores the content as separate files on the "content"
 * branch of the GitHub repository: a small content.json list plus one file per photo, song and video,
 * each named after a fingerprint of its contents. Here the app downloads content.json, fetches only the
 * files it does not have yet, and then switches to the new list. Old files that are no longer used
 * are deleted. Without internet, or if anything fails, the content already on the tablet stays in use.
 */
object ContentSync {
    private const val TAG = "ContentSync"

    // Where the admin page publishes. Change these if the repository is ever renamed.
    private const val OWNER = "tuk28lisboa"
    private const val REPO = "tourguide"
    private const val BRANCH = "content"

    private fun url(path: String) = "https://raw.githubusercontent.com/$OWNER/$REPO/$BRANCH/$path"

    private fun contentDir(context: Context) = File(context.filesDir, "content")

    private fun open(address: String): HttpURLConnection {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("Cache-Control", "no-cache")
        return c
    }

    /** All files named by a content.json (photos, tracks, videos), as paths like "media/abc.jpg". */
    private fun referencedFiles(root: JSONObject): Set<String> {
        val out = LinkedHashSet<String>()
        root.optJSONArray("monuments")?.let { arr ->
            for (i in 0 until arr.length()) {
                val photos = arr.getJSONObject(i).optJSONArray("photos") ?: continue
                for (j in 0 until photos.length()) {
                    val p = photos.get(j)
                    out += if (p is JSONObject) p.optString("file") else p.toString()
                }
            }
        }
        root.optJSONArray("audioTriggers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tracks = o.optJSONArray("tracks")
                if (tracks != null) {
                    for (j in 0 until tracks.length()) out += tracks.getJSONObject(j).optString("file")
                } else out += o.optString("file")
            }
        }
        root.optJSONArray("videoAds")?.let { arr ->
            for (i in 0 until arr.length()) out += arr.getJSONObject(i).optString("file")
        }
        out.removeAll { it.isBlank() }
        return out
    }

    /**
     * Checks for newer content and installs it. Returns true when the installed content changed.
     * [onProgress] is called with (files done, files to fetch) while downloading. Blocking: call off the main thread.
     */
    fun syncIfNeeded(context: Context, onProgress: (Int, Int) -> Unit): Boolean {
        return try {
            // The "?t=" query defeats GitHub's 5-minute cache. Null = nothing published yet, or offline.
            val manifestText = fetchText(url("content.json") + "?t=" + System.currentTimeMillis()) ?: return false
            val root = JSONObject(manifestText) // throws if it is not valid
            val dir = contentDir(context)
            val localJson = File(dir, "content.json")
            val files = referencedFiles(root)

            val missing = files.filter { !File(dir, it).isFile }
            val sameList = localJson.isFile && localJson.readText() == manifestText
            if (sameList && missing.isEmpty()) return false

            var done = 0
            onProgress(0, missing.size)
            for (path in missing) {
                download(url(path), File(dir, path))
                done++
                onProgress(done, missing.size)
            }

            // Switch to the new list only now that every file it needs is on the tablet.
            val tmp = File(dir, "content.json.part")
            tmp.writeText(manifestText)
            if (!tmp.renameTo(localJson)) { localJson.delete(); check(tmp.renameTo(localJson)) { "could not install content.json" } }

            // Tidy up: delete media that the new list no longer uses.
            val keep = files.map { File(dir, it).canonicalPath }.toSet()
            File(dir, "media").listFiles()?.forEach { if (it.canonicalPath !in keep) it.delete() }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Content update skipped: ${e.message}")
            false
        }
    }

    private fun fetchText(address: String): String? {
        val c = open(address)
        return try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    /** Downloads to a ".part" file first, so an interrupted download never leaves a half file behind under the real name. */
    private fun download(address: String, target: File) {
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        val c = open(address)
        c.readTimeout = 60_000
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode} for ${target.name}" }
            c.inputStream.use { input -> part.outputStream().use { input.copyTo(it, 64 * 1024) } }
            check(part.renameTo(target)) { "could not save ${target.name}" }
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }
}
