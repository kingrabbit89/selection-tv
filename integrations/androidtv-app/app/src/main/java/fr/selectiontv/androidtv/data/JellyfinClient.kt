package fr.selectiontv.androidtv.data

import fr.selectiontv.androidtv.model.JellyfinConfig
import fr.selectiontv.androidtv.model.JellyfinMatch
import fr.selectiontv.androidtv.model.PersonalRated
import fr.selectiontv.androidtv.model.PersonalSignals
import fr.selectiontv.androidtv.model.QuickConnectSession
import fr.selectiontv.androidtv.model.TextNorm
import fr.selectiontv.androidtv.model.TvWork
import fr.selectiontv.androidtv.model.WatchlistEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

class JellyfinClient {
    companion object {
        private const val CLIENT_AUTH =
            "MediaBrowser Client=\"SelectionTV\", Device=\"AndroidTV\", DeviceId=\"selection-tv-native-1\", Version=\"1.0.0\""
    }

    internal data class IndexedItem(
        val id: String,
        val name: String,
        val originalTitle: String,
        val year: Int?,
        val type: String,
        val imdbId: String,
        val tmdbId: String,
        val played: Boolean,
        val quality: String,
        val runTimeMinutes: Int,
        val playbackPositionMinutes: Int,
        val hasBackdrop: Boolean,
    )

    class LibraryIndex internal constructor(
        private val baseUrl: String,
        private val items: List<IndexedItem>,
    ) {
        val size: Int get() = items.size
        private val byImdb = HashMap<String, IndexedItem>(items.size)
        private val byTmdbMovie = HashMap<String, IndexedItem>(items.size)
        private val byName = HashMap<String, MutableList<IndexedItem>>(items.size)

        init {
            for (item in items) {
                if (item.imdbId.isNotBlank()) {
                    val key = item.imdbId.lowercase()
                    if (!byImdb.containsKey(key)) byImdb[key] = item
                }
                if (item.tmdbId.isNotBlank() && item.type.equals("Movie", ignoreCase = true)) {
                    if (!byTmdbMovie.containsKey(item.tmdbId)) byTmdbMovie[item.tmdbId] = item
                }
                for (n in listOf(item.name, item.originalTitle)) {
                    val norm = TextNorm.norm(n)
                    if (norm.isNotBlank()) {
                        byName.getOrPut(norm) { mutableListOf() }.add(item)
                    }
                }
            }
        }

        fun match(work: TvWork): JellyfinMatch? {
            work.imdbId?.lowercase()?.takeIf { it.isNotBlank() }?.let { imdb ->
                byImdb[imdb]?.let { return toMatch(it) }
            }
            work.tmdbId?.takeIf { it.isNotBlank() }?.let { tmdb ->
                byTmdbMovie[tmdb]?.let { return toMatch(it) }
            }

            val targets = linkedSetOf<String>()
            fun addVariants(raw: String) {
                val n = TextNorm.norm(raw)
                if (n.isNotBlank()) targets += n
                val noParen = TextNorm.norm(raw.replace(Regex("\\s*\\([^()]+\\)\\s*"), " "))
                if (noParen.isNotBlank()) targets += noParen
                if (raw.contains(" - ")) {
                    val left = TextNorm.norm(raw.substringBefore(" - "))
                    if (left.isNotBlank()) targets += left
                }
            }
            addVariants(work.title)
            work.aliases.forEach(::addVariants)

            val exact = linkedMapOf<String, IndexedItem>()
            for (t in targets) {
                byName[t]?.forEach { exact[it.id] = it }
            }
            chooseByYear(exact.values.toList(), work.year)?.let { return toMatch(it) }

            // Conservative long-title containment fallback
            val longTargets = targets.filter { it.length >= 14 && it.split(' ').size >= 3 }
            if (longTargets.isNotEmpty()) {
                val approx = linkedMapOf<String, IndexedItem>()
                for ((name, list) in byName) {
                    if (longTargets.any { t ->
                            val shorter = if (name.length <= t.length) name else t
                            val longer = if (name.length > t.length) name else t
                            shorter.length >= 14 && (longer.startsWith("$shorter ") || longer.endsWith(" $shorter") || longer.contains(" $shorter "))
                        }) {
                        list.forEach { approx[it.id] = it }
                    }
                }
                chooseByYear(approx.values.toList(), work.year)?.let { return toMatch(it) }
            }

            return null
        }

        private fun chooseByYear(candidates: List<IndexedItem>, year: Int?): IndexedItem? {
            if (candidates.isEmpty()) return null
            if (year == null) return candidates.singleOrNull()
            candidates.filter { it.year == year }.let { if (it.isNotEmpty()) return it.singleOrNull() }
            candidates.filter { it.year != null && abs(it.year - year) <= 1 }.let { if (it.size == 1) return it.first() }
            if (candidates.size == 1 && candidates.first().year == null) return candidates.first()
            return null
        }

        private fun toMatch(item: IndexedItem): JellyfinMatch = JellyfinMatch(
            itemId = item.id,
            name = item.name,
            played = item.played,
            quality = item.quality,
            runTimeMinutes = item.runTimeMinutes,
            playbackPositionMinutes = item.playbackPositionMinutes,
            backdropUrl = if (item.hasBackdrop) "${baseUrl.trimEnd('/')}/Items/${item.id}/Images/Backdrop?maxWidth=1280&quality=78" else "",
        )
    }

    suspend fun initiateQuickConnect(serverUrl: String): QuickConnectSession = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        val raw = request("POST", "$base/QuickConnect/Initiate", null, null)
        val obj = JSONObject(raw)
        val code = obj.optString("Code").trim()
        val secret = obj.optString("Secret").trim()
        if (code.isBlank() || secret.isBlank()) {
            throw IllegalStateException("Quick Connect non activé sur ce serveur Jellyfin.")
        }
        QuickConnectSession(code = code, secret = secret)
    }

    suspend fun pollQuickConnect(serverUrl: String, secret: String): JellyfinConfig? = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        val q = URLEncoder.encode(secret, "UTF-8")
        val checkRaw = request("GET", "$base/QuickConnect/Connect?secret=$q", null, null)
        val check = JSONObject(checkRaw)
        if (!check.optBoolean("Authenticated", false)) return@withContext null

        val authBody = JSONObject().put("Secret", secret).toString()
        val authRaw = request("POST", "$base/Users/AuthenticateWithQuickConnect", null, authBody)
        parseAuthResponse(base, JSONObject(authRaw))
    }

    suspend fun loginWithPassword(serverUrl: String, username: String, password: String): JellyfinConfig = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(serverUrl)
        val body = JSONObject().apply {
            put("Username", username.trim())
            put("Pw", password)
        }.toString()
        val raw = request("POST", "$base/Users/AuthenticateByName", null, body)
        parseAuthResponse(base, JSONObject(raw))
    }

    private fun parseAuthResponse(base: String, obj: JSONObject): JellyfinConfig {
        val token = obj.optString("AccessToken").trim()
        val user = obj.optJSONObject("User")
        val userId = user?.optString("Id")?.trim().orEmpty()
        val name = user?.optString("Name")?.trim().orEmpty()
        val serverId = obj.optString("ServerId").trim()
        if (token.isBlank() || userId.isBlank()) {
            throw IllegalStateException("Réponse d’authentification Jellyfin incomplète.")
        }
        return JellyfinConfig(
            serverUrl = base,
            accessToken = token,
            userId = userId,
            username = name,
            serverId = serverId,
        )
    }

    suspend fun buildLibraryIndex(
        cfg: JellyfinConfig,
        onProgress: (Int) -> Unit = {},
    ): LibraryIndex = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val all = ArrayList<IndexedItem>(4096)
        var startIndex = 0
        val pageSize = 1000
        var total = Int.MAX_VALUE

        while (startIndex < total && startIndex < 50_000) {
            val url = "$base/Users/${URLEncoder.encode(cfg.userId, "UTF-8")}/Items" +
                "?Recursive=true" +
                "&IncludeItemTypes=Movie,Series,Video" +
                "&Fields=ProviderIds,OriginalTitle,MediaSources" +
                "&EnableUserData=true" +
                "&EnableImages=true" +
                "&EnableTotalRecordCount=true" +
                "&StartIndex=$startIndex&Limit=$pageSize"
            val raw = request("GET", url, cfg.accessToken, null, readTimeoutMs = 20_000)
            val root = JSONObject(raw)
            total = root.optInt("TotalRecordCount", 0).takeIf { it > 0 } ?: Int.MAX_VALUE
            val items = root.optJSONArray("Items") ?: break
            if (items.length() == 0) break

            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val id = it.optString("Id")
                if (id.isBlank()) continue
                val prov = it.optJSONObject("ProviderIds")
                val imdb = prov?.optString("Imdb")?.ifBlank { prov.optString("IMDb") }.orEmpty()
                val tmdb = prov?.optString("Tmdb")?.ifBlank { prov.optString("TMDb") }.orEmpty()
                val ud = it.optJSONObject("UserData")
                val runTicks = it.optLong("RunTimeTicks", 0L)
                val posTicks = ud?.optLong("PlaybackPositionTicks", 0L) ?: 0L
                val quality = extractQuality(it)
                val backdrops = it.optJSONArray("BackdropImageTags")
                all += IndexedItem(
                    id = id,
                    name = it.optString("Name"),
                    originalTitle = it.optString("OriginalTitle"),
                    year = it.optInt("ProductionYear", 0).takeIf { y -> y > 1880 },
                    type = it.optString("Type"),
                    imdbId = imdb,
                    tmdbId = tmdb,
                    played = ud?.optBoolean("Played", false) ?: false,
                    quality = quality,
                    runTimeMinutes = if (runTicks > 0L) (runTicks / 600_000_000L).toInt() else 0,
                    playbackPositionMinutes = if (posTicks > 0L) (posTicks / 600_000_000L).toInt() else 0,
                    hasBackdrop = backdrops != null && backdrops.length() > 0,
                )
            }
            startIndex += items.length()
            onProgress(all.size)
            if (items.length() < pageSize) break
        }
        LibraryIndex(base, all)
    }

    suspend fun setPlayed(cfg: JellyfinConfig, itemId: String, played: Boolean) = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val url = "$base/Users/${URLEncoder.encode(cfg.userId, "UTF-8")}/PlayedItems/${URLEncoder.encode(itemId, "UTF-8")}"
        request(if (played) "POST" else "DELETE", url, cfg.accessToken, if (played) "" else null)
    }

    suspend fun fetchPrivateUploads(cfg: JellyfinConfig, index: LibraryIndex?, hours: Int = 24): List<TvWork> = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val raw = runCatching {
            request("GET", "$base/SelectionTv/Uploads?hours=$hours", cfg.accessToken, null, readTimeoutMs = 25_000)
        }.getOrNull() ?: return@withContext emptyList()
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("Items") ?: obj.optJSONArray("items") ?: return@withContext emptyList()
        val out = mutableListOf<TvWork>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val topicTitle = item.optString("TopicTitle", item.optString("topicTitle")).trim()
            val titleGuess = item.optString("TitleGuess", item.optString("titleGuess", topicTitle)).trim()
            val year = item.optInt("Year", item.optInt("year", 0)).takeIf { it > 1880 }
            val director = item.optString("DirectorGuess", item.optString("directorGuess")).trim()
            val topicUrl = item.optString("TopicUrl", item.optString("topicUrl")).trim()
            val quality = extractQualityFromTopic(topicTitle)

            val posters = mutableListOf<String>()
            val ratings = mutableListOf<String>()
            if (i < 16 && titleGuess.isNotBlank()) {
                val enrichReq = JSONObject().apply {
                    put("title", titleGuess)
                    if (year != null) put("year", year)
                    if (director.isNotBlank()) put("director", director)
                    put("topicTitle", topicTitle)
                }
                runCatching {
                    val extraRaw = request("POST", "$base/SelectionTv/Enrich", cfg.accessToken, enrichReq.toString(), readTimeoutMs = 8_000)
                    val extra = JSONObject(extraRaw)
                    val img = extra.optString("ImageUrl", extra.optString("imageUrl")).trim()
                    if (img.startsWith("https://")) posters += img
                    val imdbR = extra.optString("ImdbRating", extra.optString("imdbRating")).trim()
                    val scR = extra.optString("SensCritiqueRating", extra.optString("sensCritiqueRating")).trim()
                    if (imdbR.isNotBlank()) ratings += "IMDb $imdbR"
                    if (scR.isNotBlank()) ratings += "SensCritique $scR"
                }
            }

            val normTitle = TextNorm.norm(titleGuess.ifBlank { topicTitle })
            val work = TvWork(
                key = "upload:$i:$normTitle",
                titleKey = normTitle,
                title = titleGuess.ifBlank { topicTitle },
                year = year,
                director = director,
                country = "",
                genre = "",
                durationMinutes = 0,
                slot = listOf("Upload forum 24 h", quality).filter { it.isNotBlank() }.joinToString(" · "),
                badge = "UPLOAD",
                ratings = ratings,
                bestScore10 = 0.0,
                description = topicTitle,
                posterUrls = posters,
                imdbId = null,
                tmdbId = null,
                aliases = emptyList(),
                sectionId = "uploads",
                sectionTitle = "Vos Uploads (24 dernières heures)",
                isPrivateUpload = true,
                topicUrl = topicUrl,
                uploadQuality = quality,
            )
            // Keep indexed match automatically via main map
            if (index != null) index.match(work)
            out += work
        }
        out
    }

    suspend fun fetchWatchlist(cfg: JellyfinConfig): Map<String, WatchlistEntry> = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val raw = runCatching {
            request("GET", "$base/SelectionTv/Watchlist", cfg.accessToken, null)
        }.getOrNull() ?: return@withContext emptyMap()
        val obj = JSONObject(raw)
        val arr = obj.optJSONArray("Items") ?: obj.optJSONArray("items") ?: return@withContext emptyMap()
        val out = linkedMapOf<String, WatchlistEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("Title", o.optString("title")).trim()
            val key = TextNorm.norm(o.optString("Key", o.optString("key", title)))
            if (key.isBlank()) continue
            out[key] = WatchlistEntry(
                key = key,
                title = title.ifBlank { key },
                year = o.optString("Year", o.optString("year")),
                imdbId = o.optString("ImdbId", o.optString("imdbId")),
                context = o.optString("Context", o.optString("context", "Sélection TV")),
                badge = o.optString("Badge", o.optString("badge")),
                url = o.optString("Url", o.optString("url")),
            )
        }
        out
    }

    suspend fun syncWatchlistToggle(cfg: JellyfinConfig, add: Boolean, entry: WatchlistEntry) = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        runCatching {
            if (add) {
                val body = JSONObject().apply {
                    put("key", entry.key)
                    put("title", entry.title)
                    put("year", entry.year)
                    put("imdbId", entry.imdbId)
                    put("context", entry.context)
                    put("badge", entry.badge)
                    put("url", entry.url)
                }.toString()
                request("POST", "$base/SelectionTv/Watchlist", cfg.accessToken, body)
            } else {
                val q = URLEncoder.encode(entry.key, "UTF-8")
                request("DELETE", "$base/SelectionTv/Watchlist?key=$q", cfg.accessToken, null)
            }
        }
    }

    suspend fun fetchPersonalSignals(cfg: JellyfinConfig): PersonalSignals = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val raw = runCatching {
            request("GET", "$base/SelectionTv/PersonalSignals", cfg.accessToken, null)
        }.getOrNull() ?: return@withContext PersonalSignals()
        val obj = JSONObject(raw)
        val wishes = hashSetOf<String>()
        val wArr = obj.optJSONArray("Wishes") ?: obj.optJSONArray("wishes")
        if (wArr != null) {
            for (i in 0 until wArr.length()) {
                val n = TextNorm.norm(wArr.optString(i))
                if (n.isNotBlank()) wishes += n
            }
        }
        val favDirs = hashSetOf<String>()
        val dArr = obj.optJSONArray("FavoriteDirectors") ?: obj.optJSONArray("favoriteDirectors")
        if (dArr != null) {
            for (i in 0 until dArr.length()) {
                val n = TextNorm.norm(dArr.optString(i))
                if (n.isNotBlank()) favDirs += n
            }
        }
        val rated = hashMapOf<String, PersonalRated>()
        val rArr = obj.optJSONArray("Rated") ?: obj.optJSONArray("rated")
        if (rArr != null) {
            for (i in 0 until rArr.length()) {
                val r = rArr.optJSONObject(i) ?: continue
                val t = r.optString("Title", r.optString("title"))
                val n = TextNorm.norm(t)
                if (n.isBlank()) continue
                rated[n] = PersonalRated(
                    title = t,
                    rating = r.optDouble("Rating", r.optDouble("rating", 0.0)),
                    heart = r.optBoolean("Heart", r.optBoolean("heart", false)),
                )
            }
        }
        PersonalSignals(wishes = wishes, favoriteDirectors = favDirs, rated = rated)
    }

    private fun extractQuality(item: JSONObject): String {
        var width = item.optInt("Width", 0)
        if (width <= 0) {
            val sources = item.optJSONArray("MediaSources")
            val first = sources?.optJSONObject(0)
            val streams = first?.optJSONArray("MediaStreams")
            if (streams != null) {
                for (i in 0 until streams.length()) {
                    val w = streams.optJSONObject(i)?.optInt("Width", 0) ?: 0
                    if (w > width) width = w
                }
            }
        }
        return when {
            width >= 3800 -> "4K"
            width >= 1900 -> "1080p"
            width >= 1200 -> "720p"
            else -> ""
        }
    }

    private fun extractQualityFromTopic(title: String): String {
        val parts = mutableListOf<String>()
        when {
            Regex("\\b(?:2160p|4k|uhd)\\b", RegexOption.IGNORE_CASE).containsMatchIn(title) -> parts += "4K"
            Regex("\\b1080p\\b", RegexOption.IGNORE_CASE).containsMatchIn(title) -> parts += "1080p"
            Regex("\\b720p\\b", RegexOption.IGNORE_CASE).containsMatchIn(title) -> parts += "720p"
        }
        if (Regex("\\b(?:dolby[ .-]?vision|hdr10\\+?|hdr)\\b", RegexOption.IGNORE_CASE).containsMatchIn(title)) {
            parts += "HDR"
        }
        return parts.joinToString(" · ")
    }

    private fun normalizeServerUrl(raw: String): String {
        val s = raw.trim().trimEnd('/')
        return if (s.startsWith("http://") || s.startsWith("https://")) s else "http://$s"
    }

    private fun request(
        method: String,
        urlStr: String,
        accessToken: String?,
        jsonBody: String?,
        readTimeoutMs: Int = 12_000,
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            val authHeader = if (!accessToken.isNullOrBlank()) {
                "$CLIENT_AUTH, Token=\"$accessToken\""
            } else {
                CLIENT_AUTH
            }
            setRequestProperty("Authorization", authHeader)
            setRequestProperty("X-Emby-Authorization", authHeader)
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
            }
            if (conn.responseCode !in 200..299) {
                val errBody = runCatching { conn.errorStream?.bufferedReader()?.readText() }.getOrNull().orEmpty()
                throw IllegalStateException("HTTP ${conn.responseCode} ${errBody.take(120)}")
            }
            return conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}
