package com.example.tourguide

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NowPlaying(val title: String, val artist: String, val year: String, val cover: Bitmap?)

data class TourState(
    val loaded: Boolean = false,
    val hasContent: Boolean = false,
    /** While new content is being downloaded: progress such as "3 / 12". */
    val syncStatus: String? = null,
    /** The language chosen on the tablet (English is the tour's original). */
    val language: Lang = Lang.EN,
    /** Translations of the tour's descriptions and captions into [language], keyed by the English text. */
    val translations: Map<String, String> = emptyMap(),
    /** While a language is being downloaded or the tour translated, e.g. "Translating 3 of 12…". */
    val i18nStatus: String? = null,
    val locationAllowed: Boolean = true,
    /** False when Location is switched off in the tablet's quick settings. */
    val locationOn: Boolean = true,
    val monument: Monument? = null,
    /** True once the first location has arrived, so we can tell "searching" from "between stops". */
    val hasFix: Boolean = false,
    val nowPlaying: NowPlaying? = null,
    /** Which screen is open: the normal GPS-driven one, or one opened with the faint corner buttons. */
    val screen: Screen = Screen.Main,
    /** Every monument, alphabetically, for the list screen. */
    val monuments: List<Monument> = emptyList(),
    /** Whether any song is on file (the music player button is hidden otherwise). */
    val hasSongs: Boolean = false,
    /** The current song (music player or location song) is paused by hand. */
    val paused: Boolean = false,
    /** The live translator is listening to the guide (off by default). */
    val translatorOn: Boolean = false,
    val translator: TranslatorSettings = TranslatorSettings(),
    /** The latest translated sentence, shown as subtitles (when switched on in the settings). */
    val subtitle: String? = null,
    /** A problem with the translator (no internet, no credit...), for the owner. */
    val translatorMessage: String? = null,
    /** Tokens the translator has used since the counter was last reset (for the cost estimate). */
    val usageInput: Long = 0,
    val usageOutput: Long = 0
)

sealed interface Screen {
    /** The normal screen: the monument for the tablet's location (or the review request), plus its song. */
    data object Main : Screen
    /** "Did you enjoy the tour?" with the QR code, opened by hand (the location's song is stopped meanwhile). */
    data object EndOfTour : Screen
    /** All monuments, alphabetically. */
    data object MonumentList : Screen
    /** Menu to switch the language. */
    data object Language : Screen
    /** Settings of the live translator. */
    data object TranslatorSettingsScreen : Screen
    /** One monument picked from the list, shown regardless of location. */
    data class MonumentDetail(val monument: Monument) : Screen
    /** All songs in shuffle, with the "What are we listening to?" card almost full screen. */
    data object Player : Screen
    /** A video ad, playing with sound in a bordered window; started by its timer. */
    data class Ad(val ad: VideoAd) : Screen
}

class TourViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(TourState())
    val state: StateFlow<TourState> = _state

    private var content = Content.EMPTY
    private var lastLocation: Location? = null
    private var lastGpsAt = 0L
    private var locating = false

    // Audio zones the tourist is currently inside. A zone only triggers again after leaving it.
    private val insideZones = mutableSetOf<String>()
    // Monument circles the tablet is currently inside.
    private val insideMonuments = mutableSetOf<String>()
    // Video ads: each has a counter (when it last ran, or when the app started) that decides when it is due.
    private val adClock = mutableMapOf<String, Long>() // ad id -> SystemClock.elapsedRealtime() when its counter restarted
    private var foreground = false
    private var adStarting = false
    // A location song that was faded out for an ad and is waiting to be faded back in afterwards.
    private var songHeld = false
    private var fadeJob: Job? = null
    private var player: MediaPlayer? = null
    private var playJob: Job? = null
    // Id of the audio trigger whose track is playing (or about to), so it can be stopped on leaving its circle.
    private var playingId: String? = null
    private var playingIndex = 0 // which track of that spot is playing

    // Music player screen: all songs in shuffle. While it is open the location-based audio is paused.
    private var shuffleActive = false
    private val shuffleQueue = ArrayDeque<AudioTrack>()
    private var lastShuffled: AudioTrack? = null
    private var shuffleFailures = 0

    init {
        // Checks once a second whether a video ad is due and allowed to play (no GPS needed).
        viewModelScope.launch {
            var seconds = 0
            while (true) {
                delay(1000)
                checkAds()
                updateTranslatorRest()
                // While the app is on screen, look for newly published content every 10 minutes.
                if (foreground && ++seconds % 600 == 0) { syncContent(); ensureTranslations(); prefetchCuratedTranslations() }
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            onLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {
        }

        override fun onProviderEnabled(provider: String) {
            refreshLocationOn()
        }

        override fun onProviderDisabled(provider: String) {
            refreshLocationOn()
        }
    }

    // ------------------------------------------------------- live translator

    // 1 = music at its normal volume; lower while a translation is spoken.
    private var duck = 1f
    private val leveler = MusicLeveler()
    private var duckJob: Job? = null
    private var unduckJob: Job? = null

    private val liveTranslator = LiveTranslator(
        app, viewModelScope,
        target = { _state.value.language },
        settings = { _state.value.translator },
        placeNames = { content.monuments.map { it.name } + content.glossary },
        events = object : LiveTranslator.Events {
            override fun subtitle(text: String?) { _state.update { it.copy(subtitle = text) } }
            override fun speaking(on: Boolean) { onTranslationSpeaking(on) }
            override fun problem(message: String?) { showTranslatorMessage(message) }
            override fun usage(inputTokens: Int, outputTokens: Int) { addTranslatorUsage(inputTokens, outputTokens) }
        }
    )

    init {
        val p = app.getSharedPreferences("tourguide", Context.MODE_PRIVATE)
        val saved = TranslatorSettings(
            subtitles = p.getBoolean("tr_subtitles", false),
            musicVolume = p.getFloat("tr_music", 1f),
            playerVolume = p.getFloat("tr_player", p.getFloat("tr_music", 1f)),
            leveling = p.getFloat("music_level", 0.5f),
            voiceVolume = p.getFloat("tr_voice", 1f),
            voiceBoostDb = p.getFloat("tr_boost", 8f),
            duckLevel = p.getFloat("tr_duck", 0.25f),
            pauseMs = p.getInt("tr_pause", 1200),
            sourcePortuguese = p.getBoolean("tr_pt", false),
            sunMode = p.getBoolean("sun_mode", false)
        )
        SunMode.on = saved.sunMode
        _state.update { it.copy(translator = saved, usageInput = p.getLong("tr_in", 0L), usageOutput = p.getLong("tr_out", 0L)) }
    }

    private fun addTranslatorUsage(input: Int, output: Int) {
        val s = _state.updateAndGet { it.copy(usageInput = it.usageInput + input, usageOutput = it.usageOutput + output) }
        getApplication<Application>().getSharedPreferences("tourguide", Context.MODE_PRIVATE).edit()
            .putLong("tr_in", s.usageInput).putLong("tr_out", s.usageOutput).apply()
    }

    fun resetTranslatorUsage() {
        _state.update { it.copy(usageInput = 0, usageOutput = 0) }
        getApplication<Application>().getSharedPreferences("tourguide", Context.MODE_PRIVATE).edit()
            .putLong("tr_in", 0L).putLong("tr_out", 0L).apply()
    }

    /** The volume a song's own fade (0..1) is multiplied by: the volume setting (tour songs or music player), lowered while a translation is spoken. */
    private fun gain(): Float {
        val s = _state.value.translator
        return (if (shuffleActive) s.playerVolume else s.musicVolume) * duck
    }

    /** Sets a song's volume from its fade level [v] (0..1), taking the music volume setting and the dip into account. */
    private fun setVol(p: MediaPlayer, v: Float) {
        val g = (v * gain()).coerceIn(0f, 1f)
        // With the music leveling on, the volume is applied after it (inside the effect); otherwise on the player.
        if (leveler.setGain(p, g)) p.setVolume(1f, 1f) else p.setVolume(g, g)
    }

    /** A song that is playing steadily follows changes of the music volume or the dip at once. */
    private fun applyGainNow() {
        val p = player ?: return
        if (!isPlayingSafe(p)) return
        try { setVol(p, 1f) } catch (_: Exception) { /* already stopped or released: nothing to do */ }
    }

    private fun duckTo(target: Float) {
        duckJob?.cancel()
        duckJob = viewModelScope.launch {
            val steps = 8
            for (i in 0 until steps) {
                duck += (target - duck) / (steps - i)
                applyGainNow()
                delay(40)
            }
            duck = target
            applyGainNow()
        }
    }

    private fun onTranslationSpeaking(on: Boolean) {
        unduckJob?.cancel()
        if (on) {
            duckTo(_state.value.translator.duckLevel)
        } else {
            unduckJob = viewModelScope.launch {
                delay(600) // stays low between two sentences that follow each other
                duckTo(1f)
            }
        }
    }

    /** The microphone rests while a video ad runs (ads have their own sound). Songs do not stop the translator: the guide talks over the music. */
    private fun updateTranslatorRest() {
        if (!_state.value.translatorOn) return
        liveTranslator.setSongPause(_state.value.screen is Screen.Ad)
    }

    fun setTranslator(on: Boolean) {
        if (on == _state.value.translatorOn) return
        _state.update { it.copy(translatorOn = on, subtitle = null, translatorMessage = null) }
        if (on) {
            if (!liveTranslator.start()) _state.update { it.copy(translatorOn = false) }
        } else {
            liveTranslator.stop()
            unduckJob?.cancel()
            duckTo(1f)
        }
    }

    private var messageJob: Job? = null

    /** Shows a short message for the owner at the bottom left; it disappears by itself after 10 seconds. */
    fun showTranslatorMessage(message: String?) {
        _state.update { it.copy(translatorMessage = message) }
        messageJob?.cancel()
        if (message == null) return
        messageJob = viewModelScope.launch {
            delay(10_000)
            _state.update { if (it.translatorMessage == message) it.copy(translatorMessage = null) else it }
        }
    }

    fun updateTranslatorSettings(s: TranslatorSettings) {
        val old = _state.value.translator
        getApplication<Application>().getSharedPreferences("tourguide", Context.MODE_PRIVATE).edit()
            .putBoolean("tr_subtitles", s.subtitles)
            .putFloat("tr_music", s.musicVolume)
            .putFloat("tr_player", s.playerVolume)
            .putFloat("music_level", s.leveling)
            .putFloat("tr_voice", s.voiceVolume)
            .putFloat("tr_boost", s.voiceBoostDb)
            .putFloat("tr_duck", s.duckLevel)
            .putInt("tr_pause", s.pauseMs)
            .putBoolean("tr_pt", s.sourcePortuguese)
            .putBoolean("sun_mode", s.sunMode)
            .apply()
        SunMode.on = s.sunMode
        _state.update { it.copy(translator = s) }
        if (old.leveling != s.leveling) player?.let { leveler.attach(it, s.leveling) }
        applyGainNow()
        if (old.sourcePortuguese != s.sourcePortuguese || old.pauseMs != s.pauseMs) liveTranslator.restart()
    }

    // --------------------------------------------------------------- language

    private val translator = ContentTranslator(app)
    private var translateJob: Job? = null

    init {
        val saved = Lang.fromCode(app.getSharedPreferences("tourguide", Context.MODE_PRIVATE).getString("language", null))
        _state.update { it.copy(language = saved, translations = if (saved == Lang.EN) emptyMap() else translator.load(saved)) }
    }

    fun setLanguage(lang: Lang) {
        getApplication<Application>().getSharedPreferences("tourguide", Context.MODE_PRIVATE).edit().putString("language", lang.code).apply()
        translateJob?.cancel()
        _state.update { it.copy(language = lang, translations = if (lang == Lang.EN) emptyMap() else translator.load(lang), i18nStatus = null) }
        ensureTranslations()
    }

    private var prefetchJob: Job? = null
    private var lastPrefetchAt = 0L

    /**
     * Downloads the carefully made translations of EVERY language (small files), so that after an update the
     * tablet only has to be online once, without anyone switching through the languages. Does nothing offline.
     */
    fun prefetchCuratedTranslations() {
        if (prefetchJob?.isActive == true) return
        // The tablet often shares a phone's hotspot, so don't re-download ten files more than once an hour.
        val now = SystemClock.elapsedRealtime()
        if (lastPrefetchAt != 0L && now - lastPrefetchAt < 3_600_000L) return
        lastPrefetchAt = now
        prefetchJob = viewModelScope.launch {
            val current = _state.value.language
            var currentChanged = false
            for (lang in Lang.entries) {
                if (lang == Lang.EN) continue
                val changed = withContext(Dispatchers.IO) { translator.fetchCurated(lang) }
                if (changed && lang == current) currentChanged = true
            }
            if (currentChanged) _state.update { if (it.language == current) it.copy(translations = translator.load(current)) else it }
        }
    }

    /** Translates descriptions and captions that have no translation yet into the chosen language (needs internet once per language). */
    fun ensureTranslations() {
        val lang = _state.value.language
        if (lang == Lang.EN || translateJob?.isActive == true) return
        translateJob = viewModelScope.launch {
            // First the carefully made translations, if any were published; they beat the machine ones.
            if (withContext(Dispatchers.IO) { translator.fetchCurated(lang) }) {
                _state.update { if (it.language == lang) it.copy(translations = translator.load(lang)) else it }
            }
            val texts = content.monuments
                .flatMap { m -> listOf(m.description) + m.photos.map { it.caption } }
                .filter { it.isNotBlank() }.distinct()
            if (texts.all { it in _state.value.translations }) return@launch
            val ok = translator.translateMissing(
                lang, texts, _state.value.translations,
                onStatus = { s -> _state.update { it.copy(i18nStatus = s) } },
                onTranslated = { map -> _state.update { if (it.language == lang) it.copy(translations = map) else it } }
            )
            if (!ok) {
                _state.update { it.copy(i18nStatus = "The translation will finish once this device is online") }
                delay(8000)
                _state.update { it.copy(i18nStatus = null) }
            }
        }
    }

    // ---------------------------------------------------------------- content

    private var syncJob: kotlinx.coroutines.Job? = null
    private var lastSyncAttempt = 0L

    /** Downloads content published from the admin page, if there is any newer. Safe to call often. */
    fun syncContent(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (syncJob?.isActive == true) return
        if (!force && lastSyncAttempt != 0L && now - lastSyncAttempt < 60_000) return
        lastSyncAttempt = now
        val ctx = getApplication<Application>()
        syncJob = viewModelScope.launch {
            val changed = withContext(Dispatchers.IO) {
                ContentSync.syncIfNeeded(ctx) { done, total ->
                    _state.update { it.copy(syncStatus = "$done / $total") }
                }
            }
            _state.update { it.copy(syncStatus = null) }
            if (changed) reloadContent()
        }
    }

    fun reloadContent() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val (imported, loaded) = withContext(Dispatchers.IO) {
                val imported = ContentRepository.importIfNew(ctx)
                imported to ContentRepository.load(ctx)
            }
            if (imported) {
                shuffleActive = false
                stopPlayback()
                insideZones.clear()
                insideMonuments.clear()
                adClock.clear()
                songHeld = false
                _state.update { it.copy(nowPlaying = null, monument = null, screen = Screen.Main) }
            }
            content = loaded
            insideZones.retainAll(loaded.audioTriggers.map { it.id }.toSet())
            insideMonuments.retainAll(loaded.monuments.map { it.id }.toSet())
            val now = SystemClock.elapsedRealtime()
            adClock.keys.retainAll(loaded.videoAds.map { it.id }.toSet())
            loaded.videoAds.forEach { adClock.getOrPut(it.id) { now } } // counters start when the content is loaded
            val collator = java.text.Collator.getInstance()
            _state.update {
                it.copy(
                    loaded = true,
                    hasContent = loaded.monuments.isNotEmpty(),
                    monuments = loaded.monuments.sortedWith { a, b -> collator.compare(a.name, b.name) },
                    hasSongs = loaded.audioTriggers.isNotEmpty()
                )
            }
            lastLocation?.let { evaluate(it) }
            ensureTranslations()
            prefetchCuratedTranslations()
        }
    }

    // --------------------------------------------------------------- location

    @SuppressLint("MissingPermission")
    fun startLocation() {
        val ctx = getApplication<Application>()
        val granted = ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        _state.update { it.copy(locationAllowed = granted) }
        if (!granted || locating) return

        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        refreshLocationOn()
        try {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .filter { lm.allProviders.contains(it) }
            for (provider in providers) {
                lm.requestLocationUpdates(provider, 2000L, 0f, locationListener, Looper.getMainLooper())
            }
            locating = true
            // Without internet the first GPS fix can take minutes, so start from a recent cached
            // position if there is one (older than a few minutes is ignored: it could be miles away).
            for (provider in providers) {
                val cached = lm.getLastKnownLocation(provider) ?: continue
                val ageMs = (SystemClock.elapsedRealtimeNanos() - cached.elapsedRealtimeNanos) / 1_000_000
                if (ageMs <= LAST_KNOWN_MAX_AGE_MS) onLocation(cached, fromCache = true)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Location permission missing", e)
            _state.update { it.copy(locationAllowed = false) }
        }
    }

    /** Whether Location is switched on in the system settings (not the same as the app's permission). */
    private fun refreshLocationOn() {
        val lm = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val on = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
        _state.update { it.copy(locationOn = on) }
    }

    fun setLocationDenied() {
        _state.update { it.copy(locationAllowed = false) }
    }

    fun stopLocation() {
        if (!locating) return
        val lm = getApplication<Application>().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.removeUpdates(locationListener)
        locating = false
    }

    private fun onLocation(loc: Location, fromCache: Boolean = false) {
        if (loc.provider == LocationManager.GPS_PROVIDER) {
            if (!fromCache) lastGpsAt = SystemClock.elapsedRealtime()
        } else if (SystemClock.elapsedRealtime() - lastGpsAt < GPS_PREFERRED_MS) {
            // A recent GPS fix is better than a coarse network fix.
            return
        }
        lastLocation = loc
        evaluate(loc)
    }

    private fun evaluate(loc: Location) {
        updateMonument(loc)
        updateAudio(loc)
    }

    /** Metres outside a monument's area (0 or less = inside). */
    private fun outside(loc: Location, m: Monument, d: Float) =
        outsideDistance(loc.latitude, loc.longitude, m.latitude, m.longitude, m.radiusMeters, m.area, d)

    private fun outside(loc: Location, t: AudioTrigger, d: Float) =
        outsideDistance(loc.latitude, loc.longitude, t.latitude, t.longitude, t.radiusMeters, t.area, d)

    private fun distance(loc: Location, lat: Double, lon: Double): Float {
        val out = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, lat, lon, out)
        return out[0]
    }

    // ------------------------------------------------------------- monuments

    private fun updateMonument(loc: Location) {
        val entered = mutableListOf<Pair<Monument, Float>>() // monuments whose circle we just walked into
        val inside = mutableListOf<Pair<Monument, Float>>()  // every monument whose circle we are in
        for (m in content.monuments) {
            val d = distance(loc, m.latitude, m.longitude)
            if (m.id in insideMonuments) {
                // Leaving needs a little extra distance so GPS jitter at the edge doesn't flicker.
                if (outside(loc, m, d) > EXIT_MARGIN_M) insideMonuments.remove(m.id) else inside.add(m to d)
            } else if (outside(loc, m, d) <= 0f) {
                insideMonuments.add(m.id)
                entered.add(m to d)
                inside.add(m to d)
            }
        }
        val currentId = _state.value.monument?.id
        val chosen: Monument? = when {
            // Walking into a circle shows that monument (the nearest one if we entered several at once).
            entered.isNotEmpty() -> entered.minBy { it.second }.first
            // Overlapping circles: keep what's on screen while we're still inside its circle.
            inside.any { it.first.id == currentId } -> inside.first { it.first.id == currentId }.first
            inside.isNotEmpty() -> inside.minBy { it.second }.first
            // Outside every circle: no monument.
            else -> null
        }
        _state.update { it.copy(hasFix = true, monument = chosen) }
    }

    // ----------------------------------------------------------------- audio

    private fun updateAudio(loc: Location) {
        // The music player owns the speaker, and the hand-opened review screen is silent; location audio resumes when they close.
        val screen = _state.value.screen
        if (shuffleActive || screen is Screen.EndOfTour || screen is Screen.Ad) return
        var toPlay: AudioTrigger? = null
        var bestDistance = Float.MAX_VALUE
        for (t in content.audioTriggers) {
            val d = distance(loc, t.latitude, t.longitude)
            if (t.id in insideZones) {
                if (outside(loc, t, d) > EXIT_MARGIN_M) insideZones.remove(t.id)
            } else if (outside(loc, t, d) <= 0f) {
                insideZones.add(t.id)
                if (d < bestDistance) {
                    bestDistance = d
                    toPlay = t
                }
            }
        }
        if (toPlay != null) {
            play(toPlay) // entering a circle starts its song (replacing any other)
        } else {
            // The song starts fading out the moment the tablet leaves its area. It stays "visited" (so it
            // won't restart) until the tablet is more than EXIT_MARGIN_M beyond the radius; only
            // after that does entering the circle again start it.
            val id = playingId
            if (id != null) {
                val t = content.audioTriggers.firstOrNull { it.id == id }
                if (t == null || outside(loc, t, distance(loc, t.latitude, t.longitude)) > 0f) fadeOutAndStop()
            }
        }
    }

    // --------------------------------------------------------------- screens

    /** Opens a screen chosen with one of the faint corner buttons (or a monument picked from the list). */
    fun openScreen(screen: Screen) {
        if (screen is Screen.EndOfTour) {
            stopPlayback() // the review screen is silent and shows no song card
            _state.update { it.copy(screen = screen) }
            return
        }
        if (screen is Screen.Player) {
            if (shufflePool().isEmpty()) return
            stopPlayback() // the song for the current location stops while the music player is open
            _state.update { it.copy(screen = screen) }
            startShuffle()
            return
        }
        _state.update { it.copy(screen = screen) }
    }

    /** Back to the main screen, which shows the monument (and song) for the tablet's location again. */
    fun closeScreen() {
        val previous = _state.value.screen
        _state.update { it.copy(screen = Screen.Main) }
        if (previous is Screen.Player) {
            shuffleActive = false
            stopPlayback()
        }
        if (previous is Screen.Ad) {
            // The ad's counter restarts when it ends. The tablet may have moved during the ad, so first
            // stop or switch the location song as usual, then fade back in whatever song is still due.
            adClock[previous.ad.id] = SystemClock.elapsedRealtime()
            lastLocation?.let { updateAudio(it) }
            endSongHold()
        } else if (previous is Screen.Player || previous is Screen.EndOfTour) {
            resumeLocationAudio()
        }
    }

    // ------------------------------------------------------------- video ads

    fun setForeground(value: Boolean) {
        foreground = value
        liveTranslator.setBackground(!value)
    }

    /**
     * An ad is due once its interval has passed since it last ran (or since the app started), wherever
     * the tablet is. It only starts when no monument is on screen and no other screen is open (monument
     * list, review screen, music player); until then it keeps waiting, and its counter restarts when
     * it has played.
     */
    private fun checkAds() {
        val s = _state.value
        if (!foreground || adStarting || !s.loaded || !s.hasContent) return
        if (s.screen !is Screen.Main || s.monument != null) return
        val now = SystemClock.elapsedRealtime()
        val due = content.videoAds
            .filter { now - adClock.getOrPut(it.id) { now } >= it.everyMinutes * 60_000L }
            .minByOrNull { adClock.getValue(it.id) } // the one that has waited longest
            ?: return
        startAd(due)
    }

    private fun startAd(ad: VideoAd) {
        adStarting = true
        viewModelScope.launch {
            try {
                val p = player
                val held = p != null && playingId != null
                if (held && p != null) {
                    songHeld = true
                    fadeOutSong(p)
                }
                if (_state.value.screen is Screen.Main) {
                    _state.update { it.copy(screen = Screen.Ad(ad)) }
                } else if (held) {
                    endSongHold() // a screen was opened during the fade: give the song back
                }
            } finally {
                adStarting = false
            }
        }
    }

    /** Fades the playing song out over about a second, then pauses it where it is. */
    private suspend fun fadeOutSong(p: MediaPlayer) {
        val playing = try { p.isPlaying } catch (_: Exception) { false }
        if (playing) {
            for (i in FADE_STEPS - 1 downTo 0) {
                val v = i / FADE_STEPS.toFloat()
                try { setVol(p, v) } catch (_: Exception) { return }
                delay(FADE_STEP_MS)
            }
        }
        try { p.pause() } catch (_: Exception) { /* already stopped or released: nothing to do */ }
    }

    /** After an ad: the held song continues from where it was, fading back in. */
    private fun endSongHold() {
        if (!songHeld) return
        songHeld = false
        val p = player ?: return
        if (playingId == null || playJob?.isActive == true) return // stopped, or a new song is being set up
        if (_state.value.paused) return // the user paused it: it stays paused until they resume
        fadeJob?.cancel()
        fadeJob = viewModelScope.launch {
            try {
                p.setVolume(0f, 0f)
                p.start()
            } catch (_: Exception) {
                return@launch
            }
            for (i in 1..FADE_STEPS) {
                val v = i / FADE_STEPS.toFloat()
                try { setVol(p, v) } catch (_: Exception) { return@launch }
                delay(FADE_STEP_MS)
            }
        }
    }

    /** Music player: pause or resume the current song. */
    fun togglePause() {
        if (!shuffleActive && playingId == null) return
        val p = player ?: return
        val pausing = !_state.value.paused
        try {
            if (pausing) p.pause() else p.start()
        } catch (_: IllegalStateException) {
            return // not ready yet
        }
        _state.update { it.copy(paused = pausing) }
    }

    /** Music player: jump to the next song of the shuffle. */
    fun skip() {
        if (!shuffleActive) {
            // A song from the tablet's location: jump to the next track of the spot; after the last, back to the first.
            val t = content.audioTriggers.firstOrNull { it.id == playingId } ?: return
            _state.update { it.copy(paused = false) } // skipping is a deliberate "play this one"
            playTrack(t, (playingIndex + 1) % t.tracks.size)
            return
        }
        _state.update { it.copy(paused = false) }
        stopPlayer() // so the old player's completion callback can't advance a second time
        playNextShuffled()
    }

    /** After the music player: start the song of the circle the tablet is in now, if any, from its first track. */
    private fun resumeLocationAudio() {
        insideZones.clear()
        val loc = lastLocation ?: return
        var best: AudioTrigger? = null
        var bestDistance = Float.MAX_VALUE
        for (t in content.audioTriggers) {
            val d = distance(loc, t.latitude, t.longitude)
            if (outside(loc, t, d) <= 0f) {
                insideZones.add(t.id)
                if (d < bestDistance) {
                    bestDistance = d
                    best = t
                }
            }
        }
        best?.let { play(it) }
    }

    // --------------------------------------------------------------- shuffle

    private fun shufflePool(): List<AudioTrack> = content.audioTriggers.flatMap { it.tracks }

    private fun startShuffle() {
        shuffleActive = true
        shuffleQueue.clear()
        shuffleFailures = 0
        playNextShuffled()
    }

    /** Plays the next song of the shuffled queue; when the queue runs out it is reshuffled. */
    private fun playNextShuffled() {
        if (!shuffleActive) return
        val pool = shufflePool()
        if (pool.isEmpty() || shuffleFailures >= pool.size) { // nothing playable
            stopPlayback()
            return
        }
        if (shuffleQueue.isEmpty()) {
            var order = pool.shuffled()
            val last = lastShuffled
            // Don't start a new round with the song that just played.
            if (last != null && order.size > 1 && order.first() == last) order = order.drop(1) + order.first()
            shuffleQueue.addAll(order)
        }
        val track = shuffleQueue.removeFirst()
        lastShuffled = track
        playJob?.cancel()
        playingId = null
        playJob = viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) { readMeta(track) }
            if (!shuffleActive) return@launch
            stopPlayer()
            val mp = MediaPlayer()
            leveler.attach(mp, _state.value.translator.leveling)
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                mp.setDataSource(track.file.absolutePath)
                setVol(mp, 1f)
                mp.setOnPreparedListener {
                    shuffleFailures = 0
                    it.start()
                }
                mp.setOnCompletionListener { p -> shuffleEnded(p) }
                mp.setOnErrorListener { p, what, extra ->
                    Log.w(TAG, "MediaPlayer error $what/$extra")
                    shuffleFailures++
                    shuffleEnded(p) // skip a file that can't be played
                    true
                }
                player = mp
                _state.update { it.copy(nowPlaying = meta) }
                mp.prepareAsync()
            } catch (e: Exception) {
                Log.w(TAG, "Could not play ${track.file}", e)
                leveler.detach(mp)
                mp.release()
                player = null
                shuffleFailures++
                playNextShuffled()
            }
        }
    }

    private fun shuffleEnded(p: MediaPlayer) {
        if (p !== player || !shuffleActive) return // stale callback from a replaced player
        playNextShuffled()
    }

    private fun stopPlayback() {
        fadeJob?.cancel()
        playJob?.cancel()
        playJob = null
        stopPlayer()
        playingId = null
        _state.update { it.copy(nowPlaying = null, paused = false) }
    }

    /**
     * The tablet left the area: the song fades out over about two seconds instead of cutting off.
     * The player is detached at once (the screen shows no song, and entering another area can start
     * its own song right away); the old one keeps fading on its own and is released at the end.
     */
    private fun fadeOutAndStop() {
        val p = player
        fadeJob?.cancel()
        playJob?.cancel()
        playJob = null
        player = null
        playingId = null
        _state.update { it.copy(nowPlaying = null) } // "paused" is kept on purpose
        if (p != null) fadeAway(p)
    }

    /** Fades an already detached player out over about two seconds, then releases it. */
    private fun fadeAway(p: MediaPlayer) {
        viewModelScope.launch {
            try {
                p.setOnPreparedListener(null)
                p.setOnCompletionListener(null)
                p.setOnErrorListener(null)
                if (isPlayingSafe(p)) {
                    for (i in LEAVE_FADE_STEPS - 1 downTo 0) {
                        val v = i / LEAVE_FADE_STEPS.toFloat()
                        setVol(p, v)
                        delay(FADE_STEP_MS)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { p.stop() } catch (_: Exception) { /* already stopped or released: nothing to do */ }
                leveler.detach(p)
                try { p.release() } catch (_: Exception) { /* already stopped or released: nothing to do */ }
            }
        }
    }

    private fun isPlayingSafe(p: MediaPlayer) = try { p.isPlaying } catch (_: Exception) { false }

    /** Starts an audio spot from its first track. */
    private fun play(trigger: AudioTrigger) = playTrack(trigger, 0, crossfade = true)

    /** Plays track [index] of the spot; when it ends, the next track follows (see [playNext]). */
    private fun playTrack(trigger: AudioTrigger, index: Int, crossfade: Boolean = false) {
        val track = trigger.tracks[index]
        playJob?.cancel()
        playingId = trigger.id
        playingIndex = index
        // A song the guide paused stays paused when another area's song takes over; it starts when they press resume.
        playJob = viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) { readMeta(track) }
            // Entering a new area while a song is still playing: the old one fades out as the new one fades in.
            val old = player
            val fadeIn = crossfade && old != null && isPlayingSafe(old)
            if (fadeIn && old != null) { player = null; fadeAway(old) } else stopPlayer()
            val mp = MediaPlayer()
            leveler.attach(mp, _state.value.translator.leveling)
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                mp.setDataSource(track.file.absolutePath)
                if (fadeIn) mp.setVolume(0f, 0f) else setVol(mp, 1f)
                mp.setOnPreparedListener {
                    // A song prepared during an ad waits for it.
                    if (!songHeld && !_state.value.paused) {
                        it.start()
                        if (fadeIn) viewModelScope.launch {
                            for (i in 1..LEAVE_FADE_STEPS) {
                                if (player !== it) return@launch
                                val v = i / LEAVE_FADE_STEPS.toFloat()
                                try { setVol(it, v) } catch (_: Exception) { return@launch }
                                delay(FADE_STEP_MS)
                            }
                        }
                    }
                }
                mp.setOnCompletionListener { p -> playNext(p, trigger, index) }
                mp.setOnErrorListener { p, what, extra ->
                    Log.w(TAG, "MediaPlayer error $what/$extra")
                    playNext(p, trigger, index) // skip a file that can't be played
                    true
                }
                player = mp
                _state.update { it.copy(nowPlaying = meta) }
                mp.prepareAsync()
            } catch (e: Exception) {
                Log.w(TAG, "Could not play ${track.file}", e)
                leveler.detach(mp)
                mp.release()
                player = null
                _state.update { it.copy(nowPlaying = null) }
                if (index + 1 < trigger.tracks.size) playTrack(trigger, index + 1)
            }
        }
    }

    /** A track ended: continue with the next one of the same spot, or clear the card after the last. */
    private fun playNext(p: MediaPlayer, trigger: AudioTrigger, index: Int) {
        if (p !== player || playingId != trigger.id) return // stale callback from a replaced player
        if (index + 1 < trigger.tracks.size) {
            playTrack(trigger, index + 1)
        } else {
            _state.update { it.copy(nowPlaying = null) }
        }
    }

    private fun stopPlayer() {
        val p = player ?: return
        player = null
        try {
            p.stop()
        } catch (_: IllegalStateException) {
        }
        leveler.detach(p)
        p.release()
    }

    private fun readMeta(track: AudioTrack): NowPlaying {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(track.file.absolutePath)
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: track.fallbackTitle
            // Artist tag, falling back to "album artist"; empty when the file has neither.
            val artist = listOf(
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
            // Year: the year tag, or the first four digits of a full date tag; empty when neither exists.
            val year = listOf(
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR),
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
            ).firstNotNullOfOrNull { raw ->
                raw?.let { Regex("\\d{4}").find(it)?.value }?.takeIf { it != "0000" }
            }.orEmpty()
            val cover = r.embeddedPicture?.let { decodeSampled(it, 600) }
            NowPlaying(title, artist, year, cover)
        } catch (e: Exception) {
            Log.w(TAG, "Could not read tags of ${track.file}", e)
            NowPlaying(track.fallbackTitle, "", "", null)
        } finally {
            r.release()
        }
    }

    private fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    override fun onCleared() {
        liveTranslator.stop()
        leveler.detachAll()
        playJob?.cancel()
        stopPlayer()
        stopLocation()
    }

    private companion object {
        const val TAG = "TourViewModel"
        const val EXIT_MARGIN_M = 15f
        const val FADE_STEPS = 12
        const val LEAVE_FADE_STEPS = 20 // leaving an area: 20 x 100 ms = 2 s
        const val FADE_STEP_MS = 100L
        const val GPS_PREFERRED_MS = 15_000L
        const val LAST_KNOWN_MAX_AGE_MS = 5 * 60_000L
    }
}
