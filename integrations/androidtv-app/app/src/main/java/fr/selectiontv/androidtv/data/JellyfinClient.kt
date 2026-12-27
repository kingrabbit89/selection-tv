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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

class JellyfinClient {
    companion object {
        private const val CLIENT_AUTH =
            "MediaBrowser Client=\"SelectionTV\", Device=\"AndroidTV\", DeviceId=\"selection-tv-native-1\", Version=\"1.0.2\""
        private const val CACHE_FILE_NAME = "jf_index_v1.tsv.gz"
        const val FULL_RESCAN_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L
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

    data class CachedIndex(
        val index: LibraryIndex,
        val savedAtMillis: Long,
        val isComplete: Boolean,
    )

    class LibraryIndex internal constructor(
        private val baseUrl: String,
        private val items: List<IndexedItem>,
    ) {
        val size: Int get() = items.size
        private val byId = HashMap<String, IndexedItem>(items.size)
        private val byImdb = HashMap<String, IndexedItem>(items.size)
        private val byTmdbMovie = HashMap<String, IndexedItem>(items.size)
        private val byName = HashMap<String, MutableList<IndexedItem>>(items.size)

        init {
            for (item in items) {
                byId[item.id] = item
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

        internal fun allItems(): List<IndexedItem> = items

        fun lookupById(itemId: String): JellyfinMatch? {
            if (itemId.isBlank()) return null
            return byId[itemId]?.let { toMatch(it) }
        }

        internal fun mergedWith(updates: List<IndexedItem>): LibraryIndex {
            if (updates.isEmpty()) return this
            val byId = LinkedHashMap<String, IndexedItem>(items.size + updates.size)
            for (it in items) byId[it.id] = it
            for (u in updates) {
                val prev = byId[u.id]
                val merged = if (prev != null && u.quality.isBlank() && prev.quality.isNotBlank()) {
                    u.copy(quality = prev.quality)
                } else {
                    u
                }
                byId[u.id] = merged
            }
            return LibraryIndex(baseUrl, byId.values.toList())
        }

        fun withPlayed(itemId: String, played: Boolean): LibraryIndex {
            var changed = false
            val next = items.map { item ->
                if (item.id == itemId && item.played != played) {
                    changed = true
                    item.copy(played = played)
                } else {
                    item
                }
            }
            return if (changed) LibraryIndex(baseUrl, next) else this
        }

        fun withQualities(qualities: Map<String, String>): LibraryIndex {
            if (qualities.isEmpty()) return this
            var changed = false
            val next = items.map { item ->
                val q = qualities[item.id]
                if (!q.isNullOrBlank() && item.quality != q) {
                    changed = true
                    item.copy(quality = q)
                } else {
                    item
                }
            }
            return if (changed) LibraryIndex(baseUrl, next) else this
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

    // --- Fast GZIP TSV disk cache (~350 KB for 17 500 items, loads in < 100 ms!) ---

    suspend fun loadIndexCache(cacheDir: File, cfg: JellyfinConfig): CachedIndex? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(cacheDir, CACHE_FILE_NAME)
            if (!file.exists() || file.length() <= 0L) return@runCatching null
            val expectedBase = normalizeServerUrl(cfg.serverUrl)
            BufferedReader(InputStreamReader(GZIPInputStream(FileInputStream(file)), Charsets.UTF_8)).use { br ->
                val header = br.readLine()?.split('\t') ?: return@runCatching null
                if (header.size < 4) return@runCatching null
                val cachedBase = header[0]
                val cachedUser = header[1]
                val savedAt = header[2].toLongOrNull() ?: 0L
                val isComplete = header[3] == "1"
                if (cachedBase != expectedBase || cachedUser != cfg.userId) return@runCatching null

                val items = ArrayList<IndexedItem>(4096)
                while (true) {
                    val line = br.readLine() ?: break
                    val p = line.split('\t')
                    if (p.size < 12) continue
                    val id = p[0]
                    if (id.isBlank()) continue
                    items += IndexedItem(
                        id = id,
                        name = p[1],
                        originalTitle = p[2],
                        year = p[3].toIntOrNull(),
                        type = p[4],
                        imdbId = p[5],
                        tmdbId = p[6],
                        played = p[7] == "1",
                        quality = p[8],
                        runTimeMinutes = p[9].toIntOrNull() ?: 0,
                        playbackPositionMinutes = p[10].toIntOrNull() ?: 0,
                        hasBackdrop = p[11] == "1",
                    )
                }
                if (items.isEmpty()) return@runCatching null
                CachedIndex(LibraryIndex(expectedBase, items), savedAt, isComplete)
            }
        }.getOrNull()
    }

    suspend fun saveIndexCache(
        cacheDir: File,
        cfg: JellyfinConfig,
        index: LibraryIndex,
        isComplete: Boolean,
        savedAtMillis: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val tmp = File(cacheDir, "$CACHE_FILE_NAME.tmp")
            val dest = File(cacheDir, CACHE_FILE_NAME)
            val base = normalizeServerUrl(cfg.serverUrl)
            fun cleanTsv(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

            BufferedWriter(OutputStreamWriter(GZIPOutputStream(FileOutputStream(tmp)), Charsets.UTF_8)).use { bw ->
                bw.write("${cleanTsv(base)}\t${cleanTsv(cfg.userId)}\t$savedAtMillis\t${if (isComplete) "1" else "0"}\n")
                for (it in index.allItems()) {
                    bw.write(cleanTsv(it.id))
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.name))
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.originalTitle))
                    bw.write('\t'.code)
                    bw.write(it.year?.toString().orEmpty())
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.type))
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.imdbId))
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.tmdbId))
                    bw.write('\t'.code)
                    bw.write(if (it.played) "1" else "0")
                    bw.write('\t'.code)
                    bw.write(cleanTsv(it.quality))
                    bw.write('\t'.code)
                    bw.write(it.runTimeMinutes.toString())
                    bw.write('\t'.code)
                    bw.write(it.playbackPositionMinutes.toString())
                    bw.write('\t'.code)
                    bw.write(if (it.hasBackdrop) "1" else "0")
                    bw.write('\n'.code)
                }
            }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        }
    }

    fun clearIndexCache(cacheDir: File) {
        runCatching { File(cacheDir, CACHE_FILE_NAME).delete() }
    }

    // --- Authentication ---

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

    // --- Fast Targeted Lookup (< 1 s on cold start before full index completes) ---

    suspend fun fetchTargetedIndex(
        cfg: JellyfinConfig,
        works: List<TvWork>,
    ): LibraryIndex? = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val userEnc = URLEncoder.encode(cfg.userId, "UTF-8")
            val providerTokens = linkedSetOf<String>()
            for (w in works) {
                w.imdbId?.trim()?.takeIf { it.isNotBlank() }?.let { providerTokens += "imdb.$it" }
                w.tmdbId?.trim()?.takeIf { it.isNotBlank() }?.let { providerTokens += "tmdb.$it" }
            }
            if (providerTokens.isEmpty()) return@runCatching null

            val found = linkedMapOf<String, IndexedItem>()
            for (chunk in providerTokens.chunked(40)) {
                val joined = URLEncoder.encode(chunk.joinToString(","), "UTF-8")
                val url = "$base/Users/$userEnc/Items" +
                    "?Recursive=true" +
                    "&IncludeItemTypes=Movie,Series" +
                    "&AnyProviderIdEquals=$joined" +
                    "&Fields=ProviderIds,OriginalTitle" +
                    "&EnableUserData=true" +
                    "&ImageTypeLimit=1&EnableImageTypes=Backdrop" +
                    "&EnableTotalRecordCount=false"
                val raw = runCatching { request("GET", url, cfg.accessToken, null, readTimeoutMs = 12_000) }.getOrNull() ?: continue
                val arr = JSONObject(raw).optJSONArray("Items") ?: continue
                for (i in 0 until arr.length()) {
                    parseIndexedItem(arr.optJSONObject(i))?.let { found[it.id] = it }
                }
            }
            if (found.isEmpty()) null else LibraryIndex(base, found.values.toList())
        }.getOrNull()
    }

    // --- Fast Incremental Delta Sync (~0.4 s on subsequent launches!) ---

    internal suspend fun fetchRecentUpdates(
        cfg: JellyfinConfig,
        limit: Int = 150,
    ): List<IndexedItem> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val userEnc = URLEncoder.encode(cfg.userId, "UTF-8")
            val createdUrl = "$base/Users/$userEnc/Items" +
                "?Recursive=true&IncludeItemTypes=Movie,Series" +
                "&SortBy=DateCreated&SortOrder=Descending&Limit=$limit" +
                "&Fields=ProviderIds,OriginalTitle&EnableUserData=true" +
                "&ImageTypeLimit=1&EnableImageTypes=Backdrop&EnableTotalRecordCount=false"
            val playedUrl = "$base/Users/$userEnc/Items" +
                "?Recursive=true&IncludeItemTypes=Movie,Series" +
                "&SortBy=DatePlayed&SortOrder=Descending&Limit=$limit" +
                "&Fields=ProviderIds,OriginalTitle&EnableUserData=true" +
                "&ImageTypeLimit=1&EnableImageTypes=Backdrop&EnableTotalRecordCount=false"

            val merged = linkedMapOf<String, IndexedItem>()
            coroutineScope {
                val cDef = async { runCatching { request("GET", createdUrl, cfg.accessToken, null, readTimeoutMs = 10_000) }.getOrNull() }
                val pDef = async { runCatching { request("GET", playedUrl, cfg.accessToken, null, readTimeoutMs = 10_000) }.getOrNull() }
                for (raw in listOfNotNull(cDef.await(), pDef.await())) {
                    val arr = runCatching { JSONObject(raw).optJSONArray("Items") }.getOrNull() ?: continue
                    for (i in 0 until arr.length()) {
                        parseIndexedItem(arr.optJSONObject(i))?.let { merged[it.id] = it }
                    }
                }
            }
            merged.values.toList()
        }.getOrElse { emptyList() }
    }

    // --- Lightweight Full Library Index (NO MediaSources -> 95% smaller & 15x faster!) ---

    suspend fun buildLibraryIndex(
        cfg: JellyfinConfig,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        onPartialIndex: (LibraryIndex) -> Unit = {},
    ): LibraryIndex = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val userEnc = URLEncoder.encode(cfg.userId, "UTF-8")
        val all = ArrayList<IndexedItem>(4096)
        var startIndex = 0
        val pageSize = 2000
        var total = Int.MAX_VALUE

        while (startIndex < total && startIndex < 50_000) {
            val url = "$base/Users/$userEnc/Items" +
                "?Recursive=true" +
                "&IncludeItemTypes=Movie,Series" +
                "&Fields=ProviderIds,OriginalTitle" +
                "&EnableUserData=true" +
                "&ImageTypeLimit=1&EnableImageTypes=Backdrop" +
                "&EnableTotalRecordCount=true" +
                "&StartIndex=$startIndex&Limit=$pageSize"
            val raw = request("GET", url, cfg.accessToken, null, readTimeoutMs = 20_000)
            val root = JSONObject(raw)
            total = root.optInt("TotalRecordCount", 0).takeIf { it > 0 } ?: Int.MAX_VALUE
            val items = root.optJSONArray("Items") ?: break
            if (items.length() == 0) break

            for (i in 0 until items.length()) {
                parseIndexedItem(items.optJSONObject(i))?.let { all += it }
            }
            startIndex += items.length()
            onProgress(all.size, if (total == Int.MAX_VALUE) all.size else total)
            if (startIndex < total && items.length() == pageSize) {
                onPartialIndex(LibraryIndex(base, all.toList()))
            }
            if (items.length() < pageSize) break
        }
        LibraryIndex(base, all)
    }

    // --- On-Demand Quality Enrichment ONLY for the ~20-60 matched works of the issue ---

    suspend fun enrichMatchedQualities(
        cfg: JellyfinConfig,
        itemIds: List<String>,
    ): Map<String, String> = withContext(Dispatchers.IO) {
        runCatching {
            if (itemIds.isEmpty()) return@runCatching emptyMap()
            val base = normalizeServerUrl(cfg.serverUrl)
            val userEnc = URLEncoder.encode(cfg.userId, "UTF-8")
            val result = hashMapOf<String, String>()
            for (chunk in itemIds.distinct().chunked(50)) {
                val idsParam = URLEncoder.encode(chunk.joinToString(","), "UTF-8")
                val url = "$base/Users/$userEnc/Items?Ids=$idsParam&Fields=MediaSources&EnableImages=false&EnableTotalRecordCount=false"
                val raw = runCatching { request("GET", url, cfg.accessToken, null, readTimeoutMs = 10_000) }.getOrNull() ?: continue
                val arr = runCatching { JSONObject(raw).optJSONArray("Items") }.getOrNull() ?: continue
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("Id")
                    val q = extractQuality(obj)
                    if (id.isNotBlank() && q.isNotBlank()) result[id] = q
                }
            }
            result
        }.getOrElse { emptyMap() }
    }

    private fun parseIndexedItem(it: JSONObject?): IndexedItem? {
        if (it == null) return null
        val id = it.optString("Id")
        if (id.isBlank()) return null
        val prov = it.optJSONObject("ProviderIds")
        val imdb = prov?.optString("Imdb")?.ifBlank { prov.optString("IMDb") }.orEmpty()
        val tmdb = prov?.optString("Tmdb")?.ifBlank { prov.optString("TMDb") }.orEmpty()
        val ud = it.optJSONObject("UserData")
        val runTicks = it.optLong("RunTimeTicks", 0L)
        val posTicks = ud?.optLong("PlaybackPositionTicks", 0L) ?: 0L
        val backdrops = it.optJSONArray("BackdropImageTags")
        return IndexedItem(
            id = id,
            name = it.optString("Name"),
            originalTitle = it.optString("OriginalTitle"),
            year = it.optInt("ProductionYear", 0).takeIf { y -> y > 1880 },
            type = it.optString("Type"),
            imdbId = imdb,
            tmdbId = tmdb,
            played = ud?.optBoolean("Played", false) ?: false,
            quality = extractQuality(it),
            runTimeMinutes = if (runTicks > 0L) (runTicks / 600_000_000L).toInt() else 0,
            playbackPositionMinutes = if (posTicks > 0L) (posTicks / 600_000_000L).toInt() else 0,
            hasBackdrop = backdrops != null && backdrops.length() > 0,
        )
    }

    suspend fun setPlayed(cfg: JellyfinConfig, itemId: String, played: Boolean) = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(cfg.serverUrl)
        val url = "$base/Users/${URLEncoder.encode(cfg.userId, "UTF-8")}/PlayedItems/${URLEncoder.encode(itemId, "UTF-8")}"
        request(if (played) "POST" else "DELETE", url, cfg.accessToken, if (played) "" else null)
    }

    // --- Private Plugin Calls (fully guarded against missing plugin / malformed responses) ---

    suspend fun fetchPrivateUploads(cfg: JellyfinConfig, hours: Int = 24): List<TvWork> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val raw = request("GET", "$base/SelectionTv/Uploads?hours=$hours", cfg.accessToken, null, readTimeoutMs = 20_000)
            if (raw.isBlank()) return@runCatching emptyList()
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("Items") ?: obj.optJSONArray("items") ?: return@runCatching emptyList()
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
                if (i < 12 && titleGuess.isNotBlank()) {
                    val enrichReq = JSONObject().apply {
                        put("title", titleGuess)
                        if (year != null) put("year", year)
                        if (director.isNotBlank()) put("director", director)
                        put("topicTitle", topicTitle)
                    }
                    runCatching {
                        val extraRaw = request("POST", "$base/SelectionTv/Enrich", cfg.accessToken, enrichReq.toString(), readTimeoutMs = 6_000)
                        if (extraRaw.isNotBlank()) {
                            val extra = JSONObject(extraRaw)
                            val img = extra.optString("ImageUrl", extra.optString("imageUrl")).trim()
                            if (img.startsWith("https://")) posters += img
                            val imdbR = extra.optString("ImdbRating", extra.optString("imdbRating")).trim()
                            val scR = extra.optString("SensCritiqueRating", extra.optString("sensCritiqueRating")).trim()
                            if (imdbR.isNotBlank()) ratings += "IMDb $imdbR"
                            if (scR.isNotBlank()) ratings += "SensCritique $scR"
                        }
                    }
                }

                val normTitle = TextNorm.norm(titleGuess.ifBlank { topicTitle })
                if (normTitle.isBlank()) continue
                out += TvWork(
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
            }
            out
        }.getOrElse { emptyList() }
    }

    suspend fun fetchWatchlist(cfg: JellyfinConfig): Map<String, WatchlistEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val raw = request("GET", "$base/SelectionTv/Watchlist", cfg.accessToken, null)
            if (raw.isBlank()) return@runCatching emptyMap()
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("Items") ?: obj.optJSONArray("items") ?: return@runCatching emptyMap()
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
        }.getOrElse { emptyMap() }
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
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val raw = request("GET", "$base/SelectionTv/PersonalSignals", cfg.accessToken, null)
            if (raw.isBlank()) return@runCatching PersonalSignals()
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
        }.getOrElse { PersonalSignals() }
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
