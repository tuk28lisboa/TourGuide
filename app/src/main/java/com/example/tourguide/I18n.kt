package com.example.tourguide

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

/** The tour's original language is English; every other language is a translation of it. */
enum class Lang(val code: String, val label: String, val mlKitCode: String?) {
    EN("en", "English", null),
    PT("pt", "Portuguese", "pt"),
    ES("es", "Spanish", "es"),
    FR("fr", "French", "fr"),
    DE("de", "German", "de"),
    IT("it", "Italian", "it"),
    NL("nl", "Dutch", "nl"),
    ZH("zh", "Chinese", "zh"),
    JA("ja", "Japanese", "ja"),
    KO("ko", "Korean", "ko"),
    EL("el", "Greek", "el");

    companion object {
        fun fromCode(code: String?) = entries.firstOrNull { it.code == code } ?: EN
    }
}

/**
 * Looks text up for the current language: first the app's own fixed texts (written by hand below),
 * then the machine translations of the tour's descriptions and captions (see [ContentTranslator]).
 * Anything without a translation is shown in English.
 */
class I18n(val lang: Lang, private val content: Map<String, String>) {
    fun tr(text: String): String {
        if (lang == Lang.EN || text.isBlank()) return text
        return UiStrings.table[lang]?.get(text) ?: content[text] ?: text
    }
}

val LocalI18n = compositionLocalOf { I18n(Lang.EN, emptyMap()) }

/** Translates [text] into the language chosen on the tablet. */
@Composable
fun tr(text: String): String = LocalI18n.current.tr(text)

/** The app's own fixed texts, keyed by their English wording. Titles are upper case like the English ones. */
object UiStrings {
    private const val LOOKING = "Looking for your location… Without internet, the first GPS fix can take a few minutes and needs a clear view of the sky."

    val table: Map<Lang, Map<String, String>> = mapOf(
        Lang.PT to mapOf(
            "WHERE ARE WE?" to "ONDE ESTAMOS?",
            "ENJOYING THE TOUR?" to "A GOSTAR DO PASSEIO?",
            "DID YOU ENJOY THE TOUR?" to "GOSTOU DO PASSEIO?",
            "MONUMENTS" to "MONUMENTOS",
            "WHAT ARE WE LISTENING TO?" to "O QUE ESTAMOS A OUVIR?",
            "ALL SONGS, SHUFFLED" to "TODAS AS MÚSICAS, ALEATÓRIO",
            "Getting the next song ready…" to "A preparar a próxima música…",
            "If you enjoyed the tour" to "Se gostou do passeio",
            "Please leave me a review" to "Deixe-me uma avaliação",
            "Go to" to "Vá a",
            "Or scan the QR code" to "Ou leia o código QR",
            "No photos" to "Sem fotografias",
            "Updating content…" to "A atualizar o conteúdo…",
            "LANGUAGE" to "IDIOMA",
            LOOKING to "A procurar a sua localização… Sem internet, a primeira localização GPS pode demorar alguns minutos e precisa de uma vista desimpedida do céu."
        ),
        Lang.ES to mapOf(
            "WHERE ARE WE?" to "¿DÓNDE ESTAMOS?",
            "ENJOYING THE TOUR?" to "¿DISFRUTANDO DEL RECORRIDO?",
            "DID YOU ENJOY THE TOUR?" to "¿LE HA GUSTADO EL RECORRIDO?",
            "MONUMENTS" to "MONUMENTOS",
            "WHAT ARE WE LISTENING TO?" to "¿QUÉ ESTAMOS ESCUCHANDO?",
            "ALL SONGS, SHUFFLED" to "TODAS LAS CANCIONES, EN ALEATORIO",
            "Getting the next song ready…" to "Preparando la siguiente canción…",
            "If you enjoyed the tour" to "Si ha disfrutado del recorrido",
            "Please leave me a review" to "Déjeme una reseña",
            "Go to" to "Vaya a",
            "Or scan the QR code" to "O escanee el código QR",
            "No photos" to "Sin fotos",
            "Updating content…" to "Actualizando el contenido…",
            "LANGUAGE" to "IDIOMA",
            LOOKING to "Buscando su ubicación… Sin internet, la primera señal GPS puede tardar unos minutos y necesita una vista despejada del cielo."
        ),
        Lang.FR to mapOf(
            "WHERE ARE WE?" to "OÙ SOMMES-NOUS ?",
            "ENJOYING THE TOUR?" to "VOUS PROFITEZ DE LA VISITE ?",
            "DID YOU ENJOY THE TOUR?" to "AVEZ-VOUS AIMÉ LA VISITE ?",
            "MONUMENTS" to "MONUMENTS",
            "WHAT ARE WE LISTENING TO?" to "QU’ÉCOUTONS-NOUS ?",
            "ALL SONGS, SHUFFLED" to "TOUTES LES CHANSONS, EN ALÉATOIRE",
            "Getting the next song ready…" to "Préparation du prochain morceau…",
            "If you enjoyed the tour" to "Si vous avez apprécié la visite",
            "Please leave me a review" to "Laissez-moi un avis",
            "Go to" to "Rendez-vous sur",
            "Or scan the QR code" to "Ou scannez le code QR",
            "No photos" to "Aucune photo",
            "Updating content…" to "Mise à jour du contenu…",
            "LANGUAGE" to "LANGUE",
            LOOKING to "Recherche de votre position… Sans internet, le premier signal GPS peut prendre quelques minutes et nécessite une vue dégagée du ciel."
        ),
        Lang.DE to mapOf(
            "WHERE ARE WE?" to "WO SIND WIR?",
            "ENJOYING THE TOUR?" to "GEFÄLLT IHNEN DIE TOUR?",
            "DID YOU ENJOY THE TOUR?" to "HAT IHNEN DIE TOUR GEFALLEN?",
            "MONUMENTS" to "DENKMÄLER",
            "WHAT ARE WE LISTENING TO?" to "WAS HÖREN WIR GERADE?",
            "ALL SONGS, SHUFFLED" to "ALLE SONGS, ZUFÄLLIG",
            "Getting the next song ready…" to "Der nächste Song wird vorbereitet…",
            "If you enjoyed the tour" to "Wenn Ihnen die Tour gefallen hat",
            "Please leave me a review" to "Hinterlassen Sie mir bitte eine Bewertung",
            "Go to" to "Gehen Sie auf",
            "Or scan the QR code" to "Oder scannen Sie den QR-Code",
            "No photos" to "Keine Fotos",
            "Updating content…" to "Inhalt wird aktualisiert…",
            "LANGUAGE" to "SPRACHE",
            LOOKING to "Standort wird gesucht… Ohne Internet kann die erste GPS-Ortung einige Minuten dauern und braucht freie Sicht zum Himmel."
        ),
        Lang.IT to mapOf(
            "WHERE ARE WE?" to "DOVE SIAMO?",
            "ENJOYING THE TOUR?" to "VI STA PIACENDO IL TOUR?",
            "DID YOU ENJOY THE TOUR?" to "VI È PIACIUTO IL TOUR?",
            "MONUMENTS" to "MONUMENTI",
            "WHAT ARE WE LISTENING TO?" to "COSA STIAMO ASCOLTANDO?",
            "ALL SONGS, SHUFFLED" to "TUTTE LE CANZONI, IN ORDINE CASUALE",
            "Getting the next song ready…" to "Preparazione della prossima canzone…",
            "If you enjoyed the tour" to "Se il tour vi è piaciuto",
            "Please leave me a review" to "Lasciatemi una recensione",
            "Go to" to "Andate su",
            "Or scan the QR code" to "Oppure inquadrate il codice QR",
            "No photos" to "Nessuna foto",
            "Updating content…" to "Aggiornamento dei contenuti…",
            "LANGUAGE" to "LINGUA",
            LOOKING to "Ricerca della vostra posizione… Senza internet, il primo segnale GPS può richiedere alcuni minuti e serve una visuale libera del cielo."
        ),
        Lang.NL to mapOf(
            "WHERE ARE WE?" to "WAAR ZIJN WE?",
            "ENJOYING THE TOUR?" to "GENIET U VAN DE TOUR?",
            "DID YOU ENJOY THE TOUR?" to "HEEFT U GENOTEN VAN DE TOUR?",
            "MONUMENTS" to "MONUMENTEN",
            "WHAT ARE WE LISTENING TO?" to "WAAR LUISTEREN WE NAAR?",
            "ALL SONGS, SHUFFLED" to "ALLE NUMMERS, WILLEKEURIG",
            "Getting the next song ready…" to "Het volgende nummer wordt klaargezet…",
            "If you enjoyed the tour" to "Als u van de tour hebt genoten",
            "Please leave me a review" to "Laat een recensie voor me achter",
            "Go to" to "Ga naar",
            "Or scan the QR code" to "Of scan de QR-code",
            "No photos" to "Geen foto’s",
            "Updating content…" to "Inhoud wordt bijgewerkt…",
            "LANGUAGE" to "TAAL",
            LOOKING to "Uw locatie wordt gezocht… Zonder internet kan de eerste gps-fix enkele minuten duren en is een vrij zicht op de lucht nodig."
        ),
        Lang.ZH to mapOf(
            "WHERE ARE WE?" to "我们在哪里？",
            "ENJOYING THE TOUR?" to "游览愉快吗？",
            "DID YOU ENJOY THE TOUR?" to "您喜欢这次游览吗？",
            "MONUMENTS" to "名胜古迹",
            "WHAT ARE WE LISTENING TO?" to "我们在听什么？",
            "ALL SONGS, SHUFFLED" to "全部歌曲（随机播放）",
            "Getting the next song ready…" to "正在准备下一首歌曲…",
            "If you enjoyed the tour" to "如果您喜欢这次游览",
            "Please leave me a review" to "请给我留下评价",
            "Go to" to "请访问",
            "Or scan the QR code" to "或扫描二维码",
            "No photos" to "没有照片",
            "Updating content…" to "正在更新内容…",
            "LANGUAGE" to "语言",
            LOOKING to "正在查找您的位置…没有网络时，首次 GPS 定位可能需要几分钟，并且需要开阔的天空视野。"
        ),
        Lang.JA to mapOf(
            "WHERE ARE WE?" to "ここはどこ？",
            "ENJOYING THE TOUR?" to "ツアーは楽しんでいますか？",
            "DID YOU ENJOY THE TOUR?" to "ツアーはいかがでしたか？",
            "MONUMENTS" to "名所・史跡",
            "WHAT ARE WE LISTENING TO?" to "いま聴いている曲は？",
            "ALL SONGS, SHUFFLED" to "全曲シャッフル",
            "Getting the next song ready…" to "次の曲を準備しています…",
            "If you enjoyed the tour" to "ツアーを楽しんでいただけたら",
            "Please leave me a review" to "レビューをお願いします",
            "Go to" to "アクセスはこちら：",
            "Or scan the QR code" to "またはQRコードをスキャン",
            "No photos" to "写真はありません",
            "Updating content…" to "コンテンツを更新しています…",
            "LANGUAGE" to "言語",
            LOOKING to "現在地を検索しています…インターネットがない場合、最初のGPS測位に数分かかることがあり、空が開けた場所が必要です。"
        ),
        Lang.KO to mapOf(
            "WHERE ARE WE?" to "여기는 어디일까요?",
            "ENJOYING THE TOUR?" to "투어가 즐거우신가요?",
            "DID YOU ENJOY THE TOUR?" to "투어가 마음에 드셨나요?",
            "MONUMENTS" to "명소",
            "WHAT ARE WE LISTENING TO?" to "지금 무엇을 듣고 있을까요?",
            "ALL SONGS, SHUFFLED" to "전체 노래 셔플",
            "Getting the next song ready…" to "다음 노래를 준비하는 중…",
            "If you enjoyed the tour" to "투어가 즐거우셨다면",
            "Please leave me a review" to "리뷰를 남겨 주세요",
            "Go to" to "주소:",
            "Or scan the QR code" to "또는 QR 코드를 스캔하세요",
            "No photos" to "사진 없음",
            "Updating content…" to "콘텐츠 업데이트 중…",
            "LANGUAGE" to "언어",
            LOOKING to "현재 위치를 찾는 중… 인터넷이 없으면 첫 GPS 위치 확인에 몇 분이 걸릴 수 있으며 하늘이 탁 트인 곳이 필요합니다."
        ),
        Lang.EL to mapOf(
            "WHERE ARE WE?" to "ΠΟΥ ΒΡΙΣΚΟΜΑΣΤΕ;",
            "ENJOYING THE TOUR?" to "ΣΑΣ ΑΡΕΣΕΙ Η ΞΕΝΑΓΗΣΗ;",
            "DID YOU ENJOY THE TOUR?" to "ΣΑΣ ΑΡΕΣΕ Η ΞΕΝΑΓΗΣΗ;",
            "MONUMENTS" to "ΜΝΗΜΕΙΑ",
            "WHAT ARE WE LISTENING TO?" to "ΤΙ ΑΚΟΥΜΕ;",
            "ALL SONGS, SHUFFLED" to "ΟΛΑ ΤΑ ΤΡΑΓΟΥΔΙΑ, ΤΥΧΑΙΑ ΣΕΙΡΑ",
            "Getting the next song ready…" to "Προετοιμασία του επόμενου τραγουδιού…",
            "If you enjoyed the tour" to "Αν σας άρεσε η ξενάγηση",
            "Please leave me a review" to "Αφήστε μου μια κριτική",
            "Go to" to "Μεταβείτε στο",
            "Or scan the QR code" to "Ή σαρώστε τον κωδικό QR",
            "No photos" to "Χωρίς φωτογραφίες",
            "Updating content…" to "Ενημέρωση περιεχομένου…",
            "LANGUAGE" to "ΓΛΩΣΣΑ",
            LOOKING to "Αναζήτηση της τοποθεσίας σας… Χωρίς internet, η πρώτη εύρεση θέσης GPS μπορεί να διαρκέσει μερικά λεπτά και χρειάζεται καθαρή θέα προς τον ουρανό."
        )
    )
}
