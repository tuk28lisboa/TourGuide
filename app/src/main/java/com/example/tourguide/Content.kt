package com.example.tourguide

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipInputStream

data class MonumentPhoto(
    val file: File,
    /** Short label shown on top of the picture, e.g. "Interior". Empty means no label. */
    val caption: String
)

data class Monument(
    val id: String,
    val name: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    /** The monument is shown while the tablet is within this many metres of its spot. */
    val radiusMeters: Float,
    /** Hand-drawn outline (3+ corners). When present it is used instead of the circle. */
    val area: List<GeoPoint> = emptyList(),
    val photos: List<MonumentPhoto>
)

/** One mp3 file. The title is only used when the file has no title tag. */
data class AudioTrack(
    val file: File,
    val fallbackTitle: String
)

data class AudioTrigger(
    val id: String,
    /** Played one after another, in this order, as if they were one long song. */
    val tracks: List<AudioTrack>,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float,
    val area: List<GeoPoint> = emptyList()
)

/** A video ad: plays with sound in a bordered window every [everyMinutes] minutes, wherever the tablet is. */
data class VideoAd(
    val id: String,
    val file: File,
    val everyMinutes: Int
)

data class Content(
    val monuments: List<Monument>,
    val audioTriggers: List<AudioTrigger>,
    val videoAds: List<VideoAd> = emptyList(),
    /** Extra words for the live translator (Portuguese names to keep as they are), one per entry, optionally "word = what it means". */
    val glossary: List<String> = emptyList()
) {
    companion object {
        val EMPTY = Content(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Content is produced by the admin tool as a single content.zip. The person setting up the tablet
 * puts it in the tablet's normal Download folder (where a browser or messaging app saves it), or in
 * Documents/TourGuide. The app unpacks it on launch whenever there is a newer file, so the
 * tourist-facing app never needs an editing screen.
 *
 * Any file named like content*.zip is considered (so "content (1).zip" from a second download
 * works), newest first; a file that isn't a valid content pack is skipped. The app's own private
 * folder (Android/data/com.example.tourguide/files/) is also still checked, without any permission.
 */
object ContentRepository {
    private const val TAG = "ContentRepository"
    private const val PREFS = "content_import"
    private val ZIP_NAME = Regex("(?i)content.*\\.zip")

    private fun contentDir(context: Context) = File(context.filesDir, "content")

    /** True once a content pack has been installed in the app. */
    fun hasInstalled(context: Context): Boolean = File(contentDir(context), "content.json").isFile

    /**
     * Whether the app may read files in the shared Download/Documents folders. Android 11+ needs
     * "All files access" (granted once in Settings); older versions need the storage permission.
     */
    fun hasSharedStorageAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    @Suppress("DEPRECATION")
    private fun candidateZips(context: Context): List<File> {
        val dirs = mutableListOf<File>()
        context.getExternalFilesDir(null)?.let { dirs.add(it) }
        if (hasSharedStorageAccess(context)) {
            dirs.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
            dirs.add(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "TourGuide"))
        }
        return dirs
            .flatMap { dir -> dir.listFiles()?.toList() ?: emptyList() }
            .filter { it.isFile && ZIP_NAME.matches(it.name) }
            .sortedByDescending { it.lastModified() }
    }

    /** Returns true when a newer content pack was found and installed. */
    fun importIfNew(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val installedStamp = prefs.getString("stamp", null)
        for (zip in candidateZips(context)) {
            val stamp = "${zip.length()}-${zip.lastModified()}"
            // Newest first: reaching the file that is already installed means nothing newer works.
            if (stamp == installedStamp) return false
            if (install(context, zip)) {
                prefs.edit().putString("stamp", stamp).apply()
                return true
            }
        }
        return false
    }

    private fun install(context: Context, zip: File): Boolean {
        val tmp = File(context.filesDir, "content_tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        return try {
            unzip(zip, tmp)
            check(File(tmp, "content.json").isFile) { "content.json missing in zip" }
            val target = contentDir(context)
            target.deleteRecursively()
            check(tmp.renameTo(target)) { "could not install content" }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Skipping ${zip.name}: not a usable content pack", e)
            tmp.deleteRecursively()
            false
        }
    }

    private fun unzip(zip: File, dest: File) {
        val destPath = dest.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var entry = zin.nextEntry
            while (entry != null) {
                val out = File(dest, entry.name)
                check(out.canonicalPath.startsWith(destPath)) { "bad zip entry" }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
                zin.closeEntry()
                entry = zin.nextEntry
            }
        }
    }

    /** Optional "area": [[lat, lon], ...] with at least 3 corners; anything else means a plain circle. */
    private fun parseArea(o: org.json.JSONObject): List<GeoPoint> {
        val arr = o.optJSONArray("area") ?: return emptyList()
        val pts = ArrayList<GeoPoint>()
        for (i in 0 until arr.length()) {
            val p = arr.optJSONArray(i) ?: continue
            if (p.length() >= 2) pts.add(GeoPoint(p.optDouble(0), p.optDouble(1)))
        }
        return if (pts.size >= 3) pts else emptyList()
    }

    fun load(context: Context): Content {
        val dir = contentDir(context)
        val jsonFile = File(dir, "content.json")
        if (!jsonFile.isFile) return Content.EMPTY
        return try {
            val root = JSONObject(jsonFile.readText())

            val monuments = ArrayList<Monument>()
            val monArr = root.optJSONArray("monuments")
            if (monArr != null) {
                for (i in 0 until monArr.length()) {
                    val o = monArr.getJSONObject(i)
                    val photos = ArrayList<MonumentPhoto>()
                    val photoArr = o.optJSONArray("photos")
                    if (photoArr != null) {
                        for (j in 0 until photoArr.length()) {
                            // Each entry is {"file": "...", "caption": "..."}; a bare path string
                            // (older packs) is accepted too and simply has no caption.
                            val item = photoArr.get(j)
                            val path: String
                            val caption: String
                            if (item is JSONObject) {
                                path = item.optString("file")
                                caption = item.optString("caption").trim()
                            } else {
                                path = item.toString()
                                caption = ""
                            }
                            val f = File(dir, path)
                            if (path.isNotBlank() && f.isFile) photos.add(MonumentPhoto(f, caption))
                        }
                    }
                    monuments.add(
                        Monument(
                            id = o.getString("id"),
                            name = o.optString("name"),
                            description = o.optString("description"),
                            latitude = o.getDouble("latitude"),
                            longitude = o.getDouble("longitude"),
                            radiusMeters = o.optDouble("radiusMeters", 50.0).toFloat().coerceAtLeast(1f),
                            area = parseArea(o),
                            photos = photos
                        )
                    )
                }
            }

            val triggers = ArrayList<AudioTrigger>()
            val audioArr = root.optJSONArray("audioTriggers")
            if (audioArr != null) {
                for (i in 0 until audioArr.length()) {
                    val o = audioArr.getJSONObject(i)
                    val tracks = ArrayList<AudioTrack>()
                    val trackArr = o.optJSONArray("tracks")
                    if (trackArr != null) {
                        for (j in 0 until trackArr.length()) {
                            val t = trackArr.getJSONObject(j)
                            val f = File(dir, t.optString("file"))
                            if (f.isFile) tracks.add(AudioTrack(f, t.optString("title").ifBlank { f.nameWithoutExtension }))
                        }
                    } else {
                        // Older packs have a single "file" per audio spot.
                        val f = File(dir, o.optString("file"))
                        if (f.isFile) tracks.add(AudioTrack(f, o.optString("title").ifBlank { f.nameWithoutExtension }))
                    }
                    if (tracks.isEmpty()) continue
                    triggers.add(
                        AudioTrigger(
                            id = o.getString("id"),
                            tracks = tracks,
                            latitude = o.getDouble("latitude"),
                            longitude = o.getDouble("longitude"),
                            radiusMeters = o.getDouble("radiusMeters").toFloat(),
                            area = parseArea(o)
                        )
                    )
                }
            }
            val ads = ArrayList<VideoAd>()
            val adArr = root.optJSONArray("videoAds")
            if (adArr != null) {
                for (i in 0 until adArr.length()) {
                    val o = adArr.getJSONObject(i)
                    val f = File(dir, o.optString("file"))
                    if (!f.isFile) continue
                    ads.add(
                        VideoAd(
                            id = o.getString("id"),
                            file = f,
                            everyMinutes = o.optInt("everyMinutes", 10).coerceAtLeast(1)
                        )
                    )
                }
            }
            val glossary = ArrayList<String>()
            val glossaryArr = root.optJSONArray("glossary")
            if (glossaryArr != null) {
                for (i in 0 until glossaryArr.length()) {
                    val line = glossaryArr.optString(i).trim()
                    if (line.isNotEmpty()) glossary.add(line)
                }
            }
            Content(monuments, triggers, ads, glossary)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read content.json", e)
            Content.EMPTY
        }
    }
}
