package sc.fawanews.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class FawaRepository(
    private val baseUrl: String = BASE_URL,
    private val client: OkHttpClient = defaultClient(),
    private val probeClient: OkHttpClient = defaultProbeClient(),
) {
    /** Dynamically observed HLS host prefixes from pages fetched in this session (never hardcoded). */
    private val observedHlsPrefixes = ConcurrentHashMap.newKeySet<String>()

    suspend fun fetchSchedule(): List<ScheduleItem> = withContext(Dispatchers.IO) {
        val html = getHtml(baseUrl)
        parseSchedule(html)
    }

    suspend fun fetchStreams(pagePath: String): StreamDetails =
        fetchStreamsForPages(listOf(ChannelPage(label = "Source 1", pagePath = pagePath)))

    /**
     * Fetches stream candidates across one or more sibling channel pages (e.g. CH 1, CH 2, ENG, ES)
     * in parallel, follows player iframes / same-origin scripts when needed, validates candidates
     * concurrently with fast timeouts, and tries dynamically observed HLS mirrors when a listed
     * host reports a dead stream.
     */
    suspend fun fetchStreamsForPages(channelPages: List<ChannelPage>): StreamDetails =
        withContext(Dispatchers.IO) {
            val pages = channelPages.distinctBy { it.pagePath }
            if (pages.isEmpty()) {
                return@withContext StreamDetails(
                    title = "Clutch",
                    streamUrls = emptyList(),
                    pageUrl = baseUrl,
                    sources = emptyList(),
                )
            }
            val primaryUrl = resolveUrl(baseUrl, pages.first().pagePath)
            val fetched = coroutineScope {
                pages.map { channel ->
                    async {
                        val pageUrl = resolveUrl(baseUrl, channel.pagePath)
                        val html = runCatching { getHtml(pageUrl) }.getOrNull()
                        val title = html?.let(::pageTitle)?.takeIf { it.isNotBlank() }
                        val candidates = if (html != null) {
                            extractDeepStreamUrls(html, pageUrl)
                        } else {
                            emptyList()
                        }
                        FetchedChannel(channel, pageUrl, title, candidates)
                    }
                }.awaitAll()
            }

            val bestTitle = fetched.firstNotNullOfOrNull { it.title } ?: "Clutch"
            val labeledCandidates = mutableListOf<StreamSource>()
            val seenUrls = linkedSetOf<String>()
            val multiChannel = pages.size > 1

            for (entry in fetched) {
                entry.candidates.forEach { recordHlsPrefix(it) }
                entry.candidates.forEachIndexed { idx, url ->
                    if (seenUrls.add(url)) {
                        val label = when {
                            multiChannel && entry.candidates.size == 1 -> entry.channel.label
                            multiChannel -> "${entry.channel.label} · #${idx + 1}"
                            else -> "Source ${labeledCandidates.size + 1}"
                        }
                        labeledCandidates += StreamSource(
                            url = url,
                            label = label,
                            referer = entry.pageUrl,
                        )
                    }
                }
            }

            val validated = validateSourcesParallel(labeledCandidates)
            val finalSources = if (validated.working.isNotEmpty()) {
                validated.working
            } else {
                // If listed hosts returned DEAD, try any other HLS hosts observed from the site this session.
                val mirrors = buildMirrorCandidates(labeledCandidates, seenUrls)
                val mirrorValidated = if (mirrors.isNotEmpty()) {
                    validateSourcesParallel(mirrors)
                } else {
                    ValidationOutcome(emptyList(), emptyList())
                }
                when {
                    mirrorValidated.working.isNotEmpty() -> mirrorValidated.working
                    validated.unknown.isNotEmpty() -> validated.unknown
                    else -> mirrorValidated.unknown
                }
            }

            StreamDetails(
                title = bestTitle,
                streamUrls = finalSources.map { it.url },
                pageUrl = primaryUrl,
                sources = finalSources,
            )
        }

    suspend fun fetchArticleDetails(pagePath: String): ArticleDetails = withContext(Dispatchers.IO) {
        val absolute = resolveUrl(baseUrl, pagePath)
        val html = getHtml(absolute)
        val candidates = parseVideoUrls(html, absolute).mapIndexed { i, url ->
            StreamSource(url = url, label = "Source ${i + 1}", referer = absolute)
        }
        val validated = validateSourcesParallel(candidates)
        val streams = validated.working.ifEmpty { validated.unknown }.map { it.url }
        parseArticle(html, absolute, streams)
    }

    fun validateStreams(urls: List<String>): List<String> {
        val checks = urls.distinct().associateWith { url -> checkStream(url, probeClient) }
        val working = checks.filterValues { it == LinkCheck.WORKING }.keys.toList()
        // A link the server refuses (404, "channel stopped") is not live yet or is over.
        // Only links we could not judge, such as a timeout, are worth handing to the player.
        return working.ifEmpty { checks.filterValues { it == LinkCheck.UNKNOWN }.keys.toList() }
    }

    private data class FetchedChannel(
        val channel: ChannelPage,
        val pageUrl: String,
        val title: String?,
        val candidates: List<String>,
    )

    private data class ValidationOutcome(
        val working: List<StreamSource>,
        val unknown: List<StreamSource>,
    )

    private suspend fun validateSourcesParallel(candidates: List<StreamSource>): ValidationOutcome =
        coroutineScope {
            if (candidates.isEmpty()) return@coroutineScope ValidationOutcome(emptyList(), emptyList())
            val results = candidates.map { source ->
                async {
                    val result = checkStreamDetailed(source.url, probeClient, source.referer)
                    source.copy(
                        referer = result.referer,
                        includeOrigin = result.includeOrigin,
                    ) to result.status
                }
            }.awaitAll()
            ValidationOutcome(
                working = results.filter { it.second == LinkCheck.WORKING }.map { it.first },
                unknown = results.filter { it.second == LinkCheck.UNKNOWN }.map { it.first },
            )
        }

    /**
     * Extracts stream URLs from the main page HTML, then follows player iframes (depth 1) and
     * same-origin custom scripts if needed to uncover embedded stream links.
     */
    private suspend fun extractDeepStreamUrls(html: String, pageUrl: String): List<String> {
        val found = linkedSetOf<String>()
        found += parseVideoUrls(html, pageUrl)

        val iframes = extractPlayerIframeUrls(html, pageUrl).take(MAX_IFRAME_FOLLOWS)
        if (iframes.isNotEmpty()) {
            val fromIframes = coroutineScope {
                iframes.map { iframeUrl ->
                    async {
                        runCatching {
                            val iframeHtml = getHtml(iframeUrl, referer = pageUrl)
                            parseVideoUrls(iframeHtml, iframeUrl)
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }
            found += fromIframes
        }

        if (found.isEmpty()) {
            val scripts = extractCandidateScriptUrls(html, pageUrl).take(MAX_SCRIPT_FOLLOWS)
            if (scripts.isNotEmpty()) {
                val fromScripts = coroutineScope {
                    scripts.map { scriptUrl ->
                        async {
                            runCatching {
                                val js = getHtml(scriptUrl, referer = pageUrl)
                                parseVideoUrls("<script>$js</script>", pageUrl)
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll().flatten()
                }
                found += fromScripts
            }
        }
        return found.toList()
    }

    private fun recordHlsPrefix(url: String) {
        val match = hlsPrefixRegex.matchEntire(url) ?: return
        observedHlsPrefixes.add(match.groupValues[1])
    }

    private fun buildMirrorCandidates(
        primarySources: List<StreamSource>,
        seenUrls: MutableSet<String>,
    ): List<StreamSource> {
        if (observedHlsPrefixes.size < 2) return emptyList()
        val mirrors = mutableListOf<StreamSource>()
        for (source in primarySources) {
            val match = hlsPrefixRegex.matchEntire(source.url) ?: continue
            val currentPrefix = match.groupValues[1]
            val streamTail = match.groupValues[2]
            for (altPrefix in observedHlsPrefixes) {
                if (altPrefix == currentPrefix) continue
                val mirrorUrl = "$altPrefix$streamTail"
                if (seenUrls.add(mirrorUrl)) {
                    mirrors += StreamSource(
                        url = mirrorUrl,
                        label = "${source.label} (Mirror)",
                        referer = source.referer,
                    )
                }
            }
        }
        return mirrors.take(MAX_MIRROR_PROBES)
    }

    private fun getHtml(url: String, referer: String? = null): String {
        val bustUrl = if (url.contains("?")) "$url&_=${System.currentTimeMillis()}" else "$url?_=${System.currentTimeMillis()}"
        val request = Request.Builder()
            .url(bustUrl)
            .header("User-Agent", StreamRequestHeaders.USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,*/*")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .apply {
                if (!referer.isNullOrBlank()) header("Referer", referer)
            }
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code} for $url")
            }
            return response.body?.string().orEmpty()
        }
    }

    companion object {
        const val BASE_URL = "http://www.fawanews.sc/"
        private const val MAX_IFRAME_FOLLOWS = 3
        private const val MAX_SCRIPT_FOLLOWS = 2
        private const val MAX_MIRROR_PROBES = 6

        // The site keeps renaming the link list (`videos`, `videos_1`, `videosv`, `looo`, `VVVV`),
        // and may use var/let/const, so follow whichever array the player reads: `source: looo[...]`.
        private val arrayVarRegex = Regex("""(?:var|let|const)\s+(\w+)\s*=\s*(\[[^\]]*])""")
        private val playerSourceRegex = Regex("""(?:source|file|url|src)\s*:\s*(\w+)\s*\[""")
        private val mediaUrlRegex = Regex("""\.(m3u8|mpd|mp4)(\?|$)""", RegexOption.IGNORE_CASE)
        private val pushRegex = Regex("""(\w+)\.push\(([^)]*)\)""")
        private val indexedRegex = Regex("""(\w+)\[\s*\w+\s*]""")

        // Links can also be built from pieces: `var g1 = "http://..."; ... [g1 + g2 + g3]`.
        private val stringVarRegex = Regex("""(?:var|let|const)\s+(\w+)\s*=\s*(["'])(.*?)\2""")
        private val quotedRegex = Regex("""(["'])(.*)\1""")
        private val atobLiteralRegex = Regex("""atob\(\s*(["'])([A-Za-z0-9+/=]{12,})\1\s*\)""")

        private val playlistUrlRegex =
            Regex("""(?:https?:)?//[^"'\s<>]+\.(?:m3u8|mpd)(?:\?[^"'\s<>]*)?""", RegexOption.IGNORE_CASE)
        private val hlsPrefixRegex = Regex("""^(https?://[^/]+/hls/)(.+\.m3u8(?:\?.*)?)$""", RegexOption.IGNORE_CASE)

        private val ignoredExternalHosts = Regex(
            """twitter|x\.com|google|googletagmanager|googlesyndication|doubleclick|facebook|histats|acscdn|cloudflare|jsdelivr|cdnjs|jquery|bootstrap|uikit|addtoany|sharethis|disqus""",
            RegexOption.IGNORE_CASE,
        )

        // One client app-wide: each OkHttpClient owns its own connection pool and threads.
        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        // Dedicated fast probe client so dead or firewalled hosts fail quickly instead of stalling UI.
        private val sharedProbeClient: OkHttpClient by lazy {
            sharedClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .build()
        }

        fun defaultClient(): OkHttpClient = sharedClient

        fun defaultProbeClient(): OkHttpClient = sharedProbeClient

        fun parseSchedule(
            html: String,
            now: Instant = Instant.now(),
            localZone: ZoneId = ZoneId.systemDefault(),
        ): List<ScheduleItem> {
            val doc = Jsoup.parse(html)
            val siteZone = parseSiteZone(html)
            val seen = linkedSetOf<String>()
            val raw = doc.select("div.user-item").mapNotNull { item ->
                val link = item.select("a[href]").firstNotNullOfOrNull { anchor ->
                    anchor.attr("href").takeIf { it.endsWith(".html", ignoreCase = true) }
                } ?: return@mapNotNull null

                if (!seen.add(link)) return@mapNotNull null

                val title = item.select(".user-item__name").text().trim()
                if (title.isBlank()) return@mapNotNull null

                val playing = item.select(".user-item__playing").text().trim()
                val imageRaw = item.select("img").first()?.attr("src")?.takeIf { it.isNotBlank() }
                val image = imageRaw?.let { resolveUrl(BASE_URL, it) }
                val isEvent = playing.isNotBlank()
                val kickoff = if (isEvent) parseKickoffInstant(playing, now, siteZone) else null
                val status = classifyEventStatus(isEvent, kickoff, now)
                val localTime = kickoff?.let { formatLocalKickoff(it, localZone) }

                ScheduleItem(
                    id = link,
                    title = title,
                    subtitle = playing.ifBlank { null },
                    imageUrl = image,
                    pagePath = link,
                    isLive = isEvent,
                    status = status,
                    kickoffEpochMillis = kickoff?.toEpochMilli(),
                    localTimeLabel = localTime,
                    channelBadge = if (isEvent) extractChannelTag(title) else null,
                )
            }
            return mergeMatchupChannels(raw)
        }

        private val articleNoise = listOf(
            "please note",
            "press to refresh",
            "share this game",
            "bookmark the site",
            "if lags , refresh",
            "twitter-share",
            "back to home page",
            "back to homepage",
            "sports news",
        )

        private fun isArticleNoise(text: String, title: String): Boolean {
            val trimmed = text.trim()
            if (trimmed.length < 3) return true
            if (trimmed.equals(title.trim(), ignoreCase = true)) return true
            val lower = trimmed.lowercase()
            if (articleNoise.any { lower == it || lower.contains(it) }) return true
            if (lower.startsWith("back to home")) return true
            return false
        }

        fun pageTitle(html: String): String {
            val doc = Jsoup.parse(html)
            return doc.select("ul.uk-breadcrumb li span").lastOrNull()?.text()?.trim()
                ?: doc.title().substringAfter(" - ").substringBefore(" - ").trim()
        }

        fun parseArticle(
            html: String,
            pageUrl: String,
            streamUrls: List<String> = emptyList(),
        ): ArticleDetails {
            val doc = Jsoup.parse(html)
            val title = pageTitle(html).ifBlank { "Clutch" }
            val main = doc.select(".uk-width-2-3\\@l").firstOrNull()
                ?: doc.select("main.page-main").firstOrNull()
                ?: doc.body()

            main.select(
                "script, style, button, #player, .creat-list-btn, .twitter-share-button, " +
                    "ul.uk-breadcrumb, nav, .breadcrumb, .uk-breadcrumb",
            ).remove()

            val blocks = linkedSetOf<String>()
            main.select("p, li, h2, h3, h4, blockquote").forEach { element ->
                val text = element.text().trim()
                if (isArticleNoise(text, title)) return@forEach
                blocks.add(text)
            }

            if (blocks.isEmpty()) {
                main.text()
                    .lines()
                    .map { it.trim() }
                    .filter { it.length > 40 }
                    .filter { line -> !isArticleNoise(line, title) }
                    .take(12)
                    .forEach { blocks.add(it) }
            }

            val hero = main.select("img").firstOrNull { img ->
                val src = img.attr("src")
                src.isNotBlank() &&
                    !src.contains("profile_images", ignoreCase = true) &&
                    !src.contains("favicon", ignoreCase = true)
            }?.attr("src")?.let { resolveUrl(BASE_URL, it) }

            return ArticleDetails(
                title = title,
                paragraphs = blocks.toList(),
                imageUrl = hero,
                pageUrl = pageUrl,
                streamUrls = streamUrls,
            )
        }

        fun parseVideoUrls(html: String, pageUrl: String = BASE_URL): List<String> =
            (PageScriptRunner.findStreamUrls(html, pageUrl) + parseVideoUrlsByPattern(html, pageUrl))
                .mapNotNull { normalizeStreamUrl(it, pageUrl) }
                .distinct()

        fun extractPlayerIframeUrls(html: String, pageUrl: String = BASE_URL): List<String> {
            val doc = Jsoup.parse(html, pageUrl)
            return doc.select("iframe[src]")
                .mapNotNull { it.attr("src").trim().takeIf { src -> src.isNotEmpty() } }
                .mapNotNull { normalizeStreamUrl(it, pageUrl) }
                .filterNot { ignoredExternalHosts.containsMatchIn(it) }
                .distinct()
        }

        fun extractCandidateScriptUrls(html: String, pageUrl: String = BASE_URL): List<String> {
            val doc = Jsoup.parse(html, pageUrl)
            val pageHost = runCatching { URI(pageUrl).host.orEmpty() }.getOrDefault("")
            return doc.select("script[src]")
                .mapNotNull { it.attr("src").trim().takeIf { src -> src.isNotEmpty() } }
                .mapNotNull { normalizeStreamUrl(it, pageUrl) }
                .filterNot { ignoredExternalHosts.containsMatchIn(it) }
                .filter { url ->
                    val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
                    host.equals(pageHost, ignoreCase = true) &&
                        !url.contains("/assets/js/libs", ignoreCase = true) &&
                        !url.contains("/assets/js/main", ignoreCase = true)
                }
                .distinct()
        }

        // Still needed when the page's own script is broken, e.g. `p1` assigned three times.
        private fun parseVideoUrlsByPattern(html: String, pageUrl: String): List<String> {
            val sourceNames = playerSourceRegex.findAll(html).map { it.groupValues[1] }.toSet()
            val arrays = mutableListOf<Pair<String, List<String>>>()
            var previousEnd = 0
            for (match in arrayVarRegex.findAll(html)) {
                val scriptStart = html.lastIndexOf("<script", match.range.first, ignoreCase = true)
                val declarations = html.substring(maxOf(scriptStart, previousEnd, 0), match.range.first)
                arrays += match.groupValues[1] to parseUrlArray(match.groupValues[2], declarations, pageUrl)
                previousEnd = match.range.last + 1
            }
            val fromPlayer = arrays
                .filter { (name, _) -> name in sourceNames || name.startsWith("videos", ignoreCase = true) }
                .flatMap { it.second } + expandPushes(html, sourceNames, arrays.toMap(), pageUrl)
            val fromArrays = fromPlayer.ifEmpty {
                arrays.flatMap { it.second }.filter { mediaUrlRegex.containsMatchIn(it) }
            }
            val fromDom = extractDomMediaUrls(html, pageUrl)
            val fromBase64 = extractBase64MediaUrls(html, pageUrl)
            val combined = (fromArrays + fromDom + fromBase64).distinct()
            val urls = combined.ifEmpty {
                playlistUrlRegex.findAll(html).mapNotNull { normalizeStreamUrl(it.value, pageUrl) }.toList()
            }
            return urls.distinct()
        }

        private fun extractDomMediaUrls(html: String, pageUrl: String): List<String> {
            val doc = Jsoup.parse(html, pageUrl)
            val attrs = listOf("src", "data-src", "data-stream", "data-url", "data-hls")
            val elements = doc.select("video, source, [data-src], [data-stream], [data-url], [data-hls]")
            return elements.flatMap { el ->
                attrs.mapNotNull { attr ->
                    el.attr(attr).trim().takeIf { it.isNotEmpty() && mediaUrlRegex.containsMatchIn(it) }
                }
            }.mapNotNull { normalizeStreamUrl(it, pageUrl) }
        }

        private fun extractBase64MediaUrls(html: String, pageUrl: String): List<String> =
            atobLiteralRegex.findAll(html).mapNotNull { match ->
                runCatching {
                    val decoded = String(Base64.getDecoder().decode(match.groupValues[2]), Charsets.UTF_8).trim()
                    if (mediaUrlRegex.containsMatchIn(decoded)) normalizeStreamUrl(decoded, pageUrl) else null
                }.getOrNull()
            }.toList()

        /** Lists filled in a loop: `for (...) looo.push(S1[i] + S2 + S3)` with S1 an array of hosts. */
        private fun expandPushes(
            html: String,
            sourceNames: Set<String>,
            arrays: Map<String, List<String>>,
            pageUrl: String,
        ): List<String> = pushRegex.findAll(html)
            .filter { it.groupValues[1] in sourceNames }
            .flatMap { match ->
                val scriptStart = html.lastIndexOf("<script", match.range.first, ignoreCase = true)
                val strings = stringVarRegex.findAll(html.substring(maxOf(scriptStart, 0), match.range.first))
                    .associate { it.groupValues[1] to it.groupValues[3] }
                val choices = match.groupValues[2].split("+").map { it.trim() }.map { part ->
                    indexedRegex.matchEntire(part)?.let { arrays[it.groupValues[1]] }
                        ?: quotedRegex.matchEntire(part)?.let { listOf(it.groupValues[2]) }
                        ?: strings[part]?.let { listOf(it) }
                        ?: return@flatMap emptySequence()
                }
                choices.fold(listOf("")) { urls, values -> urls.flatMap { url -> values.map { url + it } } }
                    .asSequence()
            }
            .mapNotNull { normalizeStreamUrl(it, pageUrl) }
            .toList()

        private fun parseUrlArray(array: String, declarations: String, pageUrl: String): List<String> =
            runCatching {
                Json.decodeFromString<List<String>>(array)
            }.getOrElse {
                val strings = stringVarRegex.findAll(declarations)
                    .map { it.groupValues[1] to it.groupValues[3] }
                    .toList()
                array
                    .removePrefix("[")
                    .removeSuffix("]")
                    .split(",")
                    .mapNotNull { joinUrlParts(it, strings) }
            }.mapNotNull { normalizeStreamUrl(it, pageUrl) }

        private fun joinUrlParts(expression: String, strings: List<Pair<String, String>>): String? {
            val values = strings.toMap()
            val parts = expression.split("+").map { it.trim() }.filter { it.isNotEmpty() }
            val joined = parts.map { part -> quotedRegex.matchEntire(part)?.groupValues?.get(2) ?: values[part] }
            if (joined.isNotEmpty() && joined.all { it != null }) {
                val url = joined.joinToString("")
                if (url.startsWith("http") || url.startsWith("//")) return url
            }
            // Some pages assign `p1` three times instead of p1/p2/p3. Browsers fail there,
            // but the pieces are still declared in order.
            return strings.joinToString("") { it.second }
                .takeIf { it.startsWith("http") || it.startsWith("//") }
        }

        private fun normalizeStreamUrl(raw: String, pageUrl: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.contains(' ')) return null
            val withScheme = if (trimmed.startsWith("//")) {
                val scheme = runCatching { URI(pageUrl).scheme }.getOrNull()?.takeIf { it.isNotBlank() } ?: "http"
                "$scheme:$trimmed"
            } else {
                trimmed
            }
            return withScheme.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
        }

        fun resolveUrl(base: String, path: String): String {
            if (path.startsWith("http", ignoreCase = true)) return path
            if (path.startsWith("//")) {
                val scheme = runCatching { URI(base).scheme }.getOrNull()?.takeIf { it.isNotBlank() } ?: "http"
                return "$scheme:$path"
            }
            val encodedPath = path.split("/").joinToString("/") { segment ->
                @Suppress("DEPRECATION")
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
            return URI(base).resolve(encodedPath).toASCIIString()
        }

        fun probeStream(url: String, client: OkHttpClient = defaultProbeClient()): Boolean =
            checkStream(url, client) == LinkCheck.WORKING

        fun checkStream(url: String, client: OkHttpClient = defaultProbeClient()): LinkCheck =
            checkStreamDetailed(url, client, referer = BASE_URL).status

        internal data class ProbeResult(
            val status: LinkCheck,
            val referer: String?,
            val includeOrigin: Boolean,
        )

        /**
         * Probes a stream URL and automatically heals 401/403 header mismatches by falling back
         * through: (1) event page Referer + Origin, (2) site root Referer + Origin,
         * (3) site root Referer only, and (4) User-Agent only.
         */
        internal fun checkStreamDetailed(
            url: String,
            client: OkHttpClient = defaultProbeClient(),
            referer: String? = BASE_URL,
        ): ProbeResult {
            val attempts = buildList {
                add(referer to true)
                if (referer != BASE_URL) add(BASE_URL to true)
                add(BASE_URL to false)
                add("" to false)
            }.distinct()

            var firstResult: ProbeResult? = null
            for ((ref, withOrigin) in attempts) {
                val raw = executeProbe(url, client, ref, includeOrigin = withOrigin)
                val probe = ProbeResult(raw.status, referer = ref, includeOrigin = withOrigin)
                if (firstResult == null) firstResult = probe
                if (raw.status == LinkCheck.WORKING) return probe
                // Only retry alternate headers when the server actively rejected auth/origin (401/403).
                if (raw.httpCode != 403 && raw.httpCode != 401) return firstResult
            }
            return firstResult ?: ProbeResult(LinkCheck.UNKNOWN, referer, includeOrigin = true)
        }

        private data class RawProbe(val status: LinkCheck, val httpCode: Int)

        private fun executeProbe(
            url: String,
            client: OkHttpClient,
            referer: String?,
            includeOrigin: Boolean,
        ): RawProbe {
            val headers = StreamRequestHeaders.forSource(referer = referer, includeOrigin = includeOrigin)
            val request = Request.Builder()
                .url(url)
                .get()
                .apply { headers.forEach { (key, value) -> header(key, value) } }
                .build()
            return runCatching {
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (!response.isSuccessful) return RawProbe(LinkCheck.DEAD, code)
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (contentType.startsWith("video/") && !contentType.contains("mpegurl")) {
                        return RawProbe(LinkCheck.WORKING, code)
                    }
                    val snippet = response.body?.string()?.take(16384).orEmpty()
                    val hasVideo = snippet.contains("#EXT-X-STREAM-INF") ||
                        snippet.contains("#EXTINF") ||
                        snippet.contains("<MPD", ignoreCase = true)
                    val status = when {
                        hasVideo -> LinkCheck.WORKING
                        // Before kickoff some hosts serve a bare `#EXTM3U` with nothing to play.
                        snippet.trimStart().startsWith("#EXTM3U") -> LinkCheck.DEAD
                        else -> LinkCheck.UNKNOWN
                    }
                    RawProbe(status, code)
                }
            }.getOrDefault(RawProbe(LinkCheck.UNKNOWN, 0))
        }
    }

    enum class LinkCheck { WORKING, DEAD, UNKNOWN }
}
