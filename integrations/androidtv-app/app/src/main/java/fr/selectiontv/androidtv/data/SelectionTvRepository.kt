package fr.selectiontv.androidtv.data

import fr.selectiontv.androidtv.model.IssueBundle
import fr.selectiontv.androidtv.model.TextNorm
import fr.selectiontv.androidtv.model.TvSection
import fr.selectiontv.androidtv.model.TvWork
import fr.selectiontv.androidtv.model.WeekSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

class SelectionTvRepository {
    companion object {
        const val SITE_BASE = "https://kingrabbit89.github.io/selection-tv/"
        private const val CARD_SELECTOR =
            "article.week-card,article.feature,article.list-card,article.platform,article.release-card,article.expire-card,article.radar-card,article.torrent-card,table.schedule tbody tr"
    }

    private data class CatalogueWork(
        val id: String,
        val title: String,
        val year: Int?,
        val director: String,
        val country: String,
        val duration: String,
        val genre: String,
        val image: String,
        val imageRemote: String,
        val imageFallbacks: List<String>,
        val ratings: List<String>,
        val aliases: List<String>,
    )

    private var worksCache: Map<String, CatalogueWork>? = null
    private var linksCache: Map<String, Pair<String?, String?>>? = null
    private var manifestCache: Pair<String, List<WeekSummary>>? = null

    suspend fun loadIssue(requestedWeek: String? = null): IssueBundle = withContext(Dispatchers.IO) {
        val (latestWeek, weeks) = loadManifest()
        val targetWeek = requestedWeek ?: latestWeek
        val (worksMap, linksMap, weekJson) = coroutineScope {
            val wDeferred = async { loadWorks() }
            val lDeferred = async { loadLinks() }
            val jDeferred = async { JSONObject(httpGet("${SITE_BASE}data/weeks/$targetWeek.json")) }
            Triple(wDeferred.await(), lDeferred.await(), jDeferred.await())
        }

        val shortLabel = weekJson.optString("short", targetWeek)
        val rangeLabel = weekJson.optString("range", "")
        val pages = weekJson.optJSONArray("pages") ?: JSONArray()
        val sections = mutableListOf<TvSection>()
        val pageMap = linkedMapOf<String, TvSection>()

        for (i in 0 until pages.length()) {
            val page = pages.optJSONObject(i) ?: continue
            val pageId = page.optString("id").trim()
            if (pageId in setOf("couverture", "sommaire", "methode", "sources", "index")) continue
            val html = page.optString("html")
            if (html.isBlank()) continue

            val doc = Jsoup.parseBodyFragment(html)
            val sectionTitle = extractSectionTitle(doc, pageId)
            val elements = doc.select(CARD_SELECTOR)
            if (elements.isEmpty()) continue

            val parsedWorks = mutableListOf<TvWork>()
            val seenInSection = hashSetOf<String>()
            for ((idx, el) in elements.withIndex()) {
                val work = parseElement(el, pageId, sectionTitle, idx, worksMap, linksMap) ?: continue
                if (seenInSection.add(work.titleKey)) {
                    parsedWorks += work
                }
            }
            if (parsedWorks.isNotEmpty()) {
                val sec = TvSection(id = pageId, title = sectionTitle, works = parsedWorks)
                sections += sec
                pageMap[pageId] = sec
            }
        }

        // Attach editorial reserve pools from personalization.pools
        val pools = weekJson.optJSONObject("personalization")?.optJSONObject("pools")
        if (pools != null) {
            val keys = pools.keys()
            while (keys.hasNext()) {
                val poolKey = keys.next()
                val pool = pools.optJSONObject(poolKey) ?: continue
                val cardType = pool.optString("card_type")
                if (cardType !in setOf("feature", "week-card", "release-card")) continue
                val pageId = pool.optString("page_id", poolKey)
                val target = pool.optInt("target", 3)
                val candidates = pool.optJSONArray("candidates") ?: continue
                val existing = pageMap[pageId] ?: continue

                val reserveList = mutableListOf<TvWork>()
                for (ci in 0 until candidates.length()) {
                    val c = candidates.optJSONObject(ci) ?: continue
                    val rank = c.optInt("rank", 0)
                    if (rank <= target) continue
                    val title = TextNorm.clean(c.optString("title"))
                    if (title.isBlank()) continue
                    val normTitle = TextNorm.norm(title)
                    val cat = worksMap[normTitle]
                    val ids = linksMap[normTitle]
                    val posters = buildPosters(cat, resolveUrl(c.optString("image")), jsonStringList(c.optJSONArray("image_fallbacks")))
                    val ratings = cat?.ratings ?: formatRatings(c.optJSONObject("ratings"))
                    val desc = listOf(c.optString("summary"), c.optString("why"))
                        .map { TextNorm.clean(it) }
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    val slot = listOf(c.optString("time"), c.optString("channel"), c.optString("release_label"))
                        .map { TextNorm.clean(it) }
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    reserveList += TvWork(
                        key = "res:$pageId:$rank:$normTitle",
                        titleKey = normTitle,
                        title = title,
                        year = cat?.year,
                        director = cat?.director.orEmpty(),
                        country = cat?.country.orEmpty(),
                        genre = cat?.genre.orEmpty(),
                        durationMinutes = TextNorm.parseDurationMinutes(cat?.duration),
                        slot = slot,
                        badge = "RÉSERVE",
                        ratings = ratings,
                        bestScore10 = bestScore10(ratings),
                        description = desc,
                        posterUrls = posters,
                        imdbId = ids?.first,
                        tmdbId = ids?.second,
                        aliases = cat?.aliases ?: emptyList(),
                        sectionId = pageId,
                        sectionTitle = existing.title,
                        isReserve = true,
                    )
                }
                if (reserveList.isNotEmpty()) {
                    val idx = sections.indexOfFirst { it.id == pageId }
                    if (idx >= 0) {
                        sections[idx] = existing.copy(reserves = reserveList, targetCount = target)
                    }
                }
            }
        }

        IssueBundle(
            week = targetWeek,
            short = shortLabel,
            range = rangeLabel,
            sections = sections,
            weeks = weeks,
        )
    }

    private fun extractSectionTitle(doc: org.jsoup.nodes.Document, fallbackId: String): String {
        val h = doc.selectFirst(".h1, .grid-title, h2")
        val text = TextNorm.clean(h?.text())
        if (text.isNotBlank()) return TextNorm.prettyHeading(text)
        val top = doc.selectFirst(".topbar")?.clone()
        top?.select(".issue")?.remove()
        val topText = TextNorm.clean(top?.text())
        if (topText.isNotBlank()) return TextNorm.prettyHeading(topText)
        return TextNorm.prettyHeading(fallbackId.replace('-', ' '))
    }

    private fun parseElement(
        el: Element,
        sectionId: String,
        sectionTitle: String,
        idx: Int,
        worksMap: Map<String, CatalogueWork>,
        linksMap: Map<String, Pair<String?, String?>>,
    ): TvWork? {
        val isRow = el.tagName().equals("tr", ignoreCase = true)
        val title = if (isRow) {
            val prog = el.selectFirst(".prog")
            TextNorm.clean(prog?.ownText()?.ifBlank { prog.text() })
        } else {
            TextNorm.clean(el.attr("data-title").ifBlank { el.selectFirst("h3")?.text() })
        }
        if (title.isBlank()) return null

        val normTitle = TextNorm.norm(title)
        val cat = worksMap[normTitle]
        val ids = linksMap[normTitle]

        val rawSlot = listOfNotNull(
            el.selectFirst(".slot")?.text(),
            el.selectFirst(".where")?.text(),
            el.selectFirst(".service")?.text(),
            el.selectFirst(".rel-date")?.text(),
            el.selectFirst(".deadline")?.text(),
            if (isRow) listOfNotNull(el.selectFirst(".time")?.text(), el.selectFirst(".chan")?.text()).joinToString(" · ") else null,
        ).map { TextNorm.clean(it) }.firstOrNull { it.isNotBlank() }.orEmpty()

        val rawMeta = listOfNotNull(
            el.selectFirst(".meta")?.text(),
            el.selectFirst(".work-meta")?.text(),
            el.selectFirst(".meta2")?.text(),
            el.selectFirst(".torrent-meta")?.text(),
        ).map { TextNorm.clean(it) }.joinToString(" · ")

        val badge = TextNorm.clean(el.selectFirst(".badge")?.text())
        val descParts = mutableListOf<String>()
        for (p in el.select("p, .reason, .why2, .interest, .why-release")) {
            val clone = p.clone()
            clone.select("a, button, .program-actions, .ratings").remove()
            val t = TextNorm.clean(clone.text())
            if (t.length > 15 && t !in descParts) descParts += t
        }
        val description = descParts.joinToString(" ")

        val domPoster = resolveUrl(el.selectFirst("img")?.attr("src"))
        val posters = buildPosters(cat, domPoster, emptyList())
        val ratings = linkedSetOf<String>().apply {
            el.select(".rating-pill").forEach { pill ->
                val t = TextNorm.clean(pill.text()).replace(Regex("relevé.*$", RegexOption.IGNORE_CASE), "").trim()
                if (t.isNotBlank()) add(t)
            }
            cat?.ratings?.forEach { add(it) }
        }.toList()

        val year = cat?.year ?: Regex("\\b(19|20)\\d{2}\\b").find(rawMeta)?.value?.toIntOrNull()
        val durationMin = TextNorm.parseDurationMinutes(cat?.duration?.ifBlank { rawMeta } ?: rawMeta)
        val expiryDays = if (el.hasClass("expire-card") || sectionId.contains("disparition")) {
            parseExpiryDays(el.text())
        } else null

        val key = ids?.first?.let { "imdb:${it.lowercase()}" }
            ?: ids?.second?.let { "tmdb:$it" }
            ?: "sec:$sectionId:$idx:$normTitle"

        return TvWork(
            key = key,
            titleKey = normTitle,
            title = title,
            year = year,
            director = cat?.director.orEmpty(),
            country = cat?.country.orEmpty(),
            genre = cat?.genre.orEmpty(),
            durationMinutes = durationMin,
            slot = rawSlot,
            badge = badge,
            ratings = ratings,
            bestScore10 = bestScore10(ratings),
            description = description,
            posterUrls = posters,
            imdbId = ids?.first,
            tmdbId = ids?.second,
            aliases = cat?.aliases ?: emptyList(),
            sectionId = sectionId,
            sectionTitle = sectionTitle,
            expiryDays = expiryDays,
        )
    }

    private fun buildPosters(cat: CatalogueWork?, domPoster: String?, extra: List<String>): List<String> {
        val out = linkedSetOf<String>()
        if (cat != null && cat.imageRemote.isNotBlank() && cat.image.isNotBlank()) {
            out += cat.image
        }
        if (!domPoster.isNullOrBlank()) out += domPoster
        if (cat != null && cat.image.isNotBlank()) out += cat.image
        cat?.imageFallbacks?.filter { it.isNotBlank() }?.forEach { out += it }
        extra.filter { it.isNotBlank() }.forEach { out += it }
        return out.toList()
    }

    private fun resolveUrl(raw: String?): String {
        val u = raw?.trim().orEmpty()
        if (u.isBlank()) return ""
        if (u.startsWith("http://") || u.startsWith("https://")) return u
        if (u.startsWith("//")) return "https:$u"
        return SITE_BASE + u.trimStart('/')
    }

    private fun loadManifest(): Pair<String, List<WeekSummary>> {
        manifestCache?.let { return it }
        val json = JSONObject(httpGet("${SITE_BASE}data/manifest.json"))
        val latest = json.optString("latest")
        val arr = json.optJSONArray("weeks") ?: JSONArray()
        val weeks = mutableListOf<WeekSummary>()
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val status = w.optString("status", "published")
            if (status == "draft") continue
            weeks += WeekSummary(
                week = w.optString("week"),
                short = w.optString("short", w.optString("week")),
                range = w.optString("range"),
                path = w.optString("path"),
                heroTitle = w.optString("hero_title"),
                heroMeta = w.optString("hero_meta"),
                heroImage = resolveUrl(w.optString("hero_image")),
                status = status,
            )
        }
        val result = (latest.ifBlank { weeks.firstOrNull()?.week ?: "2026-S53" }) to weeks
        manifestCache = result
        return result
    }

    private fun loadWorks(): Map<String, CatalogueWork> {
        worksCache?.let { return it }
        val json = JSONObject(httpGet("${SITE_BASE}data/works.json"))
        val arr = json.optJSONArray("works") ?: JSONArray()
        val map = HashMap<String, CatalogueWork>(arr.length())
        for (i in 0 until arr.length()) {
            val w = arr.optJSONObject(i) ?: continue
            val title = TextNorm.clean(w.optString("title"))
            if (title.isBlank()) continue
            val item = CatalogueWork(
                id = w.optString("id"),
                title = title,
                year = w.optInt("year", 0).takeIf { it > 1880 },
                director = TextNorm.clean(w.optString("director").ifBlank { w.optString("creator") }),
                country = TextNorm.clean(w.optString("country")),
                duration = TextNorm.clean(w.optString("duration")),
                genre = TextNorm.clean(w.optString("genre")),
                image = resolveUrl(w.optString("image")),
                imageRemote = w.optString("image_remote").trim(),
                imageFallbacks = jsonStringList(w.optJSONArray("image_fallbacks")).map(::resolveUrl),
                ratings = formatRatings(w.optJSONObject("ratings")),
                aliases = jsonStringList(w.optJSONArray("aliases")),
            )
            map[TextNorm.norm(title)] = item
        }
        worksCache = map
        return map
    }

    private fun loadLinks(): Map<String, Pair<String?, String?>> {
        linksCache?.let { return it }
        val json = JSONObject(httpGet("${SITE_BASE}data/links.json"))
        val linksObj = json.optJSONObject("links") ?: JSONObject()
        val map = HashMap<String, Pair<String?, String?>>(linksObj.length())
        val keys = linksObj.keys()
        while (keys.hasNext()) {
            val title = keys.next()
            val entry = linksObj.optJSONObject(title) ?: continue
            val imdb = Regex("/title/(tt\\d+)", RegexOption.IGNORE_CASE).find(entry.optString("imdb"))?.groupValues?.get(1)
            val tmdb = Regex("/movie/(\\d+)", RegexOption.IGNORE_CASE).find(entry.optString("tmdb"))?.groupValues?.get(1)
            map[TextNorm.norm(title)] = imdb to tmdb
        }
        linksCache = map
        return map
    }

    private fun formatRatings(obj: JSONObject?): List<String> {
        if (obj == null) return emptyList()
        val out = linkedSetOf<String>()
        val mapLabels = mapOf(
            "imdb" to "IMDb",
            "sc" to "SensCritique",
            "senscritique" to "SensCritique",
            "rottentomatoes" to "Rotten Tomatoes",
            "rotten_tomatoes" to "Rotten Tomatoes",
            "allocine_presse" to "AlloCiné presse",
            "allocine_press" to "AlloCiné presse",
            "metacritic" to "Metacritic",
            "metascore" to "Metascore",
        )
        val seenProvider = hashSetOf<String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.opt(k)
            if (v == null || v == JSONObject.NULL || v is JSONObject || v is JSONArray || v is Boolean) continue
            val rawVal = v.toString().trim()
            if (rawVal.isBlank()) continue
            val label = mapLabels[k.lowercase()] ?: k
            if (!seenProvider.add(label)) continue
            val formatted = if ((label == "IMDb" || label == "SensCritique") && Regex("^\\d+(?:[.,]\\d+)?$").matches(rawVal)) {
                "$rawVal/10"
            } else rawVal
            out += "$label $formatted"
        }
        return out.toList()
    }

    private fun bestScore10(ratings: List<String>): Double {
        var best = 0.0
        for (r in ratings) {
            Regex("(\\d+(?:[.,]\\d+)?)\\s*/\\s*10").find(r)?.let {
                best = maxOf(best, it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0)
            }
            Regex("(\\d+(?:[.,]\\d+)?)\\s*/\\s*5").find(r)?.let {
                best = maxOf(best, (it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0) * 2.0)
            }
            Regex("(\\d{2,3})\\s*%").find(r)?.let {
                best = maxOf(best, (it.groupValues[1].toDoubleOrNull() ?: 0.0) / 10.0)
            }
        }
        return best
    }

    private fun parseExpiryDays(text: String): Int? {
        val m = Regex("(\\d{1,2})\\s*(janvier|février|fevrier|mars|avril|mai|juin|juillet|août|aout|septembre|octobre|novembre|décembre|decembre)", RegexOption.IGNORE_CASE)
            .find(text) ?: return null
        val months = mapOf(
            "janvier" to 0, "février" to 1, "fevrier" to 1, "mars" to 2, "avril" to 3,
            "mai" to 4, "juin" to 5, "juillet" to 6, "août" to 7, "aout" to 7,
            "septembre" to 8, "octobre" to 9, "novembre" to 10, "décembre" to 11, "decembre" to 11,
        )
        val day = m.groupValues[1].toIntOrNull() ?: return null
        val month = months[m.groupValues[2].lowercase()] ?: return null
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            if (timeInMillis < now.timeInMillis - 60L * 86_400_000L) add(Calendar.YEAR, 1)
        }
        val diff = ((target.timeInMillis - now.timeInMillis) / 86_400_000.0).let { kotlin.math.ceil(it).toInt() }
        return if (diff in 0..7) diff else null
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} sur $urlStr")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
