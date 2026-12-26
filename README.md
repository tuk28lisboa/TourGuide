*This app was made with AI (Claude, by Anthropic).*

# Tour Guide

Two parts:

- **`app/`**: the Android tablet app for tourists (Kotlin + Jetpack Compose). It has no editing screens. It shows "Where are we?" with the monument closest to the tablet's GPS position, and a small "What are we listening to?" card in the lower right while an mp3 is playing.
- **`admin/`**: your private admin tool. Open `admin/index.html` in Chrome or Edge on your computer. You add monuments, photos and mp3s there, place them on a map, and export a single `content.zip` for the tablet.

## 1. Build the app

1. Every push to `main` is built by GitHub Actions (`.github/workflows/build.yml`). Open the repository's **Releases** page and install `TourGuide-1.<n>.apk` on the tablet. The version number is the build run number, so it goes up by itself; a second APK, `TourGuide-1.<n>-fallback-full-size.apk`, is the same app with all four CPU types. Only the latest 10 releases are kept.
2. The API key for the live translator is the GitHub secret `ANTHROPIC_API_KEY` (Settings, Secrets and variables, Actions). It is built into the APK and is never stored in the repository. The signing key is in the secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. (Android Studio also works: open this folder and press Run.)
3. First launch: allow **precise location** when asked. Also make sure Location is switched on in the tablet's quick settings.

## 2. Create the content (admin tool)

Open `admin/index.html` (needs internet for the map and the zip library; everything you add stays on your computer).

- **Circle or hand-drawn area**: every monument and every audio spot can use either shape. Choose **Circle** (click the map for the centre and type a radius) or **Hand-drawn area**: click the map to place the corners in order around the area (at least 3), then press "Finish drawing". Drag a corner to move it, right-click a corner to delete it, "Add corners" extends the outline, "Remove last corner" undoes. Everywhere below, "circle" also means a hand-drawn area, and "15 m beyond the radius" means 15 m outside the edge. Very small or narrow shapes can flicker because GPS is only accurate to about 5-15 m; keep them at least 30-40 m wide. In `content.json` a drawn area is an optional `"area": [[lat, lon], ...]` on the monument or audio entry; without it the circle is used. When overlapping areas compete, the one whose middle is nearest wins.
- **Monuments**: name, description, photos (shown in the order you set, as a slideshow, each with an optional short caption such as "Interior" or "Aerial view" that appears in the lower left corner of the photo), a spot on the map, and a radius. The monument appears on the tablet when it is within that radius of the spot (the blue circle on the map).
- **Audio**: add one or more mp3 files and click the map to say where they should play. They play one after the other, in the order listed (use the arrows to reorder), as if they were one long song. The orange circle is the radius: when the tablet enters it, the first track starts. The title, artist, year and cover art come from each mp3's own tags (the admin tool previews them), so add them to the files with any tag editor (for example MP3Tag or Kid3).
- **Video ads**: add an MP4 file (H.264 video with sound plays on nearly every tablet; WebM also works) and say how often it plays (every N minutes). Video ads have no place on the map. The admin tool previews the video. Videos make `content.zip` large, so keep them short and compressed.
- The buttons at the top of the map show **Both**, **Monuments** only, or **Songs** only. A hidden item can't be moved by clicking the map.
- Work is autosaved in your browser. **Export content.zip** when you're done. **Open existing content.zip** reloads a pack so you can keep editing later.

The map uses Esri's street and satellite maps, which work when you simply double-click `admin/index.html`. A third choice in the layer button (top right of the map), "OpenStreetMap", is refused by OpenStreetMap when the page is opened straight from a file. If you want that one, run a small local server: open a terminal in the `admin` folder, run `python3 -m http.server 8000` (on Windows `py -m http.server 8000`), and open `http://localhost:8000` in Chrome or Edge. Your autosaved work lives in the browser under that address, so use the same way of opening it each time, or export a `content.zip` first and reopen it.

## 3. Put the content on the tablet

No cable needed. Get `content.zip` onto the tablet any way you like (email it to yourself, Google Drive, a messaging app, Bluetooth, a USB stick) so that it lands in the tablet's **Download** folder, which is where browsers and most apps save downloads. You can also put it in `Documents/TourGuide`.

First time only: when the app starts with no content installed, Android opens a Settings page called **All files access**. Switch it on for the app and press back. (The app only looks in the Download folder and `Documents/TourGuide` for files named like `content*.zip`. On Android 10 and older it asks for the normal storage permission instead.)

After that, every time the app starts or comes back to the screen it checks for a newer `content.zip` and installs it. A second download called `content (1).zip` works too; the newest file wins, and a file that isn't a valid pack is ignored. To update the tour, download the new `content.zip` onto the tablet and reopen the app. Tourists can't reach any of this from the app.

(The old location, `Android/data/com.example.tourguide/files/`, still works if you ever copy by cable, and needs no permission.)

## How it behaves

- A monument is shown while the tablet is inside its radius. Outside every circle (including before the first stop) the screen shows the review request with the QR code. Its text is in `TourScreen.kt` and the QR picture is `app/src/main/res/drawable-nodpi/review_qr.png`; replace that file to change the QR code. Leaving a circle needs 15 m more than the radius, so GPS jitter at the edge doesn't make the screen flicker. If circles overlap, walking into a new one shows that monument, and the screen keeps showing it until the tablet leaves its circle.
- The tracks of an audio spot start from the first one when the tablet enters its circle, play one after another, and fade out over about two seconds as soon as the tablet leaves the area (and crossfade into the next song if the tablet enters another area while still in the first) (partway through a track if need be). They only start again after the tablet has gone more than 15 m beyond the circle and come back in (so GPS wobble at the edge can't restart them over and over). Entering a different audio circle switches to that spot's tracks. The whole list counts as one song for all of this.
- A video ad plays every N minutes (set per ad in the admin tool), wherever the tablet is; each ad's counter starts when the app starts. It only starts while no monument is on screen (the review screen and the "looking for your location" message count as no monument) and no other screen is open (monument list, review screen, music player). If it falls due earlier it waits until then, and its counter restarts when it ends. It plays once with sound in a bordered window that takes up most of the screen; a song that is playing fades out (about a second) before the ad and fades back in afterwards, continuing where it stopped (unless the tablet has left that song's circle meanwhile). It closes when the video ends or when the faint ✕ in the lower right corner is tapped. If two ads are due, the one that has waited longest plays first. An ad that can't be played is skipped.
- The "What are we listening to?" card shows the song name, the artist, and the year (each line only if the file has that tag). It disappears when the last track ends or playback is stopped.
- The "What are we listening to?" card floats over the lower right corner and does not shrink the photo or text area. If a long description runs down to the card, scroll the description up and the last lines clear it.
- Very faint, wide and short (pill-shaped) buttons sit in the lower right corner of the main screen (you will only see them if you know where to look): **circle** (○ off, ● on) switches the live translator (see below); **gear** opens Settings; **star** opens "Did you enjoy the tour?" (the review screen with the QR code; the location's song stops and no song card is shown there); **three lines** opens the list of all monuments, alphabetically, where tapping one shows it with its photo slideshow wherever the tablet is; **music note** (only if the tour has songs) opens a music player that plays every song in shuffle, with the "What are we listening to?" card almost full screen. Pause/resume and skip buttons, equally faint, sit just left of the other buttons in the lower right corner: they appear in the music player and, on the main screen and a monument opened from the list, whenever a song from the tablet's location is playing (skip jumps to the spot's next track, and after the last track goes back to the first; a paused song stays paused through a video ad, when you leave its area and when you walk into another song's area, until you press resume). Each of these screens has a faint **✕** in the lower right corner (and the tablet's back key does the same), which returns to the main screen showing the monument for the tablet's location. The song for the current location is stopped while the music player or the review screen is open, and starts again from its first track when you close it, if the tablet is inside that circle. The monument list leaves the location's song playing.
- The screen stays on and the status bars are hidden. For a locked-down tablet, switch on **screen pinning** in Android settings (Security > App pinning) so tourists can't leave the app.
- The app must stay in the foreground for GPS-triggered audio to work.
- Works fully offline once the content is on the tablet, but finding the location offline is slower: with no internet the tablet has to find its position from GPS satellites alone. That needs a clear view of the sky (it often fails indoors) and the first fix can take a few minutes. Before a tour, switch on the tablet outside with Location turned on and wait until the screen stops saying "Looking for your location…". Tablets without a GPS chip (some Wi-Fi-only models) can only find their position through the internet or Wi-Fi networks, and cannot work offline. The app uses a position that is less than 5 minutes old straight away when it starts.

## Project notes

- minSdk 24 (Android 7.0), compileSdk 34, Kotlin 2.0, Compose BOM 2024.09, Coil for photos.
- Look and feel: taken from the Tuk 28 website (tuk28.pt), tram edition: cream paper, a black destination-sign bar with the screen title at the left, the small TUK | 28 plate at the right and a yellow rule, tram-yellow rules, buttons and cover cards, notice plates with brass slotted screws in all four corners (the review text, the song on the music player, and the small "What are we listening to?" card in the corner), the same sign-bar layout as the review screen (the music player: album cover card on the left, song on a plate on the right), red and brass accents. All colours live in `app/src/main/java/com/example/tourguide/Theme.kt` and are the website's own tokens; change the hex codes there and the whole screen follows. The plate in the header is `app/src/main/res/drawable-nodpi/tuk28_logo.png`.
- Display font: the website uses Oswald, a condensed uppercase face. It could not be bundled here, so the app uses the tablet's own bold condensed font, which looks close. To use Oswald exactly, download Oswald-Bold.ttf, save it as `app/src/main/res/font/display_font.ttf` (create the `font` folder) and rebuild; it is picked up automatically.
- The first release has the default Android launcher icon and app name "Tour Guide". Change the label in `app/src/main/res/values/strings.xml` and the package name in `app/build.gradle.kts` if you want.
- The Gradle wrapper jar isn't included. Android Studio sets Gradle up itself from `gradle/wrapper/gradle-wrapper.properties`.


## Updating content over the internet (no cable, no zip)

Besides copying a `content.zip` to the tablet, content can be published online and the tablet downloads it by itself.

**One-time setup**
1. Turn the admin page into a website: on GitHub open the repository, Settings, Pages, "Deploy from a branch", branch `main`, folder `/ (root)`, Save. A minute later the admin page is at `https://tuk28lisboa.github.io/tourguide/admin/` and works in a phone browser.
2. Create an access token: GitHub, your profile picture, Settings, Developer settings, Personal access tokens, Fine-grained tokens, Generate new token. Repository access: only `tourguide`. Permissions: Repository permissions, Contents: Read and write. Copy the token.
3. In the admin page press the gear button and paste the repository (`tuk28lisboa/tourguide`) and the token. They stay in that browser only.

**Every time**
- Open the admin page, change things, press **Publish to tablet**. Only files GitHub doesn't have yet are uploaded (up to about 70 MB per file) (a file is identified by a fingerprint of its contents), so adding one photo is quick even on a phone. Keep the page open until it says "Published".
- **Load published** fills the admin page with what is currently published (photos, songs and videos stay online and are just shown from there). Use it on a new phone or browser.
- The tablet checks every 10 minutes while the app is open, and whenever it is opened, and downloads only what it is missing. "Updating content... 3 of 12" appears in the lower left corner meanwhile. Without internet, or if anything fails, it keeps the content it has.
- The published files are public (they live on the `content` branch of the public repository, which is rewritten as a single fresh commit on every publish so old versions don't pile up). Anyone with the link could download them.
- `Export content.zip` and the Download-folder route still work as before.


## Languages

The tour's original language is English: write monument descriptions and photo captions in English in the admin page. A faint button at the lower right of the main screen, showing the current language code (EN), opens a menu with English, Portuguese, Spanish, French, German, Italian, Dutch, Chinese, Japanese and Korean and Greek (the names are in English on purpose). Choosing one switches the whole app:

- The app's own texts (titles, the review screen, messages) are translated by hand in `I18n.kt` (`UiStrings`). Edit them there if you want different wording.
- Descriptions and photo captions are translated on the tablet by Google's offline translator (ML Kit). Each language needs a one-time download of about 30 MB while the tablet is online ("Downloading Portuguese..." and "Translating 3 of 12..." appear in the lower left corner). After that it works without internet, and translations are remembered, so each text is translated only once. When you publish new or changed texts, they are translated the next time the app has internet.
- Better translations: the machine translation is only a fallback. On the `translations` branch of the repository there is one file per language (`pt.json`, `es.json`, ... `ko.json`), each mapping an exact English text to its translation. The app downloads them with the rest of the content and prefers them over the machine translation. Ask Claude to translate after each publish; it writes these files. If the English text changes, the machine translation is used for it until the new translation is added.
- Monument names, song titles and artists are not translated. Until a translation exists, the English text is shown.
- The chosen language is remembered when the app restarts.
- Every language's carefully made translations are downloaded whenever the tablet is online (at most once an hour), so a tablet that is usually offline has them all.


## Live translator and Settings

The circle button switches the live translator. It listens to the guide with the tablet's microphone (English or Portuguese, set in Settings), has Claude translate each sentence into the tablet's language, and speaks it with the tablet's own voice. It needs internet. Music is turned down while the translation is spoken, and the microphone rests during video ads. Monument names and the **Glossary** (a button in the admin page) are given to the translator so places and dishes keep their proper names. If it cannot hear or translate, a short English message appears for ten seconds.

The gear opens Settings: language, sun mode (high contrast for bright light), subtitles, which language the guide speaks, volume of the tour songs, of the music player and of the voice, a voice boost (extra gain in dB for a quiet speaker), how much the music is turned down while the voice speaks, how long a pause ends a sentence, **Even out the music** (a built-in compressor that makes quiet and loud songs sound alike; strength slider) and the translation cost so far (with Reset).
