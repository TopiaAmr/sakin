package app.sakin.launcher.feed

import android.content.Context
import android.text.Html
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

enum class FeedKind { NEWS, TUTORIAL }

data class FeedItem(
    val title: String,
    val url: String,
    val source: String,
    val time: Long,
    val kind: FeedKind,
    /** Hacker News points, 0 for other sources. */
    val points: Int = 0,
    /** A lab announcement or a story the HN crowd pushed very high. */
    val big: Boolean = false,
    /** Looks like a hands-on tutorial ("How to…", "Build…", "Step by step…"). */
    val guide: Boolean = false,
)

data class FeedData(val items: List<FeedItem>, val fetchedAt: Long)

/**
 * AI news (labs, tech press, Hacker News' most-upvoted AI stories) and Medium tutorials, from
 * public RSS / JSON endpoints. Requests carry no personal data; results are cached in a file.
 */
class FeedRepository(private val context: Context) {
    private val cacheFile get() = File(context.filesDir, "feed_cache.json")

    fun cached(): FeedData = runCatching {
        val o = JSONObject(cacheFile.readText())
        val arr = o.getJSONArray("items")
        FeedData(List(arr.length()) { i ->
            arr.getJSONObject(i).run {
                FeedItem(getString("t"), getString("u"), getString("s"), getLong("at"), FeedKind.valueOf(getString("k")),
                    optInt("p"), optBoolean("b"), optBoolean("g"))
            }
        }, o.getLong("fetchedAt"))
    }.getOrDefault(FeedData(emptyList(), 0))

    /** Fetches everything in parallel; null when the cache is still fresh or every source failed. */
    suspend fun refresh(force: Boolean): FeedData? = withContext(Dispatchers.IO) {
        val old = cached()
        if (!force && System.currentTimeMillis() - old.fetchedAt < FRESH_MS && old.items.isNotEmpty()) return@withContext null
        val all = coroutineScope {
            (RSS_SOURCES.map { s -> async { runCatching { fetchRss(s) }.getOrDefault(emptyList()) } } +
                async { runCatching { fetchHackerNews() }.getOrDefault(emptyList()) }).awaitAll().flatten()
        }
        if (all.isEmpty()) return@withContext null
        val now = System.currentTimeMillis()
        val news = all.filter { it.kind == FeedKind.NEWS && now - it.time < NEWS_WINDOW_MS }
            .distinctBy { norm(it.title) }.sortedByDescending { it.time }.take(50)
        val tutorials = all.filter { it.kind == FeedKind.TUTORIAL && now - it.time < TUTORIAL_WINDOW_MS }
            .distinctBy { it.url }.distinctBy { norm(it.title) }.sortedByDescending { it.time }.take(60)
        val data = FeedData(news + tutorials, now)
        runCatching { save(data) }
        data
    }

    private fun save(d: FeedData) {
        val arr = JSONArray()
        d.items.forEach {
            arr.put(JSONObject().put("t", it.title).put("u", it.url).put("s", it.source).put("at", it.time)
                .put("k", it.kind.name).put("p", it.points).put("b", it.big).put("g", it.guide))
        }
        cacheFile.writeText(JSONObject().put("fetchedAt", d.fetchedAt).put("items", arr).toString())
    }

    // ---- sources -------------------------------------------------------------------------------

    private class RssSource(val name: String, val url: String, val kind: FeedKind, val big: Boolean = false, val aiOnly: Boolean = false)

    private fun fetchRss(s: RssSource): List<FeedItem> = open(s.url).use { input ->
        parseFeed(input, MAX_PER_FEED).mapNotNull { r ->
            val title = clean(r.title ?: return@mapNotNull null)
            val link = r.link?.trim()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val time = parseDate(r.date) ?: return@mapNotNull null
            if (s.aiOnly && !isAi(title)) return@mapNotNull null
            if (s.kind == FeedKind.TUTORIAL) {
                val by = r.author?.let { clean(it) }?.takeIf { it.isNotBlank() }
                FeedItem(title, link.substringBefore("?source="), if (by != null) "Medium · $by" else "Medium", time,
                    FeedKind.TUTORIAL, guide = GUIDE.containsMatchIn(title))
            } else FeedItem(title, link, s.name, time, FeedKind.NEWS, big = s.big)
        }
    }

    /** Hacker News stories of the last 3 days with 150+ points, kept only when they are about AI. */
    private fun fetchHackerNews(): List<FeedItem> {
        val since = System.currentTimeMillis() / 1000 - 3 * 86_400
        val url = "https://hn.algolia.com/api/v1/search?tags=story&hitsPerPage=300&numericFilters=points%3E150,created_at_i%3E$since"
        val hits = open(url).use { JSONObject(it.readBytes().decodeToString()).getJSONArray("hits") }
        return List(hits.length()) { hits.getJSONObject(it) }.mapNotNull { h ->
            val title = h.optString("title").takeIf { it.isNotBlank() && isAi(it) } ?: return@mapNotNull null
            val points = h.optInt("points")
            val link = h.optString("url").takeIf { it.startsWith("http") } ?: "https://news.ycombinator.com/item?id=${h.optString("objectID")}"
            FeedItem(title, link, "Hacker News", h.optLong("created_at_i") * 1000, FeedKind.NEWS, points = points, big = points >= 400)
        }
    }

    private fun open(url: String): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "SakinLauncher/1.0 (Android)")
        c.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/json, text/xml;q=0.9, */*;q=0.8")
        if (c.responseCode !in 200..299) { c.disconnect(); error("HTTP ${c.responseCode} for $url") }
        return c.inputStream
    }

    // ---- RSS / Atom parsing -------------------------------------------------------------------

    private class Raw { var title: String? = null; var link: String? = null; var date: String? = null; var author: String? = null }

    /** Streams the feed and stops after [max] items (some feeds carry over a thousand). */
    private fun parseFeed(input: InputStream, max: Int): List<Raw> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        val out = ArrayList<Raw>()
        var cur: Raw? = null
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && out.size < max) {
            if (ev == XmlPullParser.START_TAG) {
                val n = p.name
                if (n == "item" || n == "entry") cur = Raw()
                else cur?.let { r ->
                    when (n) {
                        "title" -> if (r.title == null) r.title = p.nextText()
                        "link" -> {
                            val href = p.getAttributeValue(null, "href")
                            val rel = p.getAttributeValue(null, "rel")
                            if (href != null) { if (r.link == null && (rel == null || rel == "alternate")) r.link = href }
                            else if (r.link == null) r.link = p.nextText()
                        }
                        "pubDate", "published", "dc:date", "updated" -> if (r.date == null) r.date = p.nextText()
                        "dc:creator", "name" -> if (r.author == null) r.author = p.nextText()
                    }
                }
            } else if (ev == XmlPullParser.END_TAG && (p.name == "item" || p.name == "entry")) {
                cur?.let { out += it }; cur = null
            }
            ev = p.next()
        }
        return out
    }

    companion object {
        private const val FRESH_MS = 30 * 60_000L
        private const val NEWS_WINDOW_MS = 4 * 86_400_000L
        private const val TUTORIAL_WINDOW_MS = 10 * 86_400_000L
        private const val MAX_PER_FEED = 25

        /** Medium topics followed for tutorials. Edit to taste. */
        val MEDIUM_TAGS = listOf("llm", "ai-agents", "claude", "prompt-engineering", "generative-ai-tools")

        private val RSS_SOURCES = listOf(
            RssSource("OpenAI", "https://openai.com/news/rss.xml", FeedKind.NEWS, big = true),
            RssSource("Google DeepMind", "https://deepmind.google/blog/rss.xml", FeedKind.NEWS, big = true),
            RssSource("Google AI", "https://blog.google/technology/ai/rss/", FeedKind.NEWS, big = true),
            RssSource("TechCrunch", "https://techcrunch.com/category/artificial-intelligence/feed/", FeedKind.NEWS),
            RssSource("The Verge", "https://www.theverge.com/rss/ai-artificial-intelligence/index.xml", FeedKind.NEWS),
        ) + MEDIUM_TAGS.map { RssSource("Medium", "https://medium.com/feed/tag/$it", FeedKind.TUTORIAL) }


        private val AI_UPPER = Regex("""\b(AI|AGI|LLMs?|ML|RAG|MCP|GPU|GPUs|xAI)\b""")
        private val AI_WORDS = Regex(
            """\b(gpt[-\w.]*|chatgpt|claude|anthropic|openai|gemini|deepmind|llama|mistral|copilot|agents?|agentic|""" +
                """transformers?|neural|machine learning|deep learning|diffusion|grok|qwen|deepseek|inference|""" +
                """fine-?tun\w*|language models?|chatbots?|nvidia|hugging ?face|cursor|codex|sora|midjourney)\b""",
            RegexOption.IGNORE_CASE,
        )
        private fun isAi(t: String) = AI_UPPER.containsMatchIn(t) || AI_WORDS.containsMatchIn(t)

        private val GUIDE = Regex(
            """\b(how to|how i (built|made|use)|guide|tutorial|step[- ]by[- ]step|getting started|hands-on|walkthrough|""" +
                """in \d+ (minutes|steps|lines)|cheat ?sheet|tips|from scratch|explained|with examples)\b""",
            RegexOption.IGNORE_CASE,
        )

        private fun clean(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
        private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

        private fun parseDate(s: String?): Long? {
            val v = s?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(v).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { Instant.parse(v).toEpochMilli() }.getOrNull()
                ?: runCatching { ZonedDateTime.parse(v.replace(Regex(" [A-Z]{3,4}$"), " +0000"), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        }
    }
}
