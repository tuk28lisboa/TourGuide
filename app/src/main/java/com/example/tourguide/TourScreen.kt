package com.example.tourguide

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import android.graphics.Bitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

private const val SLIDE_INTERVAL_MS = 7000L

/**
 * The tourist's screen: "Where are we?" with the monument for the tablet's location, and a small
 * "What are we listening to?" plate in the lower right corner while a track is playing. Three very
 * faint buttons in the lower right corner open the extra screens (see [Screen]).
 *
 * Styled after the Tuk 28 website: black destination-sign bar, tram-yellow rules and buttons, cream notice plates.
 */
@Composable
fun TourScreen(
    state: TourState,
    onOpen: (Screen) -> Unit,
    onClose: () -> Unit,
    onTogglePause: () -> Unit,
    onSkip: () -> Unit,
    onSelectLanguage: (Lang) -> Unit,
    onToggleTranslator: () -> Unit,
    onTranslatorSettings: (TranslatorSettings) -> Unit,
    onResetTranslatorUsage: () -> Unit
) {
    val i18n = remember(state.language, state.translations) { I18n(state.language, state.translations) }
    // The tablet's back key leaves any extra screen, like the close button does.
    BackHandler(enabled = state.screen != Screen.Main) { onClose() }
    CompositionLocalProvider(LocalI18n provides i18n) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (val screen = state.screen) {
            Screen.Main -> MainScreen(state, onOpen, onTogglePause, onSkip, onToggleTranslator)
            Screen.EndOfTour -> EndOfTourScreen(onClose)
            Screen.MonumentList -> MonumentListScreen(state, onOpen, onClose)
            Screen.Language -> LanguageScreen(state.language, onSelectLanguage, onClose)
            Screen.TranslatorSettingsScreen -> TranslatorSettingsScreen(state.translator, state.usageInput, state.usageOutput, state.language, { onOpen(Screen.Language) }, onTranslatorSettings, onResetTranslatorUsage, onClose)
            is Screen.MonumentDetail -> MonumentDetailScreen(screen.monument, state, onTogglePause, onSkip, onClose)
            Screen.Player -> PlayerScreen(state.nowPlaying, state.paused, onTogglePause, onSkip, onClose)
            is Screen.Ad -> AdScreen(screen.ad, onClose)
        }
    }
    }
}

/**
 * The destination-sign bar (black, with the screen title in large amber lettering at the left and the small Tuk 28 plate at the right)
 * with the yellow rule under it, then the content below.
 */
@Composable
private fun Frame(
    title: String,
    bottomPadding: Dp,
    /** Monument screens: thinner margins, and the same space above and below so the photos sit centred. */
    tight: Boolean = false,
    body: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Sign)
                .padding(horizontal = 32.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Text(
                tr(title),
                modifier = Modifier.weight(1f),
                fontFamily = rememberTitleFont(),
                fontWeight = FontWeight.Bold,
                fontSize = 46.sp,
                lineHeight = 50.sp,
                letterSpacing = 1.sp,
                color = Amber
            )
            Image(
                painter = painterResource(R.drawable.tuk28_logo),
                contentDescription = "Tuk 28",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .height(40.dp)
                    .aspectRatio(600f / 125f)
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(TramYellow)
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (tight) 14.dp else 32.dp)
                .padding(top = if (tight) 12.dp else 20.dp, bottom = if (tight) 12.dp else bottomPadding),
            content = body
        )
    }
}

/** The way out of the extra screens: a faint ✕ in the lower right corner, like the other faint buttons. */
@Composable
private fun FaintClose(onClose: () -> Unit, modifier: Modifier = Modifier, onDark: Boolean = false) {
    Box(modifier) {
        if (onDark) {
            FaintButton("\u2715", "Close", OnWood.copy(alpha = 0.1f), OnWood.copy(alpha = 0.4f), onClose)
        } else {
            FaintButton("\u2715", "Close", onClick = onClose)
        }
    }
}

// ---------------------------------------------------------------- main screen

@Composable
private fun MainScreen(state: TourState, onOpen: (Screen) -> Unit, onTogglePause: () -> Unit, onSkip: () -> Unit, onToggleTranslator: () -> Unit) {
    // Outside every monument's circle (and we know where we are): ask for a review instead.
    val density = LocalDensity.current
    var cardHeight by remember { mutableStateOf(0.dp) }
    val cardClearance = cardClearanceFor(state.cardShown(), cardHeight)
    val showReview = state.loaded && state.hasContent && state.locationAllowed &&
        state.hasFix && state.monument == null
    Box(Modifier.fillMaxSize()) {
        Frame(if (showReview) REVIEW_TITLE else "WHERE ARE WE?", bottomPadding = 56.dp, tight = state.monument != null) {
            val monument = state.monument
            when {
                !state.loaded -> Unit
                !state.hasContent -> StatusMessage(state.syncStatus?.let { tr("Updating content…") + " " + it } ?: "No tour content found. Connect this device to the internet and it will download the content, or put content.zip in its Download folder, allow file access for this app, then reopen it.")
                !state.locationAllowed -> StatusMessage("Please allow precise location access for this app.")
                monument == null && !state.hasFix -> StatusMessage(
                    if (!state.locationOn) {
                        "Location is switched off. Switch it on in this device's quick settings."
                    } else {
                        tr("Looking for your location… Without internet, the first GPS fix can take a few minutes and needs a clear view of the sky.")
                    }
                )
                monument == null -> ReviewBody(cardClearance = cardClearance, intro = null)
                else -> key(monument.id) {
                    MonumentView(monument, cardClearance)
                }
            }
        }

        (state.syncStatus?.let { tr("Updating content…") + " " + it } ?: state.i18nStatus ?: state.translatorMessage)?.let {
            Text(
                it,
                Modifier.align(Alignment.BottomStart).padding(12.dp)
                    .background(Sign.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                color = Amber, fontSize = 14.sp
            )
        }
                    // Sits above the faint buttons, which take the very corner.
        InfoCard(state, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = CARD_BOTTOM).onSizeChanged { size -> cardHeight = with(density) { size.height.toDp() } })
        if (state.hasContent) {
            FaintButtons(state.hasSongs, state.nowPlaying != null, state.paused, state.translatorOn, onOpen, onTogglePause, onSkip, onToggleTranslator, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
    }
}

/** Three nearly invisible buttons: end-of-tour review, monument list, music player. */
@Composable
private fun FaintButtons(
    showPlayer: Boolean, songPlaying: Boolean, paused: Boolean, translatorOn: Boolean,
    onOpen: (Screen) -> Unit, onTogglePause: () -> Unit, onSkip: () -> Unit, onToggleTranslator: () -> Unit, modifier: Modifier
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (songPlaying) PauseSkip(paused, onTogglePause, onSkip)
        // The microphone button: dim while the translator is off, clearly visible while it listens.
        if (translatorOn) {
            FaintButton("\u25CF", "Translator is on: tap to switch off", TramRed.copy(alpha = 0.55f), Color.White.copy(alpha = 0.9f), onToggleTranslator)
        } else {
            FaintButton("\u25CB", "Translator is off: tap to switch on", onClick = onToggleTranslator)
        }
        FaintButton("\u2699\uFE0E", "Settings") { onOpen(Screen.TranslatorSettingsScreen) }
        FaintButton("★", "Review request") { onOpen(Screen.EndOfTour) }
        FaintButton("≡", "Monument list") { onOpen(Screen.MonumentList) }
        if (showPlayer) FaintButton("♪", "Music player") { onOpen(Screen.Player) }
    }
}

/** Pause/resume and skip for the song that is playing; sits just left of the other faint buttons. */
@Composable
private fun PauseSkip(paused: Boolean, onTogglePause: () -> Unit, onSkip: () -> Unit) {
    FaintButton(
        if (paused) "\u25B6" else "\u275A\u275A",
        if (paused) "Resume" else "Pause",
        onClick = onTogglePause
    )
    FaintButton("\u25B6\u25B6", "Skip to the next song", onClick = onSkip)
}

@Composable
private fun FaintButton(
    glyph: String,
    description: String,
    background: Color = TramYellow.copy(alpha = 0.14f),
    glyphColor: Color = Ink.copy(alpha = 0.3f),
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(width = 64.dp, height = 22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, fontSize = 14.sp, lineHeight = 14.sp, color = glyphColor)
    }
}

// ------------------------------------------------------------- extra screens

/** "Did you enjoy the tour?": the review request, opened by hand. */
@Composable
private fun EndOfTourScreen(onClose: () -> Unit) {
    // No song plays here and no card is shown (the view model stopped the location's song).
    Box(Modifier.fillMaxSize()) {
        Frame("DID YOU ENJOY THE TOUR?", bottomPadding = 56.dp) {
            ReviewBody(cardClearance = 0.dp, intro = tr("If you enjoyed the tour"))
        }
        FaintClose(onClose, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/** Every monument, alphabetically; tap one to see it, wherever the tablet is. */
@Composable
private fun MonumentListScreen(state: TourState, onOpen: (Screen) -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Frame("MONUMENTS", bottomPadding = 0.dp) {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 72.dp) // clear of the faint close button
            ) {
                items(state.monuments, key = { it.id }) { monument ->
                    val thumb = RoundedCornerShape(6.dp)
                    val row = RoundedCornerShape(8.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(row)
                            .background(Paper)
                            .border(2.dp, Ink, row)
                            .clickable { onOpen(Screen.MonumentDetail(monument)) }
                    ) {
                        Row(
                            Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            val first = monument.photos.firstOrNull()
                            if (first != null) {
                                AsyncImage(
                                    model = first.file,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(thumb)
                                        .border(2.dp, Sign, thumb)
                                )
                            } else {
                                Box(
                                    Modifier
                                        .size(72.dp)
                                        .clip(thumb)
                                        .background(LineTan)
                                        .border(2.dp, Sign, thumb)
                                )
                            }
                            Text(
                                monument.name.uppercase(),
                                modifier = Modifier.weight(1f),
                                fontFamily = rememberTitleFont(),
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp,
                                letterSpacing = 0.5.sp,
                                color = Ink
                            )
                            Text("\u203A", fontSize = 32.sp, color = TramRed)
                        }
                    }
                }
            }
        }
        FaintClose(onClose, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/** Menu to switch the language. The names are in English, so the owner can find them. */
@Composable
private fun LanguageScreen(current: Lang, onSelect: (Lang) -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Frame("LANGUAGE", bottomPadding = 0.dp) {
            LazyColumn(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 72.dp)
            ) {
                items(Lang.entries.toList(), key = { it.code }) { lang ->
                    val row = RoundedCornerShape(8.dp)
                    val selected = lang == current
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(row)
                            .background(if (selected) TramYellow else Paper)
                            .border(2.dp, Ink, row)
                            .clickable { onSelect(lang); onClose() }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            lang.label.uppercase(),
                            modifier = Modifier.weight(1f),
                            fontFamily = rememberTitleFont(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp,
                            letterSpacing = 0.5.sp,
                            color = Ink
                        )
                        if (selected) Text("\u2713", fontSize = 28.sp, color = Ink)
                    }
                }
            }
        }
        FaintClose(onClose, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/** A monument picked from the list: same layout as the main screen, with photos and slideshow. */
@Composable
private fun MonumentDetailScreen(
    monument: Monument, state: TourState, onTogglePause: () -> Unit, onSkip: () -> Unit, onClose: () -> Unit
) {
    val density = LocalDensity.current
    var cardHeight by remember { mutableStateOf(0.dp) }
    val cardClearance = cardClearanceFor(state.cardShown(), cardHeight)
    Box(Modifier.fillMaxSize()) {
        Frame("WHERE ARE WE?", bottomPadding = 56.dp, tight = true) {
            key(monument.id) {
                MonumentView(monument, cardClearance)
            }
        }
                    // Above the faint close button, which takes the very corner.
        InfoCard(state, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = CARD_BOTTOM).onSizeChanged { size -> cardHeight = with(density) { size.height.toDp() } })
        Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.nowPlaying != null) PauseSkip(state.paused, onTogglePause, onSkip)
            FaintClose(onClose)
        }
    }
}

/**
 * The music player: all songs in shuffle, laid out like the review screen: sign-bar title, the album
 * cover on a framed card at the left (where the QR code is) and the song on a notice plate at the right.
 * Faint buttons at the lower right: pause, skip and close.
 */
@Composable
private fun PlayerScreen(
    nowPlaying: NowPlaying?,
    paused: Boolean,
    onTogglePause: () -> Unit,
    onSkip: () -> Unit,
    onClose: () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        Frame("WHAT ARE WE LISTENING TO?", bottomPadding = 56.dp) {
            PlayerBody(nowPlaying)
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            PauseSkip(paused, onTogglePause, onSkip)
            FaintClose(onClose)
        }
    }
}

@Composable
private fun PlayerBody(nowPlaying: NowPlaying?) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Copy the available size first (see ReviewBody).
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        if (availableWidth > 720.dp) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    CoverCard(nowPlaying?.cover, minOf(availableHeight, 340.dp))
                }
                SongPlate(Modifier.weight(1f), nowPlaying)
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CoverCard(nowPlaying?.cover, minOf(availableWidth, availableHeight * 0.55f, 340.dp))
                SongPlate(Modifier.fillMaxWidth(), nowPlaying)
            }
        }
    }
}

/** The album cover with the same heavy outline as the QR card (a yellow card with a note if there is no cover). */
@Composable
private fun CoverCard(cover: Bitmap?, size: Dp) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(TramYellow)
            .border(4.dp, Sign, shape),
        contentAlignment = Alignment.Center
    ) {
        if (cover != null) {
            Image(
                bitmap = cover.asImageBitmap(),
                contentDescription = "Album cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text("♪", fontSize = 96.sp, color = Ink)
        }
    }
}

/** The song on a notice plate (cream paper, heavy outline, brass screws), like the review text. */
@Composable
private fun SongPlate(modifier: Modifier, nowPlaying: NowPlaying?) {
    val plate = RoundedCornerShape(8.dp)
    Column(
        modifier
            .clip(plate)
            .background(Paper)
            .border(3.dp, Ink, plate)
            .drawBehind { drawScrews(inset = 16.dp, radius = 6.dp) }
            .padding(horizontal = 28.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        if (nowPlaying == null) {
            Text(
                tr("Getting the next song ready…"),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 40.sp),
                color = Ink
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // Same three lines as the small card, just bigger: song (italic), artist (slightly larger), year.
                Text(
                    nowPlaying.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 32.sp, lineHeight = 40.sp),
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Medium,
                    color = Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (nowPlaying.artist.isNotBlank()) {
                    Text(
                        nowPlaying.artist,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 36.sp, lineHeight = 44.sp),
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (nowPlaying.year.isNotBlank()) {
                    Text(
                        nowPlaying.year,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 32.sp, lineHeight = 40.sp),
                        fontWeight = FontWeight.Medium,
                        color = Ink
                    )
                }
            }
        }
        Rail()
        Text(
            tr("ALL SONGS, SHUFFLED"),
            fontFamily = rememberTitleFont(),
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            letterSpacing = 1.sp,
            color = TramRed
        )
    }
}

/**
 * A video ad: plays with sound in a bordered window that takes up most of the screen. It closes
 * itself when the video ends (or can't be played); the faint ✕ at the lower right closes it early.
 */
@Composable
private fun AdScreen(ad: VideoAd, onClose: () -> Unit) {
    val context = LocalContext.current
    val finish by rememberUpdatedState(onClose)
    val videoView = remember(ad.id) { VideoView(context) }
    DisposableEffect(videoView) { onDispose { videoView.stopPlayback() } }

    val window = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .fillMaxSize()
            .background(Sign)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 84.dp) // room for the close button
                .clip(window)
                .background(Color.Black)
                .border(6.dp, TramYellow, window)
                .padding(6.dp)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    // The VideoView keeps the video's proportions; the FrameLayout centres it in the window.
                    FrameLayout(c).apply {
                        addView(
                            videoView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                Gravity.CENTER
                            )
                        )
                        videoView.setOnCompletionListener { finish() }
                        videoView.setOnErrorListener { _, _, _ ->
                            finish() // skip an ad that can't be played
                            true
                        }
                        videoView.setVideoPath(ad.file.absolutePath)
                        videoView.start() // starts as soon as the video is ready
                    }
                }
            )
        }
        FaintClose(onClose, Modifier.align(Alignment.BottomEnd).padding(8.dp), onDark = true)
    }
}

private const val REVIEW_TITLE = "ENJOYING THE TOUR?"

/** Shown whenever the tablet is outside every monument's radius. */
@Composable
private fun ReviewBody(cardClearance: Dp, intro: String?) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(bottom = cardClearance)
    ) {
        // Copy the available size first: inside the nested Row/Column below, Compose does not
        // allow reading maxWidth/maxHeight from this outer scope directly.
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        if (availableWidth > 720.dp) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Same split as photos and text on a monument screen: QR on the left, text on the right.
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    QrCard(minOf(availableHeight, 340.dp))
                }
                ReviewText(Modifier.weight(1f), intro)
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                QrCard(minOf(availableWidth, availableHeight * 0.55f, 340.dp))
                ReviewText(Modifier.fillMaxWidth(), intro)
            }
        }
    }
}

/** The review text on a notice plate: cream paper, heavy outline, two brass screws. */
@Composable
private fun ReviewText(modifier: Modifier, intro: String?) {
    val goTo = tr("Go to")
    val message = buildAnnotatedString {
        append(goTo + " ")
        withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, color = TramRed)) {
            append("tinyurl.com/mazetours")
        }
    }
    val plate = RoundedCornerShape(8.dp)
    Column(
        modifier
            .clip(plate)
            .background(Paper)
            .border(3.dp, Ink, plate)
            .drawBehind { drawScrews(inset = 16.dp, radius = 6.dp) }
            .padding(horizontal = 28.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (intro != null) {
                Text(
                    intro,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 40.sp),
                    color = Ink
                )
            }
            Text(
                tr("Please leave me a review") + " " + "⭐".repeat(5), // five star emojis
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 40.sp),
                fontWeight = FontWeight.ExtraBold,
                color = Ink
            )
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 40.sp),
                color = Ink
            )
            Text(
                tr("Or scan the QR code"),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 28.sp, lineHeight = 40.sp),
                color = Ink
            )
        }
        Rail()
        Text(
            "- Jojo @ Tuk 28",
            fontFamily = rememberTitleFont(),
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            letterSpacing = 1.sp,
            color = TramRed
        )
    }
}

/** The short yellow rail that sits under headings, like the tram line on the website. */
@Composable
private fun Rail() {
    Box(
        Modifier
            .width(56.dp)
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(TramYellow)
    )
}

/** The QR code on a white card with a heavy outline; the white margin keeps it easy to scan. */
@Composable
private fun QrCard(size: Dp) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(Color.White)
            .border(4.dp, Sign, shape)
            .padding(16.dp)
    ) {
        Image(
            bitmap = ImageBitmap.imageResource(R.drawable.review_qr),
            contentDescription = "QR code for leaving Maze Tours a review",
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.None, // keep the squares crisp when scaled up
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun StatusMessage(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        color = Muted
    )
}

/**
 * The photos and the text always get the full height of the screen. The "What are we listening to?"
 * card floats over the lower right corner, so the text column only keeps its last lines clear of
 * the card by leaving some blank space at its very end (scroll down to reach it) instead of
 * shrinking everything above and beside it.
 */
@Composable
private fun MonumentView(monument: Monument, cardClearance: Dp) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > 720.dp) {
            // A square as tall as the space allows (but never more than 60% of the width); the text takes the rest.
            val side = minOf(maxHeight, maxWidth * 0.6f)
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                PhotoPager(monument.photos, Modifier.size(side))
                MonumentText(monument, cardClearance, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PhotoPager(monument.photos, Modifier.fillMaxWidth().weight(1f))
                MonumentText(monument, cardClearance, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

// Where the content area ends above the screen edge, and where the now-playing card sits.
private val CONTENT_BOTTOM = 56.dp
private val CARD_BOTTOM = 36.dp

/** How far the text must stop short of the bottom edge of the content area to stay clear of a card of [cardHeight]. */
private fun cardClearanceFor(showing: Boolean, cardHeight: Dp): Dp =
    if (showing) maxOf(0.dp, CARD_BOTTOM + cardHeight + 8.dp - CONTENT_BOTTOM) else 0.dp

@Composable
private fun MonumentText(monument: Monument, cardClearance: Dp, modifier: Modifier) {
    // The text area ends just above the now-playing card (if any), so the text never runs behind it.
    Column(modifier.padding(bottom = cardClearance).verticalScroll(rememberScrollState())) {
        Text(
            monument.name.uppercase(),
            fontFamily = rememberTitleFont(),
            fontWeight = FontWeight.Bold,
            fontSize = 38.sp,
            lineHeight = 42.sp,
            letterSpacing = 0.5.sp,
            color = Ink
        )
        Spacer(Modifier.height(10.dp))
        Rail()
        Spacer(Modifier.height(16.dp))
        Text(
            tr(monument.description),
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 30.sp, textAlign = TextAlign.Justify),
            color = Ink
        )
        Spacer(Modifier.height(if (cardClearance > 0.dp) 8.dp else 44.dp)) // last lines stay clear of the card / the faint buttons
    }
}

@Composable
private fun PhotoPager(photos: List<MonumentPhoto>, modifier: Modifier) {
    val frame = RoundedCornerShape(8.dp)

    if (photos.isEmpty()) {
        Box(
            modifier
                .clip(frame)
                .background(LineTan)
                .border(2.dp, Sign, frame),
            contentAlignment = Alignment.Center
        ) {
            Text(tr("No photos"), color = Muted)
        }
        return
    }

    val pagerState = rememberPagerState { photos.size }

    // Gentle slideshow: advance every 7 seconds. Swiping by hand restarts the timer.
    // The effect is keyed on settledPage, NOT currentPage: currentPage flips as soon as a scroll
    // passes the halfway point, which restarted this effect and cancelled the animation mid-way.
    if (photos.size > 1) {
        LaunchedEffect(pagerState.settledPage, photos.size) {
            while (isActive) {
                delay(SLIDE_INTERVAL_MS)
                if (pagerState.isScrollInProgress) continue // finger is on the screen
                try {
                    pagerState.animateScrollToPage((pagerState.settledPage + 1) % photos.size)
                    return@LaunchedEffect // settledPage changed, so the effect restarts the timer
                } catch (e: CancellationException) {
                    // A swipe interrupted the animation. If we're still active, try again later.
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }

    Box(
        modifier
            .clip(frame)
            .background(Sign)
            .border(2.dp, Sign, frame)
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val photo = photos[page]
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = photo.file,
                    contentDescription = photo.caption.ifBlank { null },
                    contentScale = ContentScale.Crop, // fills the frame; the edges of the photo are cropped
                    modifier = Modifier.fillMaxSize()
                )
                // Caption sits in the lower left corner and moves with its picture.
                if (photo.caption.isNotBlank()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(0.7f)
                            .padding(start = 16.dp, bottom = 16.dp)
                    ) {
                        Text(
                            tr(photo.caption),
                            color = OnWood,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Sign.copy(alpha = 0.85f))
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
        if (photos.size > 1) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(photos.size) { i ->
                    val active = i == pagerState.currentPage
                    Box(
                        Modifier
                            .size(if (active) 12.dp else 10.dp)
                            .clip(CircleShape)
                            .background(if (active) TramYellow else Color.White.copy(alpha = 0.6f))
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------ now-playing card

/**
 * The small "What are we listening to?" card in the corner: the same notice plate as the review
 * text and the music player (cream paper, heavy outline, brass screws), with the cover in a framed
 * square like the QR code and the album cover on the music player screen.
 */
@Composable
private fun NowPlayingCard(nowPlaying: NowPlaying, modifier: Modifier) {
    val plate = RoundedCornerShape(8.dp)
    val coverShape = RoundedCornerShape(6.dp)
    Column(
        modifier
            .widthIn(max = 360.dp)
            .clip(plate)
            .background(Paper)
            .border(3.dp, Ink, plate)
            .drawBehind { drawScrews(inset = 8.dp, radius = 4.dp) }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            tr("WHAT ARE WE LISTENING TO?"),
            fontFamily = rememberTitleFont(),
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            lineHeight = 17.sp,
            letterSpacing = 1.sp,
            color = TramRed,
            maxLines = 2
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            val cover = nowPlaying.cover
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = "Album cover",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(coverShape)
                        .border(2.dp, Sign, coverShape)
                )
            } else {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(coverShape)
                        .background(TramYellow)
                        .border(2.dp, Sign, coverShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("♪", style = MaterialTheme.typography.headlineMedium, color = Ink)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Song name on the first line, in italics...
                Text(
                    nowPlaying.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Medium,
                    color = Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                // ...artist on the line below, slightly larger.
                if (nowPlaying.artist.isNotBlank()) {
                    Text(
                        nowPlaying.artist,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // ...and the year on a third line: same font and size as the song name, but upright.
                if (nowPlaying.year.isNotBlank()) {
                    Text(
                        nowPlaying.year,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        fontWeight = FontWeight.Medium,
                        color = Ink,
                        maxLines = 1
                    )
                }
            }
        }
    }
}


/** Subtitles: the translated sentence, on the same notice plate as the song card, which it replaces while subtitles are on. */
@Composable
private fun SubtitleCard(text: String, modifier: Modifier) {
    val plate = RoundedCornerShape(8.dp)
    Box(
        modifier
            .widthIn(max = 420.dp)
            .clip(plate)
            .background(Paper)
            .border(3.dp, Ink, plate)
            .drawBehind { drawScrews(inset = 8.dp, radius = 4.dp) }
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 22.sp, lineHeight = 28.sp),
            fontWeight = FontWeight.Medium,
            color = Ink,
            maxLines = 7,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun TourState.subtitleMode() = translatorOn && translator.subtitles

/** Whether the corner card (song or subtitles) is on screen, so the text keeps clear of it. */
private fun TourState.cardShown() = if (subtitleMode()) subtitle != null else nowPlaying != null

/** The corner card: the subtitles while they are switched on (the song card steps aside), otherwise the song that is playing. */
@Composable
private fun InfoCard(state: TourState, modifier: Modifier) {
    if (state.subtitleMode()) {
        state.subtitle?.let { SubtitleCard(it, modifier) }
    } else {
        state.nowPlaying?.let { NowPlayingCard(it, modifier) }
    }
}

/** Settings of the live translator: subtitles, the guide's language, music volume and dip, and the pause that ends a sentence. */
@Composable
private fun TranslatorSettingsScreen(
    settings: TranslatorSettings, usageInput: Long, usageOutput: Long, language: Lang, onOpenLanguage: () -> Unit,
    onChange: (TranslatorSettings) -> Unit, onResetUsage: () -> Unit, onClose: () -> Unit
) {
    val row = RoundedCornerShape(8.dp)
    val sliderColors = SliderDefaults.colors(
        thumbColor = TramRed, activeTrackColor = TramRed, inactiveTrackColor = Ink.copy(alpha = 0.2f)
    )
    @Composable
    fun Line(title: String, value: String, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
        Column(
            Modifier.fillMaxWidth().clip(row)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .background(Paper).border(2.dp, Ink, row).padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontFamily = rememberTitleFont(), fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink)
                if (value.isNotEmpty()) Text(value, fontSize = 20.sp, color = Ink)
            }
            content()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Frame("SETTINGS", bottomPadding = 0.dp) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 72.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Line("LANGUAGE", language.label.uppercase() + "  \u203A", onClick = onOpenLanguage) { }
                Line("SUN MODE (HIGH CONTRAST)", if (settings.sunMode) "ON" else "OFF") {
                    Switch(settings.sunMode, { onChange(settings.copy(sunMode = it)) })
                }
                Line("SUBTITLES", if (settings.subtitles) "ON" else "OFF") {
                    Switch(settings.subtitles, { onChange(settings.copy(subtitles = it)) })
                }
                Line("THE GUIDE SPEAKS", if (settings.sourcePortuguese) "PORTUGUESE" else "ENGLISH") {
                    Switch(settings.sourcePortuguese, { onChange(settings.copy(sourcePortuguese = it)) })
                }
                Line("TOUR SONGS VOLUME (BY LOCATION)", "${(settings.musicVolume * 100).roundToInt()}%") {
                    Slider(settings.musicVolume, { onChange(settings.copy(musicVolume = it)) }, valueRange = 0f..1f, colors = sliderColors)
                }
                Line("MUSIC PLAYER VOLUME (NOTE BUTTON)", "${(settings.playerVolume * 100).roundToInt()}%") {
                    Slider(settings.playerVolume, { onChange(settings.copy(playerVolume = it)) }, valueRange = 0f..1f, colors = sliderColors)
                }
                Line("EVEN OUT THE MUSIC", if (settings.leveling <= 0f) "OFF" else "${(settings.leveling * 100).roundToInt()}%") {
                    Slider(settings.leveling, { onChange(settings.copy(leveling = it)) }, valueRange = 0f..1f, colors = sliderColors)
                }
                Line("VOICE VOLUME", "${(settings.voiceVolume * 100).roundToInt()}%") {
                    Slider(settings.voiceVolume, { onChange(settings.copy(voiceVolume = it)) }, valueRange = 0.05f..1f, colors = sliderColors)
                }
                Line("MUSIC LEVEL WHILE THE VOICE SPEAKS", "${(settings.duckLevel * 100).roundToInt()}%") {
                    Slider(settings.duckLevel, { onChange(settings.copy(duckLevel = it)) }, valueRange = 0f..1f, colors = sliderColors)
                }
                Line("PAUSE THAT ENDS A SENTENCE", String.format(Locale.US, "%.1f s", settings.pauseMs / 1000f)) {
                    Slider(
                        settings.pauseMs / 1000f,
                        { onChange(settings.copy(pauseMs = (it * 10).roundToInt() * 100)) },
                        valueRange = 0.5f..3f, colors = sliderColors
                    )
                }
                // Claude Haiku 5.5 list price: $0.10 per million tokens in, $0.50 per million out. Speech recognition and the voice are free.
                val cost = usageInput * 0.10 / 1_000_000 + usageOutput * 0.50 / 1_000_000
                Line("TRANSLATION COST SO FAR", String.format(Locale.US, "about \$%.2f", cost)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            String.format(Locale.US, "%,d tokens in, %,d out", usageInput, usageOutput),
                            Modifier.weight(1f), fontSize = 16.sp, color = Ink.copy(alpha = 0.7f)
                        )
                        Text(
                            "RESET",
                            Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onResetUsage)
                                .background(TramYellow).padding(horizontal = 14.dp, vertical = 6.dp),
                            fontFamily = rememberTitleFont(), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink
                        )
                    }
                }
            }
        }
        FaintClose(onClose, Modifier.align(Alignment.BottomEnd).padding(8.dp))
    }
}

/**
 * Four brass screws, one in each corner of a notice plate: a round head with a darker rim and a slot
 * across it (each slot turned a different way, as screws never line up).
 */
private fun DrawScope.drawScrews(inset: Dp, radius: Dp) {
    val r = radius.toPx()
    val i = inset.toPx()
    val centers = listOf(
        Offset(i, i), Offset(size.width - i, i),
        Offset(i, size.height - i), Offset(size.width - i, size.height - i)
    )
    val slotDegrees = listOf(35f, -50f, 80f, 10f)
    centers.forEachIndexed { n, c ->
        drawCircle(Brass, r, c)
        drawCircle(BrassDark, r, c, style = Stroke(r * 0.25f)) // darker rim
        val a = Math.toRadians(slotDegrees[n].toDouble())
        val dx = (cos(a) * r * 0.8).toFloat()
        val dy = (sin(a) * r * 0.8).toFloat()
        drawLine(
            BrassDark,
            Offset(c.x - dx, c.y - dy),
            Offset(c.x + dx, c.y + dy),
            strokeWidth = r * 0.32f,
            cap = StrokeCap.Round
        )
    }
}
