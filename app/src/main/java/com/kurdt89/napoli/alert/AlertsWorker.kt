package com.kurdt89.napoli.alert

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class AlertsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private val ANM_FEEDS = listOf(
            "https://news.google.com/rss/search?q=site%3Aanm.it%2Fs%2Fnotizia-home%20(ANM%20OR%20Napoli)%20(metro%20OR%20funicolare)%20(guasto%20OR%20sospes%20OR%20interruzion%20OR%20ripristin%20OR%20sciopero)&hl=it&gl=IT&ceid=IT:it",
            "https://news.google.com/rss/search?q=site%3Ax.com%2Fanmnapoli%20(ANM%20OR%20Napoli)%20(metro%20OR%20funicolare)%20(sciopero%20OR%20sospesa%20OR%20guasto)&hl=it&gl=IT&ceid=IT:it",
            "https://www.bing.com/news/search?q=ANM+Napoli+metro+funicolare+guasto+sospesa+interruzione+ripristino+sciopero&format=rss"
        )
        private const val MIT_URL = "https://scioperi.mit.gov.it/mit2/public/scioperi?embed=true"
        private const val SCIOPERO_TPL_URL = "https://sciopero.net/settore/trasporto-pubblico-locale/"

        fun fetchAllAlerts(): List<TransportAlert> {
            val anm = ANM_FEEDS.flatMap { url ->
                try {
                    val xml = httpGet(url)
                    parseAnmRss(xml)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val mit = try {
                val html = httpGet(MIT_URL)
                parseMitHtml(html)
            } catch (_: Exception) {
                try {
                    val html = httpGet(SCIOPERO_TPL_URL)
                    parseScioperoNet(html)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            return (anm + mit)
                .distinctBy { it.id }
                .sortedByDescending { it.publishedTimestamp }
        }

        private fun httpGet(urlStr: String): String {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 7000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; NapoliTrasportiAlert/3.1)")
                setRequestProperty("Cache-Control", "no-cache")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }.also { conn.disconnect() }
        }

        private fun normalize(value: String): String {
            return Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replace(Regex("[\\u0300-\\u036f]"), "")
                .lowercase()
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        private fun decodeHtmlEntities(input: String): String {
            var s = input
            repeat(3) {
                s = s
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&#39;", "'")
                    .replace("&apos;", "'")
                    .replace("&nbsp;", " ")
                    .replace(Regex("&#(\\d+);")) { m ->
                        val code = m.groupValues[1].toIntOrNull()
                        if (code != null && code in 32..0x10FFFF) code.toChar().toString() else " "
                    }
                    .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
                        val code = m.groupValues[1].toIntOrNull(16)
                        if (code != null && code in 32..0x10FFFF) code.toChar().toString() else " "
                    }
            }
            return s
        }

        private fun htmlToText(html: String): String {
            val decoded = decodeHtmlEntities(html)
            return decoded
                .replace(Regex("<script\\b[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<style\\b[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("</(?:p|div|li|tr|h[1-6])\\s*>", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("<[^>]*>?", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<[^>]+"), " ")
                .replace(Regex("(?i)font\\s+color\\s*=\\s*[\"']?[^\"'\\s>]+"), " ")
                .replace(Regex("(?i)href\\s*=\\s*[\"']?[^\"'\\s>]+"), " ")
                .replace(Regex("(?i)\\b(?:style|class)\\s*=\\s*[\"'][^\"']*[\"']"), " ")
                .replace(Regex("&[a-zA-Z0-9#]+;?"), " ")
                .replace(Regex("[\\t\\r ]+"), " ")
                .replace(Regex("\\n\\s*"), "\n")
                .trim()
        }

        private fun xmlTag(xml: String, tag: String): String {
            val regex = Regex("<$tag(?:\\s[^>]*)?>([\\s\\S]*?)</$tag\\s*>", RegexOption.IGNORE_CASE)
            return regex.find(xml)?.groupValues?.get(1)
                ?.replace(Regex("^<!\\[CDATA\\["), "")
                ?.replace(Regex("\\]\\]>$"), "")
                ?.trim()
                ?: ""
        }

        private fun parseRssDate(raw: String): Pair<String, Long> {
            val cleaned = raw.trim()
            if (cleaned.isBlank()) return "" to 0L
            return try {
                val zdt = ZonedDateTime.parse(cleaned, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(ZoneId.of("Europe/Rome"))
                val formatted = zdt.format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ITALY))
                formatted to zdt.toInstant().toEpochMilli()
            } catch (_: Exception) {
                cleaned to 0L
            }
        }

        private fun parseAnmRss(xml: String): List<TransportAlert> {
            val items = Regex("<item(?:\\s[^>]*)?>([\\s\\S]*?)</item\\s*>", RegexOption.IGNORE_CASE)
                .findAll(xml)
                .map { it.groupValues[1] }
            val result = mutableListOf<TransportAlert>()
            for (item in items) {
                val titleRaw = htmlToText(xmlTag(item, "title"))
                val descRaw = htmlToText(xmlTag(item, "description"))
                val linkRaw = decodeHtmlEntities(xmlTag(item, "link")).trim()
                val (pubDateStr, pubTs) = parseRssDate(xmlTag(item, "pubDate"))

                val text = listOf(titleRaw, descRaw).filter { it.isNotBlank() }.joinToString(" · ")
                val n = normalize(text)
                if (n.isBlank()) continue

                val isStrike = Regex("scioper|astensione dal lavoro|agitazione sindacale").containsMatchIn(n)
                val isMetro = Regex("\\bmetro\\b|metropolitana").containsMatchIn(n)
                val isFunicular = Regex("funicolar|montesanto|mergellina|chiaia|centrale").containsMatchIn(n)
                if (!isStrike && !isMetro && !isFunicular) continue

                val action = Regex("guast|sospes|interrott|interruzion|chius|ritard|limit|ripristin|ultima corsa|prima corsa|fuori servizio|ferma|riattivat").containsMatchIn(n)
                if (!isStrike && !action) continue

                val resolved = Regex("revocat|annullat|riprende la circolazione|ripristinat|riapert|riattivat|torna alla normalita").containsMatchIn(n)
                val type = when {
                    isStrike -> "sciopero"
                    isFunicular && !isMetro -> "funicolari"
                    else -> "metro"
                }
                val title = when (type) {
                    "sciopero" -> "Sciopero ANM"
                    "funicolari" -> when {
                        n.contains("montesanto") -> "Funicolare Montesanto"
                        n.contains("mergellina") -> "Funicolare Mergellina"
                        n.contains("chiaia") -> "Funicolare Chiaia"
                        n.contains("centrale") -> "Funicolare Centrale"
                        else -> "Funicolari"
                    }
                    else -> {
                        val line = Regex("line[ae]\\s*([126])\\b").find(n)?.groupValues?.get(1)
                        if (line != null) "Metro Linea $line" else "Metro"
                    }
                }
                val id = "anm-${text.hashCode()}"
                result.add(
                    TransportAlert(
                        id = id,
                        type = type,
                        title = title,
                        message = text.take(500),
                        status = if (resolved) "risolto" else "in-corso",
                        source = "ANM / Rassegna stampa",
                        sourceUrl = linkRaw,
                        publishedAt = pubDateStr,
                        eventDate = "",
                        publishedTimestamp = pubTs
                    )
                )
            }
            return result
        }

        private fun parseItalianDate(value: String): LocalDate? {
            val match = Regex("(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](20\\d{2})").find(value) ?: return null
            return try {
                LocalDate.of(
                    match.groupValues[3].toInt(),
                    match.groupValues[2].toInt(),
                    match.groupValues[1].toInt()
                )
            } catch (_: Exception) {
                null
            }
        }

        private fun parseMitHtml(html: String): List<TransportAlert> {
            val zone = ZoneId.of("Europe/Rome")
            val today = LocalDate.now(zone)
            val maxDate = today.plusDays(60)
            val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)
            val rows = Regex("<tr\\b[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
                .findAll(html)
                .map { m ->
                    Regex("<t[dh]\\b[^>]*>([\\s\\S]*?)</t[dh]>", RegexOption.IGNORE_CASE)
                        .findAll(m.groupValues[1])
                        .map { htmlToText(it.groupValues[1]) }
                        .toList()
                }
                .toList()
            val results = mutableListOf<TransportAlert>()
            for (cells in rows) {
                if (cells.size < 4) continue
                val rowText = cells.joinToString(" · ")
                val date = parseItalianDate(cells[0]) ?: continue
                if (date.isBefore(today) || date.isAfter(maxDate)) continue

                val n = normalize(rowText)
                val isTpl = Regex("trasporto pubblico locale|\\btpl\\b|autobus|metropolitana|\\bmetro\\b|funicolar").containsMatchIn(n)
                val areaNaples = Regex("campania|napoli|\\banm\\b").containsMatchIn(n)
                val nationwide = n.contains("nazional") && isTpl
                if (!(areaNaples && isTpl || nationwide || n.contains("anm"))) continue

                val status = if (date.isAfter(today)) "programmato" else "in-corso"
                val ts = date.atStartOfDay(zone).toInstant().toEpochMilli()
                results.add(
                    TransportAlert(
                        id = "mit-$date-${rowText.hashCode()}",
                        type = "sciopero",
                        title = if (n.contains("anm")) "Sciopero · ANM" else "Sciopero · TPL",
                        message = rowText.take(500),
                        status = status,
                        source = "MIT · fonte ufficiale",
                        sourceUrl = MIT_URL,
                        publishedAt = "",
                        eventDate = date.format(dateFmt),
                        publishedTimestamp = ts
                    )
                )
            }
            return results
        }

        private fun parseScioperoNet(html: String): List<TransportAlert> {
            val zone = ZoneId.of("Europe/Rome")
            val today = LocalDate.now(zone)
            val maxDate = today.plusDays(60)
            val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)
            val lines = htmlToText(html).split("\n").map { it.trim() }.filter { it.isNotBlank() }
            val results = mutableListOf<TransportAlert>()
            for (i in lines.indices) {
                val date = parseItalianDate(lines[i]) ?: continue
                if (date.isBefore(today) || date.isAfter(maxDate)) continue
                val block = lines.subList(i + 1, minOf(i + 8, lines.size)).joinToString(" · ")
                val n = normalize(block)
                if (!Regex("napoli|campania|\\banm\\b|nazional").containsMatchIn(n)) continue
                val status = if (date.isAfter(today)) "programmato" else "in-corso"
                val ts = date.atStartOfDay(zone).toInstant().toEpochMilli()
                results.add(
                    TransportAlert(
                        id = "snet-$date-${block.hashCode()}",
                        type = "sciopero",
                        title = if (n.contains("anm")) "Sciopero · ANM" else "Sciopero · TPL",
                        message = block.take(500),
                        status = status,
                        source = "Sciopero.net",
                        sourceUrl = SCIOPERO_TPL_URL,
                        publishedAt = "",
                        eventDate = date.format(dateFmt),
                        publishedTimestamp = ts
                    )
                )
            }
            return results
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val storage = FavoritesStorage(applicationContext)
        if (!storage.isGlobalNotificationsEnabled()) return@withContext Result.success()

        try {
            val alerts = fetchAllAlerts()
            val favorites = storage.getFavorites().filter { it.notifyEnabled }
            val notifyAllStrikes = storage.isNotifyAllStrikes()
            val seen = storage.getSeenAlertIds().toMutableSet()
            val isFirstRun = seen.isEmpty()

            for (alert in alerts) {
                if (!seen.contains(alert.id)) {
                    seen.add(alert.id)
                    if (!isFirstRun && matches(alert, favorites, notifyAllStrikes)) {
                        NotificationHelper.sendAlert(applicationContext, alert)
                    }
                }
            }
            storage.saveSeenAlertIds(seen)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun matches(
        alert: TransportAlert,
        favorites: List<FavoriteLine>,
        notifyAllStrikes: Boolean
    ): Boolean {
        val text = "${alert.title} ${alert.message}".lowercase()
        if (alert.type == "sciopero") {
            if (notifyAllStrikes) return true
            return favorites.any { text.contains(it.label.lowercase()) }
        }
        return favorites.any { fav ->
            when (fav.type) {
                LineType.METRO -> {
                    val num = Regex("(\\d+)").find(fav.id)?.groupValues?.get(1)
                    if (num != null) Regex("linea\\s*$num\\b").containsMatchIn(text)
                    else text.contains("metro")
                }
                LineType.FUNICOLARE -> {
                    val key = fav.label.lowercase().replace("funicolare ", "").trim()
                    text.contains(key)
                }
                LineType.BUS -> {
                    val escaped = Regex.escape(fav.label.trim())
                    Regex("(?i)(?:^|[^a-z0-9])$escaped(?:$|[^a-z0-9])").containsMatchIn(text)
                }
            }
        }
    }
}
