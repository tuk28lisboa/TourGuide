package com.example.tourguide

import android.graphics.Typeface as AndroidTypeface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface

/*
 * Look and feel taken from the Tuk 28 website (tuk28.pt), "tram edition": cream paper, a black
 * destination-sign bar with a yellow rule, tram-yellow tickets, red and brass accents, and a
 * condensed uppercase display font. The hex codes are the website's own colour tokens; change them
 * here and every screen follows.
 */
val Cream = Color(0xFFF4EAD0)      // page background
val Paper = Color(0xFFFFF9E8)      // cards, tickets, plates
val Ink = Color(0xFF1D1913)        // main text and borders
val Muted = Color(0xFF5F5240)      // secondary text
val LineTan = Color(0xFFD9C795)    // thin rules, empty photo frames
val TramYellow = Color(0xFFF0B323) // the tram: ticket headers, buttons, rails
val TramRed = Color(0xFFB8321B)    // accents and links
val Brass = Color(0xFFA9772C)      // screws, frames
val BrassDark = Color(0xFF5E4116)  // screw rims and slots
val Wood = Color(0xFF4E3219)       // plain wood panel (music player)
val OnWood = Color(0xFFF6EBCB)     // cream text on dark panels
val Sign = Color(0xFF14110D)       // destination-sign black
val Amber = Color(0xFFF6C453)      // amber lettering on the sign

private val TramColors = lightColorScheme(
    primary = TramYellow,
    onPrimary = Ink,
    secondary = TramRed,
    onSecondary = Color.White,
    background = Cream,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = LineTan,
    onSurfaceVariant = Muted
)

@Composable
fun TourTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TramColors, content = content)
}

/**
 * Display font for titles, ticket headers and buttons. The website uses Oswald (a condensed
 * uppercase face). Without internet access I could not bundle it, so the app uses the tablet's own
 * bold condensed font, which looks close. To use Oswald exactly, put Oswald-Bold.ttf in
 * app/src/main/res/font/ and name it display_font.ttf; it is picked up automatically.
 */
@Composable
fun rememberTitleFont(): FontFamily {
    val context = LocalContext.current
    return remember(context) {
        val id = context.resources.getIdentifier("display_font", "font", context.packageName)
        if (id != 0) {
            FontFamily(Font(id, FontWeight.Bold))
        } else {
            FontFamily(Typeface(AndroidTypeface.create("sans-serif-condensed", AndroidTypeface.BOLD)))
        }
    }
}
