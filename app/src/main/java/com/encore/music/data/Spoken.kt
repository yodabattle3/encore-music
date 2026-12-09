package com.encore.music.data

import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** A show with its episodes (newest first for podcasts, in order for audiobooks). */
data class ShowDetail(val show: Show, val episodes: List<Track>)

/**
 * Podcasts and audiobooks, from free public sources:
 *  - podcasts: Apple's podcast directory (with fyyd and gpodder as backups) and each show's own RSS feed;
 *  - audiobooks: LibriVox recordings (public domain) hosted on archive.org.
 */
object Spoken {

    data class Category(val label: String, val itunesId: Int)

    val PODCAST_CATEGORIES = listOf(
        Category("Comedy", 1303), Category("True crime", 1488), Category("News", 1489), Category("Sports", 1545),
        Category("Society", 1324), Category("Health", 1512), Category("Business", 1321), Category("History", 1487),
        Category("Science", 1533), Category("Tech", 1318), Category("TV & film", 1309), Category("Music", 1310),
        Category("Education", 1304), Category("Fiction", 1483), Category("Kids", 1305), Category("Arts", 1301),
    )

    val BOOK_SUBJECTS = listOf(
        "Mystery", "Adventure", "Science fiction", "Fantasy", "Horror", "Romance", "Humor",
        "Children", "Poetry", "History", "Philosophy", "Biography",
    )

    private val feedCache = ConcurrentHashMap<String, Pair<Long, ShowDetail>>()
    private const val CACHE_MS = 20 * 60 * 1000L

    // ---- Podcasts ----

    private fun country(): String = Locale.getDefault().country.lowercase().takeIf { it.length == 2 } ?: "us"

    suspend fun searchPodcasts(query: String): List<Show> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        runCatching { itunesSearch(q) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        runCatching { fyydSearch(q) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        return gpodderSearch(q)
    }

    private suspend fun itunesSearch(q: String): List<Show> {
        val o = Net.getJson("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=40&country=${country()}&term=${Net.enc(q)}").asObj()
        return o?.arr("results").orEmpty().mapNotNull { it.asObj()?.let(::fromItunes) }
    }

    private fun fromItunes(r: JsonObject): Show? {
        val feed = r.str("feedUrl")?.takeIf { it.startsWith("http") } ?: return null
        return Show(
            id = "feed:$feed",
            title = r.str("collectionName") ?: r.str("trackName") ?: return null,
            author = r.str("artistName").orEmpty(),
            artworkUrl = r.str("artworkUrl600") ?: r.str("artworkUrl100"),
        )
    }

    private suspend fun fyydSearch(q: String): List<Show> {
        val o = Net.getJson("https://api.fyyd.de/0.2/search/podcast?count=40&title=${Net.enc(q)}").asObj()
        return o?.arr("data").orEmpty().mapNotNull { e ->
            val p = e.asObj() ?: return@mapNotNull null
            val feed = p.str("xmlURL")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            Show("feed:$feed", p.str("title") ?: return@mapNotNull null, p.str("author").orEmpty(), p.str("imgURL") ?: p.str("layoutImageURL"))
        }
    }

    private suspend fun gpodderSearch(q: String): List<Show> =
        Net.getJson("https://gpodder.net/search.json?q=${Net.enc(q)}").asArr().orEmpty().mapNotNull { e ->
            val p = e.asObj() ?: return@mapNotNull null
            val feed = p.str("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            Show("feed:$feed", p.str("title") ?: return@mapNotNull null, p.str("author").orEmpty(), p.str("logo_url"))
        }

    /** Apple's top podcasts chart, optionally for one category. */
    suspend fun topPodcasts(category: Int? = null, limit: Int = 40): List<Show> {
        val genre = category?.let { "/genre=$it" }.orEmpty()
        val chart = Net.getJson("https://itunes.apple.com/${country()}/rss/toppodcasts/limit=$limit$genre/json").asObj()?.obj("feed")
        val entries = when (val e = chart?.get("entry")) {
            is JsonArray -> e.mapNotNull { it.asObj() }
            is JsonObject -> listOf(e)
            else -> emptyList()
        }
        val ids = entries.mapNotNull { it.obj("id")?.obj("attributes")?.str("im:id") }
        if (ids.isEmpty()) return emptyList()
        // The chart has no feed addresses, so look them all up in one go.
        val looked = Net.getJson("https://itunes.apple.com/lookup?entity=podcast&id=${ids.joinToString(",")}").asObj()
            ?.arr("results").orEmpty().mapNotNull { it.asObj() }
            .associateBy { (it["collectionId"] as? JsonPrimitive)?.contentOrNull }
        return ids.mapNotNull { id -> looked[id]?.let(::fromItunes) }
    }

    /** Loads a podcast feed or an audiobook, with a short cache so going back and forth is instant. */
    suspend fun load(showId: String, force: Boolean = false): ShowDetail {
        if (!force) feedCache[showId]?.let { (at, d) -> if (System.currentTimeMillis() - at < CACHE_MS) return d }
        val detail = when {
            showId.startsWith("feed:") -> loadFeed(showId.removePrefix("feed:"))
            showId.startsWith("book:") -> loadBook(showId.removePrefix("book:"))
            else -> throw IllegalArgumentException("Unknown show")
        }
        feedCache[showId] = System.currentTimeMillis() to detail
        return detail
    }

    /** Latest episodes from the shows you follow, newest first. */
    suspend fun newEpisodes(shows: List<Show>, perShow: Int = 3, maxAgeDays: Int = 30): List<Track> = coroutineScope {
        val limiter = Semaphore(4)
        val cutoff = System.currentTimeMillis() - maxAgeDays * 86_400_000L
        shows.filter { !it.book }.map { s ->
            async { limiter.withPermit { runCatching { load(s.id).episodes.take(perShow) }.getOrDefault(emptyList()) } }
        }.awaitAll().flatten().filter { it.addedAt == 0L || it.addedAt >= cutoff }.sortedByDescending { it.addedAt }
    }

    private suspend fun loadFeed(url: String): ShowDetail {
        val xml = Net.get(url)
        return withContext(Dispatchers.Default) { parseFeed(url, xml) }
    }

    private fun parseFeed(url: String, xml: String): ShowDetail {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // Many feeds use HTML entities such as &nbsp; that strict XML rejects.
        runCatching { p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        p.setInput(StringReader(xml))
        val showId = "feed:$url"
        var title = ""
        var author = ""
        var art: String? = null
        var description = ""
        val items = ArrayList<Item>()
        var item: Item? = null
        var inImage = false
        val path = ArrayList<String>()

        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT && items.size < 400) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = p.name.lowercase()
                    path += name
                    val it = item
                    when {
                        name == "item" || name == "entry" -> item = Item()
                        name == "image" && it == null -> inImage = true
                        name == "itunes:image" -> {
                            val href = p.getAttributeValue(null, "href")
                            if (it != null) it.art = href ?: it.art else if (art == null || href != null) art = href ?: art
                        }
                        name == "enclosure" && it != null -> {
                            val type = p.getAttributeValue(null, "type").orEmpty()
                            val u = p.getAttributeValue(null, "url")
                            if (u != null && (it.url == null || type.startsWith("audio"))) it.url = u
                        }
                        name == "media:content" && it != null && it.url == null -> {
                            val type = p.getAttributeValue(null, "type").orEmpty()
                            if (type.startsWith("audio")) it.url = p.getAttributeValue(null, "url")
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = p.text ?: ""
                    if (text.isNotBlank()) {
                        val tag = path.lastOrNull()
                        val it = item
                        if (it != null) {
                            when (tag) {
                                "title" -> it.title += text
                                "guid" -> it.guid += text
                                "pubdate" -> it.date += text
                                "itunes:duration" -> it.duration += text
                                "description", "itunes:summary", "content:encoded" ->
                                    if (it.description.length < 4000) it.description += text
                            }
                        } else {
                            when {
                                tag == "url" && inImage -> if (art == null) art = text.trim()
                                tag == "title" && !inImage && title.isEmpty() -> title = text.trim()
                                tag == "itunes:author" && author.isEmpty() -> author = text.trim()
                                (tag == "description" || tag == "itunes:summary") && description.isEmpty() -> description = text.trim()
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = p.name.lowercase()
                    if (name == "item" || name == "entry") {
                        item?.let { if (it.url != null) items += it }
                        item = null
                    }
                    if (name == "image") inImage = false
                    if (path.isNotEmpty()) path.removeAt(path.size - 1)
                }
            }
            // next() hands over CDATA and entities (&amp;) as ordinary text.
            event = runCatching { p.next() }.getOrElse { XmlPullParser.END_DOCUMENT }
        }
        val show = Show(showId, title.ifBlank { "Podcast" }, author, art, cleanText(description))
        val episodes = items.map { i ->
            Track(
                id = "pod:" + hash(i.guid.trim().ifEmpty { i.url!! }),
                title = cleanText(i.title).ifBlank { "Episode" },
                artist = show.title,
                album = show.title,
                artworkUrl = i.art ?: show.artworkUrl,
                streamUrl = i.url!!,
                durationMs = parseDuration(i.duration),
                source = Source.PODCAST,
                artistId = showId,
                genre = "Podcast",
                notes = cleanText(i.description).take(1500).ifBlank { null },
                addedAt = parseDate(i.date.trim()),
            )
        }.sortedByDescending { it.addedAt }
        return ShowDetail(show, episodes)
    }

    private class Item {
        var title = ""
        var guid = ""
        var date = ""
        var duration = ""
        var description = ""
        var url: String? = null
        var art: String? = null
    }

    // ---- Audiobooks (LibriVox on archive.org) ----

    private const val IA_SEARCH = "https://archive.org/advancedsearch.php"

    private fun cover(identifier: String) = "https://archive.org/services/img/$identifier"

    private suspend fun iaSearch(q: String, rows: Int): List<Show> {
        val url = "$IA_SEARCH?q=${Net.enc(q)}&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=creator" +
            "&sort%5B%5D=${Net.enc("downloads desc")}&rows=$rows&output=json"
        val docs = Net.getJson(url).asObj()?.obj("response")?.arr("docs").orEmpty()
        return docs.mapNotNull { d ->
            val o = d.asObj() ?: return@mapNotNull null
            val id = o.str("identifier") ?: return@mapNotNull null
            Show(
                id = "book:$id",
                title = (o.str("title") ?: return@mapNotNull null).substringBefore(", by ").trim(),
                author = joined(o["creator"]),
                artworkUrl = cover(id),
                book = true,
            )
        }
    }

    suspend fun popularBooks(subject: String? = null, rows: Int = 40): List<Show> {
        val extra = subject?.let { " AND subject:(${safe(it)})" }.orEmpty()
        return iaSearch("collection:librivoxaudio$extra", rows)
    }

    suspend fun searchBooks(query: String): List<Show> {
        val q = safe(query)
        if (q.isBlank()) return emptyList()
        return iaSearch("collection:librivoxaudio AND (title:($q) OR creator:($q))", 40)
    }

    private suspend fun loadBook(identifier: String): ShowDetail {
        val o = Net.getJson("https://archive.org/metadata/${Net.enc(identifier)}").asObj() ?: throw IllegalStateException("Book not found")
        val meta = o.obj("metadata")
        val title = meta?.str("title")?.substringBefore(", by ")?.trim() ?: identifier
        val author = joined(meta?.get("creator"))
        val show = Show("book:$identifier", title, author, cover(identifier), cleanText(meta?.str("description").orEmpty()), book = true)
        val files = o.arr("files").orEmpty().mapNotNull { it.asObj() }
            .filter { (it.str("name") ?: "").endsWith(".mp3", true) }
        // LibriVox items carry each chapter in several qualities: prefer the small 64 kbps copies.
        val preferred = files.filter { it.str("format") == "64Kbps MP3" }.ifEmpty {
            files.filter { it.str("source") == "original" }.ifEmpty { files }
        }
        val chapters = preferred.sortedWith(
            compareBy<JsonObject>({ it.str("track")?.substringBefore('/')?.trim()?.toIntOrNull() ?: Int.MAX_VALUE }, { it.str("name") }),
        ).mapIndexed { i, f ->
            val name = f.str("name")!!
            val path = name.split('/').joinToString("/") { Uri.encode(it) }
            Track(
                id = "pod:" + hash("$identifier/$name"),
                title = f.str("title")?.takeIf { it.isNotBlank() } ?: "Chapter ${i + 1}",
                artist = author.ifBlank { title },
                album = title,
                artworkUrl = show.artworkUrl,
                streamUrl = "https://archive.org/download/$identifier/$path",
                durationMs = parseDuration(f.str("length").orEmpty()),
                source = Source.PODCAST,
                artistId = show.id,
                genre = "Audiobook",
                addedAt = i.toLong(),
            )
        }
        return ShowDetail(show, chapters)
    }

    // ---- Helpers ----

    private fun safe(q: String) = q.replace(Regex("[^\\p{L}\\p{N} '-]"), " ").trim()

    private fun joined(e: JsonElement?): String = when (e) {
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
        is JsonPrimitive -> e.contentOrNull.orEmpty()
        else -> ""
    }

    fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(10).joinToString("") { "%02x".format(it) }

    /** "1:02:03", "62:03", "3723" or "3723.5" → milliseconds. */
    fun parseDuration(s: String): Long {
        val t = s.trim()
        if (t.isEmpty()) return 0
        if (':' in t) {
            val parts = t.split(':').map { it.trim().toDoubleOrNull() ?: return 0 }
            return (parts.fold(0.0) { acc, v -> acc * 60 + v } * 1000).toLong()
        }
        return ((t.toDoubleOrNull() ?: 0.0) * 1000).toLong()
    }

    private val dateFormats = listOf(
        "EEE, d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss zzz", "EEE, d MMM yyyy HH:mm Z",
        "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd",
    )

    private fun parseDate(s: String): Long {
        if (s.isEmpty()) return 0
        for (f in dateFormats) {
            val parsed = runCatching { SimpleDateFormat(f, Locale.US).apply { isLenient = true }.parse(s) }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return 0
    }

    private val tags = Regex("<[^>]+>")
    private val spaces = Regex("[ \\t]+")
    private val blankLines = Regex("\\n{3,}")

    /** Turns HTML show notes into plain text. */
    fun cleanText(html: String): String {
        if (html.isBlank()) return ""
        val withBreaks = html.replace(Regex("(?i)<br\\s*/?>|</p>|</li>"), "\n")
        val text = tags.replace(withBreaks, "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&#8217;", "’").replace("&#8220;", "“").replace("&#8221;", "”")
        return blankLines.replace(spaces.replace(text, " ").lines().joinToString("\n") { it.trim() }, "\n\n").trim()
    }
}
