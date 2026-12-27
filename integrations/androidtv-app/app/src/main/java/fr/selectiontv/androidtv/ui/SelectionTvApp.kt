package fr.selectiontv.androidtv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fr.selectiontv.androidtv.data.JellyfinClient
import fr.selectiontv.androidtv.data.MesEcransClient
import fr.selectiontv.androidtv.data.PrefsStore
import fr.selectiontv.androidtv.data.SelectionTvRepository
import fr.selectiontv.androidtv.model.AppUniverse
import fr.selectiontv.androidtv.model.DiscoveryFilter
import fr.selectiontv.androidtv.model.IssueBundle
import fr.selectiontv.androidtv.model.JellyfinConfig
import fr.selectiontv.androidtv.model.JellyfinMatch
import fr.selectiontv.androidtv.model.MesEcransData
import fr.selectiontv.androidtv.model.MesEcransFilm
import fr.selectiontv.androidtv.model.MesEcransReview
import fr.selectiontv.androidtv.model.MesEcransTab
import fr.selectiontv.androidtv.model.PersonalSignals
import fr.selectiontv.androidtv.model.TextNorm
import fr.selectiontv.androidtv.model.TvFilter
import fr.selectiontv.androidtv.model.TvSection
import fr.selectiontv.androidtv.model.TvTab
import fr.selectiontv.androidtv.model.TvWork
import fr.selectiontv.androidtv.model.WatchlistEntry
import fr.selectiontv.androidtv.model.WeekSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

private data class DisplayRail(
    val id: String,
    val title: String,
    val subtitle: String,
    val works: List<TvWork>,
)

@Composable
fun SelectionTvApp(
    repository: SelectionTvRepository,
    jellyfinClient: JellyfinClient,
    mesEcransClient: MesEcransClient,
    prefs: PrefsStore,
    resumeTick: Int,
    onOpenInJellyfin: (itemId: String, serverUrl: String) -> Unit,
    onOpenTrailer: (TvWork) -> Unit,
    onOpenTrailerByTitle: (String, Int?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var activeUniverse by remember { mutableStateOf(prefs.loadLastUniverse()) }
    var issue by remember { mutableStateOf<IssueBundle?>(null) }
    var loadingError by remember { mutableStateOf<String?>(null) }
    var requestedWeek by remember { mutableStateOf<String?>(null) }

    var mesEcrans by remember { mutableStateOf<MesEcransData?>(null) }
    var meLoading by remember { mutableStateOf(false) }
    var meTab by remember { mutableStateOf(MesEcransTab.A_VOIR) }
    var meFilter by remember { mutableStateOf(DiscoveryFilter.ALL) }
    val meReviews = remember { mutableStateMapOf<String, MesEcransReview>() }
    var meReviewsVersion by remember { mutableIntStateOf(0) }
    var focusedMeFilm by remember { mutableStateOf<MesEcransFilm?>(null) }
    var selectedMeFilm by remember { mutableStateOf<MesEcransFilm?>(null) }
    var reviewingMeFilm by remember { mutableStateOf<MesEcransFilm?>(null) }
    val firstMeFocus = remember { FocusRequester() }

    var jfConfig by remember { mutableStateOf(prefs.loadJellyfinConfig()) }
    var jfIndex by remember { mutableStateOf<JellyfinClient.LibraryIndex?>(null) }
    var jfIndexComplete by remember { mutableStateOf(false) }
    var jfIndexSavedAt by remember { mutableLongStateOf(0L) }
    var jfSyncText by remember { mutableStateOf("") }
    var jfSyncVersion by remember { mutableIntStateOf(0) }
    var forceFullResync by remember { mutableStateOf(false) }

    val matchesByKey = remember { mutableStateMapOf<String, JellyfinMatch>() }
    var matchesVersion by remember { mutableIntStateOf(0) }
    val enrichedItemIds = remember { hashSetOf<String>() }
    val watchlist = remember {
        mutableStateMapOf<String, WatchlistEntry>().apply {
            putAll(prefs.loadLocalWatchlist())
        }
    }
    var privateUploads by remember { mutableStateOf<List<TvWork>>(emptyList()) }
    var signals by remember { mutableStateOf(PersonalSignals()) }

    var activeTab by remember { mutableStateOf(TvTab.CE_SOIR) }
    var activeFilter by remember { mutableStateOf(TvFilter.ALL) }
    var focusedWork by remember { mutableStateOf<TvWork?>(null) }
    var selectedWork by remember { mutableStateOf<TvWork?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var minuteTick by remember { mutableIntStateOf(0) }

    val firstPosterFocus = remember { FocusRequester() }

    // Refresh "Finit à HH h MM" every minute
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            minuteTick++
        }
    }

    // Load & auto-refresh Mes écrans (cache instantané + serveur Jellyfin privé)
    LaunchedEffect(jfConfig, jfSyncVersion) {
        if (!jfConfig.isConnected) {
            mesEcrans = null
            meReviews.clear()
            meReviewsVersion++
            meLoading = false
            mesEcransClient.clearCache(prefs.cacheDir)
            return@LaunchedEffect
        }
        val cachedMe = mesEcransClient.loadCache(prefs.cacheDir, jfConfig)
        if (cachedMe != null) mesEcrans = cachedMe
        meLoading = cachedMe == null
        launch {
            runCatching {
                val fresh = mesEcransClient.fetchAndCache(prefs.cacheDir, jfConfig)
                if (fresh != null) mesEcrans = fresh
            }
            meLoading = false
        }
        launch {
            runCatching {
                val revMap = mesEcransClient.fetchReviews(jfConfig)
                if (revMap.isNotEmpty()) {
                    meReviews.clear()
                    meReviews.putAll(revMap)
                    meReviewsVersion++
                }
            }
        }
    }

    // Silent auto-refresh when returning from Jellyfin (onResume) so watched films & updated plans sync immediately!
    LaunchedEffect(resumeTick) {
        if (resumeTick <= 0 || !jfConfig.isConnected) return@LaunchedEffect
        launch {
            runCatching {
                val updates = jellyfinClient.fetchRecentUpdates(jfConfig, limit = 60)
                val current = jfIndex
                if (current != null && updates.isNotEmpty()) {
                    val merged = withContext(Dispatchers.Default) { current.mergedWith(updates) }
                    jfIndex = merged
                    if (jfIndexComplete) {
                        jellyfinClient.saveIndexCache(
                            prefs.cacheDir,
                            jfConfig,
                            merged,
                            isComplete = true,
                            savedAtMillis = jfIndexSavedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        )
                    }
                }
            }
        }
        launch {
            runCatching {
                val fresh = mesEcransClient.fetchAndCache(prefs.cacheDir, jfConfig)
                if (fresh != null) mesEcrans = fresh
            }
        }
        launch {
            runCatching {
                val revMap = mesEcransClient.fetchReviews(jfConfig)
                if (revMap.isNotEmpty()) {
                    meReviews.clear()
                    meReviews.putAll(revMap)
                    meReviewsVersion++
                }
            }
        }
    }

    // Silent 30-minute background refresh if the app stays open on the TV
    LaunchedEffect(jfConfig) {
        if (!jfConfig.isConnected) return@LaunchedEffect
        while (true) {
            delay(30L * 60L * 1000L)
            runCatching {
                val fresh = mesEcransClient.fetchAndCache(prefs.cacheDir, jfConfig)
                if (fresh != null) mesEcrans = fresh
                val updates = jellyfinClient.fetchRecentUpdates(jfConfig, limit = 60)
                val current = jfIndex
                if (current != null && updates.isNotEmpty()) {
                    jfIndex = withContext(Dispatchers.Default) { current.mergedWith(updates) }
                }
            }
        }
    }

    // Load weekly editorial issue
    LaunchedEffect(requestedWeek) {
        loadingError = null
        runCatching { repository.loadIssue(requestedWeek) }
            .onSuccess { loaded ->
                issue = loaded
                val firstWork = loaded.sections.firstOrNull()?.works?.firstOrNull()
                if (focusedWork == null && firstWork != null) focusedWork = firstWork
            }
            .onFailure { err ->
                loadingError = "Impossible de charger Sélection TV (${err.message ?: "réseau"})."
            }
    }

    // Instant cold-start targeted match (< 1 s) while full index hasn't been cached yet
    LaunchedEffect(issue, jfConfig) {
        val bundle = issue ?: return@LaunchedEffect
        if (!jfConfig.isConnected || jfIndex != null) return@LaunchedEffect
        val allWorks = bundle.sections.flatMap { it.works + it.reserves }
        val targeted = jellyfinClient.fetchTargetedIndex(jfConfig, allWorks)
        if (targeted != null && jfIndex == null) {
            jfIndex = targeted
        }
    }

    // Sync Jellyfin library (instant disk cache + fast delta refresh + lightweight full scan) + private plugin
    LaunchedEffect(jfConfig, jfSyncVersion) {
        if (!jfConfig.isConnected) {
            jfIndex = null
            jfIndexComplete = false
            jfIndexSavedAt = 0L
            matchesByKey.clear()
            matchesVersion++
            enrichedItemIds.clear()
            privateUploads = emptyList()
            signals = PersonalSignals()
            jfSyncText = ""
            jellyfinClient.clearIndexCache(prefs.cacheDir)
            return@LaunchedEffect
        }

        val forceFull = forceFullResync
        forceFullResync = false
        if (forceFull) enrichedItemIds.clear()

        // 1. Instant load from GZIP disk cache (< 100 ms!)
        val cached = if (!forceFull) jellyfinClient.loadIndexCache(prefs.cacheDir, jfConfig) else null
        if (cached != null) {
            jfIndex = cached.index
            jfIndexComplete = cached.isComplete
            jfIndexSavedAt = cached.savedAtMillis
        }

        // 2. Non-blocking, fully guarded private plugin calls
        launch {
            runCatching {
                val uploads = jellyfinClient.fetchPrivateUploads(jfConfig, hours = 24)
                privateUploads = uploads
            }
        }
        launch {
            runCatching {
                val remoteWatchlist = jellyfinClient.fetchWatchlist(jfConfig)
                if (remoteWatchlist.isNotEmpty()) {
                    for ((k, v) in remoteWatchlist) {
                        watchlist[k] = v
                    }
                    prefs.saveLocalWatchlist(watchlist.toMap())
                }
            }
        }
        launch {
            runCatching {
                signals = jellyfinClient.fetchPersonalSignals(jfConfig)
            }
        }

        // 3. Fast incremental delta sync (~0.4 s) if valid cache < 7 days, otherwise lightweight full scan (~3-4 s)
        val cacheFresh = cached != null && cached.isComplete &&
            (System.currentTimeMillis() - cached.savedAtMillis) < JellyfinClient.FULL_RESCAN_MAX_AGE_MS

        if (cacheFresh && cached != null) {
            jfSyncText = "Mise à jour rapide…"
            runCatching {
                val updates = jellyfinClient.fetchRecentUpdates(jfConfig, limit = 150)
                if (updates.isNotEmpty()) {
                    val baseIdx = jfIndex ?: cached.index
                    val merged = baseIdx.mergedWith(updates)
                    jfIndex = merged
                    jellyfinClient.saveIndexCache(prefs.cacheDir, jfConfig, merged, isComplete = true, savedAtMillis = cached.savedAtMillis)
                }
                jfSyncText = ""
            }.onFailure {
                jfSyncText = ""
            }
        } else {
            jfSyncText = if (cached != null) "Actualisation de la bibliothèque…" else "Index Jellyfin…"
            runCatching {
                jellyfinClient.buildLibraryIndex(
                    cfg = jfConfig,
                    onProgress = { count, total ->
                        launch {
                            jfSyncText = if (total > 0) "Index Jellyfin · $count / $total" else "Index Jellyfin · $count titres…"
                        }
                    },
                    onPartialIndex = { partial ->
                        if (cached == null) {
                            launch {
                                val current = jfIndex
                                val nextIdx = if (current != null && current.size < partial.size) {
                                    withContext(Dispatchers.Default) { partial.mergedWith(current.allItems()) }
                                } else {
                                    partial
                                }
                                jfIndex = nextIdx
                            }
                        }
                    },
                )
            }.onSuccess { fullIndex ->
                val now = System.currentTimeMillis()
                jfIndex = fullIndex
                jfIndexComplete = true
                jfIndexSavedAt = now
                jfSyncText = ""
                jellyfinClient.saveIndexCache(prefs.cacheDir, jfConfig, fullIndex, isComplete = true, savedAtMillis = now)
            }.onFailure {
                jfSyncText = if (cached != null) "" else "Serveur Jellyfin hors ligne"
            }
        }
    }

    // Match every loaded work + reserve off the main thread + enrich 4K/HD quality only for matched items
    LaunchedEffect(issue, jfIndex, privateUploads) {
        val idx = jfIndex ?: return@LaunchedEffect
        val bundle = issue ?: return@LaunchedEffect
        val next = withContext(Dispatchers.Default) {
            val map = HashMap<String, JellyfinMatch>()
            for (sec in bundle.sections) {
                for (w in sec.works) idx.match(w)?.let { map[w.key] = it }
                for (r in sec.reserves) idx.match(r)?.let { map[r.key] = it }
            }
            for (u in privateUploads) idx.match(u)?.let { map[u.key] = it }
            map
        }
        matchesByKey.clear()
        matchesByKey.putAll(next)
        matchesVersion++

        if (jfConfig.isConnected) {
            val idsToEnrich = next.values
                .filter { it.quality.isBlank() && enrichedItemIds.add(it.itemId) }
                .map { it.itemId }
            if (idsToEnrich.isNotEmpty()) {
                launch {
                    runCatching {
                        val qualities = jellyfinClient.enrichMatchedQualities(jfConfig, idsToEnrich)
                        if (qualities.isNotEmpty()) {
                            val current = jfIndex
                            if (current != null) {
                                val updated = current.withQualities(qualities)
                                jfIndex = updated
                                if (jfIndexComplete) {
                                    jellyfinClient.saveIndexCache(
                                        prefs.cacheDir,
                                        jfConfig,
                                        updated,
                                        isComplete = true,
                                        savedAtMillis = jfIndexSavedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun personalCueFor(work: TvWork): String? {
        if (signals.wishes.contains(work.titleKey)) return "Envie SensCritique"
        signals.rated[work.titleKey]?.let { r ->
            val scoreStr = if (r.rating % 1.0 == 0.0) r.rating.toInt().toString() else r.rating.toString()
            return "SC $scoreStr/10" + if (r.heart) " ♥" else ""
        }
        val favDir = work.director.split(",", "/").map(TextNorm::norm).firstOrNull { it.isNotBlank() && signals.favoriteDirectors.contains(it) }
        if (favDir != null) return "Cinéaste suivi"
        return null
    }

    // Apply reserve engine cleanly per section
    fun resolvedWorks(section: TvSection): List<TvWork> {
        if (section.reserves.isEmpty()) return section.works
        val target = section.targetCount.takeIf { it > 0 } ?: section.works.size
        val picked = mutableListOf<TvWork>()
        val used = hashSetOf<String>()
        for (w in section.works) {
            if (matchesByKey[w.key]?.played == true) continue
            if (used.add(w.titleKey)) picked += w
            if (picked.size >= target) break
        }
        if (picked.size < target) {
            for (r in section.reserves) {
                if (matchesByKey[r.key]?.played == true) continue
                if (used.add(r.titleKey)) picked += r
                if (picked.size >= target) break
            }
        }
        if (picked.size < target) {
            for (w in section.works) {
                if (used.add(w.titleKey)) picked += w
                if (picked.size >= target) break
            }
        }
        return picked
    }

    fun passesFilter(work: TvWork): Boolean {
        val m = matchesByKey[work.key]
        val mins = (m?.runTimeMinutes ?: 0).takeIf { it > 0 } ?: work.durationMinutes
        return when (activeFilter) {
            TvFilter.ALL -> true
            TvFilter.SHORT -> mins in 1..105
            TvFilter.HIGH_RATED -> work.bestScore10 >= 7.5
            TvFilter.MISSING -> m == null
        }
    }

    val allResolvedWorks = remember(issue, matchesVersion) {
        val bundle = issue ?: return@remember emptyList<TvWork>()
        val seen = hashSetOf<String>()
        val out = mutableListOf<TvWork>()
        for (sec in bundle.sections) {
            for (w in resolvedWorks(sec)) {
                if (seen.add(w.titleKey)) out += w
            }
        }
        out
    }

    val readyCount = remember(allResolvedWorks, matchesVersion) {
        allResolvedWorks.count { w ->
            val m = matchesByKey[w.key]
            m != null && !m.played
        }
    }

    val displayRails = remember(
        issue, activeTab, activeFilter, matchesVersion,
        privateUploads, watchlist.size,
    ) {
        val bundle = issue ?: return@remember emptyList<DisplayRail>()
        fun dedupe(list: List<TvWork>): List<TvWork> {
            val seen = hashSetOf<String>()
            return list.filter { passesFilter(it) && seen.add(it.titleKey) }
        }
        val dayName = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> "dimanche"
            Calendar.MONDAY -> "lundi"
            Calendar.TUESDAY -> "mardi"
            Calendar.WEDNESDAY -> "mercredi"
            Calendar.THURSDAY -> "jeudi"
            Calendar.FRIDAY -> "vendredi"
            else -> "samedi"
        }

        when (activeTab) {
            TvTab.CE_SOIR -> buildList {
                for (sec in bundle.sections.filter { it.id.startsWith("$dayName-") }) {
                    val list = dedupe(resolvedWorks(sec))
                    if (list.isNotEmpty()) add(DisplayRail("tonight-${sec.id}", "Ce soir · ${sec.title}", "${list.size} choix", list))
                }
                val readyNow = dedupe(
                    allResolvedWorks.filter { w ->
                        val m = matchesByKey[w.key]
                        m != null && !m.played
                    }.sortedByDescending { it.bestScore10 },
                ).take(16)
                if (readyNow.isNotEmpty()) {
                    add(DisplayRail("tonight-jf", "Prêts à lancer sur votre Jellyfin", "${readyNow.size} non vus", readyNow))
                }
                for (sec in bundle.sections.filter { it.id.startsWith("rendezvous") || it.id.startsWith("avant-disparition") }) {
                    val list = dedupe(resolvedWorks(sec))
                    if (list.isNotEmpty()) add(DisplayRail("tonight-${sec.id}", sec.title, "${list.size} titres", list))
                }
            }
            TvTab.JELLYFIN -> buildList {
                val ready = dedupe(allResolvedWorks.filter { w ->
                    val m = matchesByKey[w.key]
                    m != null && !m.played
                })
                val inProgress = ready.filter { (matchesByKey[it.key]?.playbackPositionMinutes ?: 0) > 0 }
                if (inProgress.isNotEmpty()) add(DisplayRail("jf-resume", "À reprendre", "${inProgress.size} en cours", inProgress))
                val top = ready.sortedByDescending { it.bestScore10 }.take(18)
                if (top.isNotEmpty()) add(DisplayRail("jf-top", "Les mieux notés chez vous", "${top.size} titres", top))
                for (sec in bundle.sections) {
                    val list = dedupe(resolvedWorks(sec).filter { w ->
                        val m = matchesByKey[w.key]
                        m != null && !m.played
                    })
                    if (list.isNotEmpty()) add(DisplayRail("jf-${sec.id}", sec.title, "${list.size} prêts", list))
                }
            }
            TvTab.SEMAINE -> bundle.sections.mapNotNull { sec ->
                val list = dedupe(resolvedWorks(sec))
                if (list.isEmpty()) null else DisplayRail("week-${sec.id}", sec.title, "${list.size} titres", list)
            }
            TvTab.REPLAY -> bundle.sections
                .filter { Regex("replay|plateforme|sortie|disparition|radar|torrent", RegexOption.IGNORE_CASE).containsMatchIn(it.id) }
                .mapNotNull { sec ->
                    val list = dedupe(resolvedWorks(sec))
                    if (list.isEmpty()) null else DisplayRail("rep-${sec.id}", sec.title, "${list.size} titres", list)
                }
            TvTab.UPLOADS -> {
                val list = dedupe(privateUploads)
                if (list.isEmpty()) emptyList()
                else listOf(DisplayRail("uploads-24h", "Vos Uploads · 24 dernières heures", "${list.size} titres", list))
            }
            TvTab.A_RECUPERER -> {
                val byTitle = (allResolvedWorks + privateUploads).associateBy { it.titleKey }
                val list = watchlist.values.map { entry ->
                    byTitle[entry.key] ?: TvWork(
                        key = "wl:${entry.key}",
                        titleKey = entry.key,
                        title = entry.title,
                        year = entry.year.toIntOrNull(),
                        director = "",
                        country = "",
                        genre = "",
                        durationMinutes = 0,
                        slot = entry.context,
                        badge = entry.badge,
                        ratings = emptyList(),
                        bestScore10 = 0.0,
                        description = "Titre épinglé dans votre liste À récupérer.",
                        posterUrls = emptyList(),
                        imdbId = entry.imdbId.takeIf { it.isNotBlank() },
                        tmdbId = null,
                        aliases = emptyList(),
                        sectionId = "a-recuperer",
                        sectionTitle = "À récupérer",
                    )
                }.distinctBy { it.key }
                if (list.isEmpty()) emptyList()
                else listOf(DisplayRail("watchlist", "Votre liste À récupérer", "${list.size} synchronisés", list))
            }
            TvTab.ARCHIVES -> emptyList()
        }
    }

    // Keep hero always showing a valid focused work + focus first poster once loaded
    var initialFocused by remember { mutableStateOf(false) }
    LaunchedEffect(displayRails) {
        val current = focusedWork
        val stillExists = current != null && displayRails.any { r -> r.works.any { it.key == current.key } }
        if (!stillExists) {
            focusedWork = displayRails.firstOrNull()?.works?.firstOrNull()
        }
        if (!initialFocused && displayRails.isNotEmpty()) {
            initialFocused = true
            delay(120)
            runCatching { firstPosterFocus.requestFocus() }
        }
    }

    fun isMeWatched(film: MesEcransFilm): Boolean {
        val live = if (film.jfId.isNotBlank()) jfIndex?.lookupById(film.jfId) else null
        if (live != null) return live.played
        return film.vuPlan
    }

    fun meProgressMin(film: MesEcransFilm): Int {
        val live = if (film.jfId.isNotBlank()) jfIndex?.lookupById(film.jfId) else null
        return live?.playbackPositionMinutes ?: 0
    }

    fun meReviewOf(film: MesEcransFilm): MesEcransReview? {
        if (film.jfId.isNotBlank()) meReviews[film.jfId]?.let { return it }
        return meReviews[TextNorm.norm(film.titre)]
    }

    val mesEcransRails = remember(mesEcrans, meTab, meFilter, jfIndex, matchesVersion, meReviewsVersion) {
        val data = mesEcrans ?: return@remember emptyList()
        buildMesEcransRails(
            data = data,
            tab = meTab,
            filter = meFilter,
            isWatched = ::isMeWatched,
            isStarted = { f -> f.commence || meProgressMin(f) > 0 },
        )
    }

    var initialMeFocused by remember { mutableStateOf(false) }
    LaunchedEffect(activeUniverse, mesEcransRails, mesEcrans) {
        if (activeUniverse != AppUniverse.MES_ECRANS) return@LaunchedEffect
        val current = focusedMeFilm
        val stillVisible = current != null && mesEcransRails.any { r -> r.items.any { it.key == current.key } }
        if (!stillVisible) {
            focusedMeFilm = mesEcransRails.firstOrNull()?.items?.firstOrNull()
                ?: mesEcrans?.enCours?.firstOrNull()
        }
        if (!initialMeFocused && mesEcransRails.isNotEmpty()) {
            initialMeFocused = true
            delay(120)
            runCatching { firstMeFocus.requestFocus() }
        }
    }

    fun toggleMePlayed(film: MesEcransFilm, explicitPlayed: Boolean? = null) {
        if (film.jfId.isBlank()) return
        val nextPlayed = explicitPlayed ?: !isMeWatched(film)
        val updatedIdx = jfIndex?.withPlayed(film.jfId, nextPlayed)
        if (updatedIdx != null) jfIndex = updatedIdx
        matchesVersion++
        if (jfConfig.isConnected) {
            scope.launch {
                runCatching { jellyfinClient.setPlayed(jfConfig, film.jfId, nextPlayed) }
                if (updatedIdx != null && jfIndexComplete) {
                    jellyfinClient.saveIndexCache(
                        prefs.cacheDir,
                        jfConfig,
                        updatedIdx,
                        isComplete = true,
                        savedAtMillis = jfIndexSavedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    // Back key handling (native, predictable!)
    BackHandler(
        enabled = reviewingMeFilm != null || selectedMeFilm != null || selectedWork != null || showSettings ||
            (activeUniverse == AppUniverse.SELECTION_TV && activeTab != TvTab.CE_SOIR) ||
            (activeUniverse == AppUniverse.MES_ECRANS && meTab != MesEcransTab.A_VOIR),
    ) {
        when {
            reviewingMeFilm != null -> reviewingMeFilm = null
            selectedMeFilm != null -> selectedMeFilm = null
            selectedWork != null -> selectedWork = null
            showSettings -> showSettings = false
            activeUniverse == AppUniverse.MES_ECRANS && meTab != MesEcransTab.A_VOIR -> meTab = MesEcransTab.A_VOIR
            activeUniverse == AppUniverse.SELECTION_TV && activeTab != TvTab.CE_SOIR -> activeTab = TvTab.CE_SOIR
        }
    }

    fun toggleWatchlist(work: TvWork) {
        val key = work.titleKey
        val willAdd = !watchlist.containsKey(key)
        val entry = WatchlistEntry(
            key = key,
            title = work.title,
            year = work.year?.toString().orEmpty(),
            imdbId = work.imdbId.orEmpty(),
            context = work.sectionTitle.ifBlank { "Sélection TV" },
            badge = if (work.isPrivateUpload) "UPLOAD FORUM" else "SÉLECTION TV",
            url = work.topicUrl,
        )
        if (willAdd) watchlist[key] = entry else watchlist.remove(key)
        prefs.saveLocalWatchlist(watchlist.toMap())
        if (jfConfig.isConnected) {
            scope.launch { jellyfinClient.syncWatchlistToggle(jfConfig, willAdd, entry) }
        }
    }

    fun togglePlayed(work: TvWork, match: JellyfinMatch) {
        val nextPlayed = !match.played
        matchesByKey[work.key] = match.copy(played = nextPlayed)
        matchesVersion++
        val updatedIdx = jfIndex?.withPlayed(match.itemId, nextPlayed)
        if (updatedIdx != null) jfIndex = updatedIdx
        if (jfConfig.isConnected) {
            scope.launch {
                runCatching { jellyfinClient.setPlayed(jfConfig, match.itemId, nextPlayed) }
                if (updatedIdx != null && jfIndexComplete) {
                    jellyfinClient.saveIndexCache(
                        prefs.cacheDir,
                        jfConfig,
                        updatedIdx,
                        isComplete = true,
                        savedAtMillis = jfIndexSavedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    fun surpriseMe() {
        if (activeUniverse == AppUniverse.MES_ECRANS) {
            val data = mesEcrans ?: return
            val pool = mesEcransRails.flatMap { it.items }.filter { !isMeWatched(it) }
                .ifEmpty { data.decouvertes.filter { !isMeWatched(it) } }
                .ifEmpty { data.enCours }
            val picked = pool.randomOrNull() ?: return
            focusedMeFilm = picked
            selectedMeFilm = picked
            return
        }
        val pool = allResolvedWorks.filter { w ->
            val m = matchesByKey[w.key]
            m != null && !m.played
        }.ifEmpty { allResolvedWorks }
        val top = pool.filter { it.bestScore10 >= 7.2 }.ifEmpty { pool }
        val picked = top.randomOrNull() ?: return
        focusedWork = picked
        selectedWork = picked
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CinemaColors.Bg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Compact Top Bar (46dp) with 2-universe switcher + tabs - natively focusable via D-pad UP!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(Color(0xF50B0E14))
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                // Universe Switcher: Sélection TV | Mes écrans
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF151A24))
                        .border(1.dp, CinemaColors.Line, RoundedCornerShape(8.dp))
                        .padding(2.dp),
                ) {
                    TvPillButton(
                        text = "Sélection TV",
                        selected = activeUniverse == AppUniverse.SELECTION_TV,
                        accent = if (activeUniverse == AppUniverse.SELECTION_TV) CinemaColors.GoldSoft else null,
                        onClick = {
                            activeUniverse = AppUniverse.SELECTION_TV
                            prefs.saveLastUniverse(AppUniverse.SELECTION_TV)
                        },
                        fontSize = 10.5.sp,
                        horizontalPadding = 9.dp,
                        verticalPadding = 4.dp,
                    )
                    TvPillButton(
                        text = "Mes écrans",
                        selected = activeUniverse == AppUniverse.MES_ECRANS,
                        accent = if (activeUniverse == AppUniverse.MES_ECRANS) CinemaColors.GoldSoft else null,
                        onClick = {
                            activeUniverse = AppUniverse.MES_ECRANS
                            prefs.saveLastUniverse(AppUniverse.MES_ECRANS)
                        },
                        fontSize = 10.5.sp,
                        horizontalPadding = 9.dp,
                        verticalPadding = 4.dp,
                    )
                }

                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeUniverse == AppUniverse.SELECTION_TV) {
                        items(TvTab.entries) { tab ->
                            val count = when (tab) {
                                TvTab.JELLYFIN -> readyCount.takeIf { it > 0 }
                                TvTab.UPLOADS -> privateUploads.size.takeIf { it > 0 }
                                TvTab.A_RECUPERER -> watchlist.size.takeIf { it > 0 }
                                else -> null
                            }
                            TvPillButton(
                                text = tab.label,
                                count = count,
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                fontSize = 11.sp,
                                horizontalPadding = 9.dp,
                                verticalPadding = 5.dp,
                            )
                        }
                    } else {
                        items(MesEcransTab.entries) { tab ->
                            val count = when (tab) {
                                MesEcransTab.CINEASTES -> mesEcrans?.cineastes?.size?.takeIf { it > 0 }
                                MesEcransTab.DECOUVERTES -> mesEcrans?.decouvertes?.size?.takeIf { it > 0 }
                                else -> null
                            }
                            TvPillButton(
                                text = tab.label,
                                count = count,
                                selected = meTab == tab,
                                onClick = { meTab = tab },
                                fontSize = 11.sp,
                                horizontalPadding = 9.dp,
                                verticalPadding = 5.dp,
                            )
                        }
                    }
                }

                if (activeUniverse == AppUniverse.SELECTION_TV) {
                    TvPillButton(
                        text = if (activeFilter == TvFilter.ALL) "Filtre" else activeFilter.label,
                        selected = activeFilter != TvFilter.ALL,
                        accent = if (activeFilter != TvFilter.ALL) CinemaColors.GoldSoft else null,
                        onClick = { activeFilter = activeFilter.next() },
                        fontSize = 10.5.sp,
                        horizontalPadding = 8.dp,
                        verticalPadding = 5.dp,
                    )
                } else {
                    TvPillButton(
                        text = if (meFilter == DiscoveryFilter.ALL) "Filtre" else meFilter.label,
                        selected = meFilter != DiscoveryFilter.ALL,
                        accent = if (meFilter != DiscoveryFilter.ALL) CinemaColors.GoldSoft else null,
                        onClick = {
                            meTab = MesEcransTab.DECOUVERTES
                            meFilter = meFilter.next()
                        },
                        fontSize = 10.5.sp,
                        horizontalPadding = 8.dp,
                        verticalPadding = 5.dp,
                    )
                }
                TvPillButton(
                    text = "Surprends-moi",
                    onClick = ::surpriseMe,
                    fontSize = 10.5.sp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 5.dp,
                )
                TvPillButton(
                    text = if (jfConfig.isConnected) "● Jellyfin" else "Connecter",
                    accent = if (jfConfig.isConnected) CinemaColors.EmeraldBg else CinemaColors.GoldSoft,
                    onClick = { showSettings = true },
                    fontSize = 10.5.sp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 5.dp,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(CinemaColors.Line))

            // 2. Fixed Cinema Hero Stage (176dp - sized specifically for 960x540 DP Fire TV!)
            if (activeUniverse == AppUniverse.MES_ECRANS) {
                val activeFilm = focusedMeFilm
                val activeFiche = activeFilm?.ficheIndex?.let { idx -> mesEcrans?.fiches?.getOrNull(idx) }
                MesEcransHeroStage(
                    film = activeFilm,
                    fiche = activeFiche,
                    watched = activeFilm?.let { isMeWatched(it) } ?: false,
                    progressMin = activeFilm?.let { meProgressMin(it) } ?: 0,
                    review = activeFilm?.let { meReviewOf(it) },
                    syncText = jfSyncText,
                    minuteTick = minuteTick,
                )
            } else {
                HeroStage(
                    work = focusedWork,
                    match = focusedWork?.let { matchesByKey[it.key] },
                    personalCue = focusedWork?.let { personalCueFor(it) },
                    inWatchlist = focusedWork?.let { watchlist.containsKey(it.titleKey) } ?: false,
                    syncText = jfSyncText,
                    minuteTick = minuteTick,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(CinemaColors.Line))

            // 3. Main Content Area (316dp remaining on 540dp Fire TV: full rail + next rail peeking!)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (activeUniverse == AppUniverse.MES_ECRANS) {
                    when {
                        !jfConfig.isConnected -> {
                            Column(
                                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Reliez votre serveur Jellyfin",
                                    color = CinemaColors.Ivory,
                                    fontSize = 18.sp,
                                    fontFamily = CinemaSerif,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Votre espace personnel « Mes écrans » reste 100 % privé et transite uniquement par votre serveur Jellyfin.",
                                    color = CinemaColors.InkSoft,
                                    fontSize = 13.sp,
                                )
                                Spacer(Modifier.height(4.dp))
                                TvPillButton(
                                    text = "Connecter Jellyfin maintenant",
                                    accent = CinemaColors.EmeraldBg,
                                    onClick = { showSettings = true },
                                )
                            }
                        }
                        mesEcrans == null && meLoading -> {
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(color = CinemaColors.Gold, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text("Chargement de Mes écrans…", color = CinemaColors.InkSoft, fontSize = 13.5.sp)
                            }
                        }
                        mesEcrans == null -> {
                            Column(
                                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Mettez à jour le plugin privé sur votre PC",
                                    color = CinemaColors.Ivory,
                                    fontSize = 18.sp,
                                    fontFamily = CinemaSerif,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Lancez une fois l’installeur Jellyfin (plugin v0.8) sur votre ordinateur pour activer l’accès privé à votre espace « Mes écrans · Films ».",
                                    color = CinemaColors.InkSoft,
                                    fontSize = 13.sp,
                                )
                                Spacer(Modifier.height(4.dp))
                                TvPillButton(
                                    text = "Réessayer maintenant",
                                    accent = CinemaColors.GoldSoft,
                                    onClick = { jfSyncVersion++ },
                                )
                            }
                        }
                        meTab == MesEcransTab.CINEASTES -> {
                            MesEcransDirectorsBrowser(
                                directors = mesEcrans!!.cineastes,
                                isWatched = ::isMeWatched,
                                progressOf = ::meProgressMin,
                                reviewOf = ::meReviewOf,
                                onFocusFilm = { focusedMeFilm = it },
                                onSelectFilm = { selectedMeFilm = it },
                            )
                        }
                        mesEcransRails.isEmpty() -> {
                            Column(
                                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Aucun film pour ce filtre",
                                    color = CinemaColors.Ivory,
                                    fontSize = 18.sp,
                                    fontFamily = CinemaSerif,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Cliquez sur le bouton Filtre en haut à droite pour revenir sur « Tout ».",
                                    color = CinemaColors.InkSoft,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(mesEcransRails, key = { _, r -> r.id }) { railIndex, rail ->
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.Bottom,
                                        ) {
                                            Text(
                                                text = rail.title,
                                                color = CinemaColors.Ivory,
                                                fontSize = 14.5.sp,
                                                fontFamily = CinemaSerif,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = rail.subtitle,
                                                color = CinemaColors.Muted,
                                                fontSize = 11.sp,
                                                fontFamily = CinemaSans,
                                            )
                                        }
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 28.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            itemsIndexed(rail.items, key = { _, f -> "${rail.id}:${f.key}" }) { itemIndex, film ->
                                                MesEcransFilmCard(
                                                    film = film,
                                                    watched = isMeWatched(film),
                                                    progressMin = meProgressMin(film),
                                                    review = meReviewOf(film),
                                                    featured = rail.featured,
                                                    onFocus = { focusedMeFilm = film },
                                                    onClick = { selectedMeFilm = film },
                                                    modifier = if (railIndex == 0 && itemIndex == 0) Modifier.focusRequester(firstMeFocus) else Modifier,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else when {
                    loadingError != null -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(loadingError!!, color = CinemaColors.AmberInk, fontSize = 14.sp)
                            TvPillButton(
                                text = "Réessayer",
                                accent = CinemaColors.GoldSoft,
                                onClick = { val prev = requestedWeek; requestedWeek = null; requestedWeek = prev },
                            )
                        }
                    }
                    issue == null -> {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(color = CinemaColors.Gold, modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Text("Chargement de Sélection TV…", color = CinemaColors.InkSoft, fontSize = 13.5.sp)
                        }
                    }
                    activeTab == TvTab.ARCHIVES -> {
                        ArchivesGrid(
                            weeks = issue?.weeks.orEmpty(),
                            currentWeek = issue?.week.orEmpty(),
                            onSelectWeek = { w ->
                                requestedWeek = w.week
                                activeTab = TvTab.CE_SOIR
                            },
                        )
                    }
                    displayRails.isEmpty() -> {
                        Column(
                            modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = when (activeTab) {
                                    TvTab.JELLYFIN -> if (!jfConfig.isConnected) "Reliez votre serveur Jellyfin" else "Aucun film prêt avec ce filtre"
                                    TvTab.UPLOADS -> if (!jfConfig.isConnected) "Connectez Jellyfin pour voir Vos Uploads" else "Aucun upload récent des 24 dernières heures"
                                    TvTab.A_RECUPERER -> "Votre liste À récupérer est vide"
                                    else -> "Aucun titre pour ce filtre"
                                },
                                color = CinemaColors.Ivory,
                                fontSize = 18.sp,
                                fontFamily = CinemaSerif,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    !jfConfig.isConnected && (activeTab == TvTab.JELLYFIN || activeTab == TvTab.UPLOADS) ->
                                        "Cliquez sur « Connecter » en haut à droite pour lier votre serveur Jellyfin par code rapide."
                                    activeTab == TvTab.A_RECUPERER ->
                                        "Ouvrez un film avec OK et sélectionnez « ＋ À récupérer » pour le retrouver sur votre PC."
                                    else ->
                                        "Essayez de repasser le filtre sur « Tous » en haut à droite."
                                },
                                color = CinemaColors.InkSoft,
                                fontSize = 13.sp,
                            )
                            if (!jfConfig.isConnected && (activeTab == TvTab.JELLYFIN || activeTab == TvTab.UPLOADS)) {
                                Spacer(Modifier.height(4.dp))
                                TvPillButton(
                                    text = "Connecter Jellyfin maintenant",
                                    accent = CinemaColors.EmeraldBg,
                                    onClick = { showSettings = true },
                                )
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(displayRails, key = { _, r -> r.id }) { railIndex, rail ->
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Bottom,
                                    ) {
                                        Text(
                                            text = rail.title,
                                            color = CinemaColors.Ivory,
                                            fontSize = 14.5.sp,
                                            fontFamily = CinemaSerif,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = rail.subtitle,
                                            color = CinemaColors.Muted,
                                            fontSize = 11.sp,
                                            fontFamily = CinemaSans,
                                        )
                                    }

                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 28.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        itemsIndexed(rail.works, key = { _, w -> "${rail.id}:${w.key}" }) { itemIndex, work ->
                                            PosterCard(
                                                work = work,
                                                match = matchesByKey[work.key],
                                                personalCue = personalCueFor(work),
                                                inWatchlist = watchlist.containsKey(work.titleKey),
                                                onFocus = { focusedWork = work },
                                                onClick = { selectedWork = work },
                                                modifier = if (railIndex == 0 && itemIndex == 0) Modifier.focusRequester(firstPosterFocus) else Modifier,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Fullscreen Detail Modal (Sélection TV)
        selectedWork?.let { work ->
            DetailOverlay(
                work = work,
                match = matchesByKey[work.key],
                personalCue = personalCueFor(work),
                inWatchlist = watchlist.containsKey(work.titleKey),
                isJellyfinConnected = jfConfig.isConnected,
                onOpenInJellyfin = { itemId -> onOpenInJellyfin(itemId, jfConfig.serverUrl) },
                onOpenTrailer = onOpenTrailer,
                onTogglePlayed = ::togglePlayed,
                onToggleWatchlist = ::toggleWatchlist,
                onOpenSettings = { selectedWork = null; showSettings = true },
                onDismiss = { selectedWork = null },
            )
        }

        // Fullscreen Detail Modal (Mes écrans · Films)
        selectedMeFilm?.let { film ->
            val fiche = film.ficheIndex?.let { idx -> mesEcrans?.fiches?.getOrNull(idx) }
            MesEcransDetailOverlay(
                film = film,
                fiche = fiche,
                watched = isMeWatched(film),
                progressMin = meProgressMin(film),
                review = meReviewOf(film),
                onOpenInJellyfin = { itemId -> onOpenInJellyfin(itemId, jfConfig.serverUrl) },
                onOpenTrailer = { f -> onOpenTrailerByTitle(f.titre, f.annee) },
                onTogglePlayed = { f -> toggleMePlayed(f) },
                onOpenReview = { f -> reviewingMeFilm = f },
                onDismiss = { selectedMeFilm = null },
            )
        }

        // Couch Review Modal (Mes écrans · Avis canapé -> avis-tv.json)
        reviewingMeFilm?.let { film ->
            MesEcransReviewOverlay(
                film = film,
                existing = meReviewOf(film),
                onSave = { verdict, rating, markWatched ->
                    reviewingMeFilm = null
                    val localRev = MesEcransReview(
                        date = "",
                        title = film.titre,
                        year = film.annee,
                        jellyfinId = film.jfId.ifBlank { null },
                        verdict = verdict,
                        rating = rating,
                    )
                    if (film.jfId.isNotBlank()) meReviews[film.jfId] = localRev
                    meReviews[TextNorm.norm(film.titre)] = localRev
                    meReviewsVersion++
                    if (markWatched) toggleMePlayed(film, explicitPlayed = true)
                    if (jfConfig.isConnected) {
                        scope.launch {
                            val updated = mesEcransClient.submitReview(jfConfig, film, verdict, rating)
                            if (updated != null) {
                                meReviews.clear()
                                meReviews.putAll(updated)
                                meReviewsVersion++
                            }
                        }
                    }
                },
                onDismiss = { reviewingMeFilm = null },
            )
        }

        // Settings / Quick Connect Modal
        if (showSettings) {
            SettingsOverlay(
                currentConfig = jfConfig,
                indexedCount = jfIndex?.size ?: 0,
                jellyfinClient = jellyfinClient,
                onConnected = { cfg ->
                    prefs.saveJellyfinConfig(cfg)
                    jfConfig = cfg
                    showSettings = false
                },
                onDisconnect = {
                    prefs.clearJellyfinSession()
                    jellyfinClient.clearIndexCache(prefs.cacheDir)
                    mesEcransClient.clearCache(prefs.cacheDir)
                    jfConfig = prefs.loadJellyfinConfig()
                },
                onResync = {
                    forceFullResync = true
                    jfSyncVersion++
                },
                onDismiss = { showSettings = false },
            )
        }
    }
}

@Composable
private fun HeroStage(
    work: TvWork?,
    match: JellyfinMatch?,
    personalCue: String?,
    inWatchlist: Boolean,
    syncText: String,
    minuteTick: Int,
) {
    // Use minuteTick so end-time recomputes every minute cleanly
    @Suppress("UNUSED_VARIABLE")
    val tick = minuteTick

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .background(Color(0xFF0E121A)),
    ) {
        val artUrl = match?.backdropUrl?.takeIf { it.isNotBlank() } ?: work?.posterUrls?.firstOrNull().orEmpty()
        if (artUrl.isNotBlank()) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.55f)
                    .align(Alignment.CenterEnd),
                alpha = 0.34f,
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.58f)
                    .align(Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF0E121A), Color(0xBB0E121A), Color(0x440E121A)),
                        ),
                    ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (work == null) {
                    Text(
                        text = "Sélection TV",
                        color = CinemaColors.Ivory,
                        fontSize = 22.sp,
                        fontFamily = CinemaSerif,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = listOf(work.sectionTitle, work.slot).filter { it.isNotBlank() }.joinToString(" · ").uppercase(),
                                color = CinemaColors.Gold,
                                fontSize = 9.5.sp,
                                fontFamily = CinemaSans,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (personalCue != null) {
                                CinemaBadge("★ $personalCue", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 9.sp)
                            }
                            if (work.expiryDays != null) {
                                val secured = match != null
                                CinemaBadge(
                                    text = if (secured) "Sécurisé Jellyfin" else if (work.expiryDays == 0) "Dernier jour" else "Expire J-${work.expiryDays}",
                                    bg = if (secured) CinemaColors.EmeraldBg else CinemaColors.AmberBg,
                                    fg = if (secured) CinemaColors.EmeraldInk else CinemaColors.AmberInk,
                                    border = if (secured) CinemaColors.Emerald else CinemaColors.Amber,
                                    fontSize = 9.sp,
                                )
                            }
                        }

                        Text(
                            text = work.title,
                            color = CinemaColors.Ivory,
                            fontSize = 21.sp,
                            lineHeight = 24.sp,
                            fontFamily = CinemaSerif,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        val mins = (match?.runTimeMinutes ?: 0).takeIf { it > 0 } ?: work.durationMinutes
                        val metaLine = listOfNotNull(
                            work.director.takeIf { it.isNotBlank() },
                            work.year?.toString(),
                            work.country.takeIf { it.isNotBlank() },
                            TextNorm.formatDuration(mins).takeIf { it.isNotBlank() },
                        ).joinToString(" · ")

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (metaLine.isNotBlank()) {
                                Text(metaLine, color = CinemaColors.InkSoft, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (mins > 0) {
                                Text(
                                    text = "· ${TextNorm.formatEndTime(mins)}",
                                    color = CinemaColors.Gold,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (match != null) {
                                CinemaBadge(
                                    text = if (match.played) "✓ Vu" else "▶ Prêt dans Jellyfin",
                                    bg = if (match.played) Color(0x18FFFFFF) else CinemaColors.EmeraldBg,
                                    fg = if (match.played) CinemaColors.InkSoft else CinemaColors.EmeraldInk,
                                    border = if (match.played) CinemaColors.Line else CinemaColors.Emerald,
                                    fontSize = 9.5.sp,
                                )
                                if (match.quality.isNotBlank()) {
                                    CinemaBadge(match.quality, CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 9.5.sp)
                                }
                            }
                            for (r in work.ratings.take(3)) {
                                CinemaBadge(r, fontSize = 9.5.sp)
                            }
                            if (inWatchlist) {
                                CinemaBadge("✓ À récupérer", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 9.5.sp)
                            }
                        }

                        Text(
                            text = work.description.ifBlank { "Appuyez sur OK pour ouvrir la fiche complète." },
                            color = Color(0xFFE5DFD4),
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp,
                            fontFamily = CinemaSerif,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (match != null) "OK : ouvrir la fiche & Jellyfin  ·  ↑ Onglets" else "OK : critique complète, bande-annonce & À récupérer  ·  ↑ Onglets",
                            color = CinemaColors.Muted,
                            fontSize = 10.sp,
                            fontFamily = CinemaSans,
                        )
                        if (syncText.isNotBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(CinemaColors.Gold))
                                Text(syncText, color = CinemaColors.Gold, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }

            // Crisp right poster card
            val poster = work?.posterUrls?.firstOrNull()
            if (!poster.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .width(92.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CinemaColors.Surface2)
                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(6.dp)),
                ) {
                    AsyncImage(
                        model = poster,
                        contentDescription = work.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterCard(
    work: TvWork,
    match: JellyfinMatch?,
    personalCue: String?,
    inWatchlist: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val posterShape = RoundedCornerShape(6.dp)
    val isReady = match != null && !match.played
    val isPlayed = match != null && match.played

    Column(
        modifier = modifier
            .width(102.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(posterShape)
                .background(CinemaColors.Surface2)
                .border(
                    BorderStroke(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) CinemaColors.Gold else Color(0x22FFFFFF),
                    ),
                    posterShape,
                ),
        ) {
            var posterIdx by remember(work.key) { mutableIntStateOf(0) }
            val posterUrl = work.posterUrls.getOrNull(posterIdx)
            if (!posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = posterUrl,
                    contentDescription = work.title,
                    contentScale = ContentScale.Crop,
                    onError = { if (posterIdx + 1 < work.posterUrls.size) posterIdx++ else posterIdx = work.posterUrls.size },
                    modifier = Modifier.fillMaxSize(),
                    alpha = when {
                        focused -> 1f
                        isPlayed -> 0.55f
                        isReady -> 0.98f
                        else -> 0.84f
                    },
                )
            } else {
                Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.BottomStart) {
                    Text(
                        text = work.title,
                        color = CinemaColors.InkSoft,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontFamily = CinemaSerif,
                        fontWeight = FontWeight.Bold,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Bottom-left: ONLY show badge for Jellyfin present/played (zero grey "Non retrouvé" clutter!)
            if (isReady) {
                Box(Modifier.align(Alignment.BottomStart).padding(5.dp)) {
                    CinemaBadge(
                        text = "▶" + if (match!!.quality.isNotBlank()) " ${match.quality}" else "",
                        bg = CinemaColors.EmeraldBg,
                        fg = CinemaColors.EmeraldInk,
                        border = CinemaColors.Emerald,
                        fontSize = 8.5.sp,
                    )
                }
            } else if (isPlayed) {
                Box(Modifier.align(Alignment.BottomStart).padding(5.dp)) {
                    CinemaBadge("✓ Vu", Color(0xCC0F141C), CinemaColors.InkSoft, CinemaColors.Line, 8.5.sp)
                }
            }

            // Top-right: compact badges (SensCritique wish, Expiring, Watchlist, Reserve)
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (personalCue != null) {
                    CinemaBadge("★", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 8.5.sp)
                }
                if (work.expiryDays != null && match == null) {
                    CinemaBadge(
                        text = if (work.expiryDays == 0) "J-0" else "J-${work.expiryDays}",
                        bg = CinemaColors.AmberBg,
                        fg = CinemaColors.AmberInk,
                        border = CinemaColors.Amber,
                        fontSize = 8.5.sp,
                    )
                }
                if (inWatchlist) {
                    CinemaBadge("＋", Color(0xE0261C34), Color(0xFFF0E2FF), Color(0x99C4A0E8), 8.5.sp)
                }
                if (work.isReserve) {
                    CinemaBadge("Rés.", Color(0xE0121E30), Color(0xFFE4F0FF), Color(0x8891ACCC), 8.sp)
                }
            }

            // Playback progress bar if started in Jellyfin
            if (match != null && match.playbackPositionMinutes > 0 && match.runTimeMinutes > 0) {
                val frac = (match.playbackPositionMinutes.toFloat() / match.runTimeMinutes.toFloat()).coerceIn(0.05f, 0.95f)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x88000000)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(CinemaColors.Gold))
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            text = work.title,
            color = if (focused) Color.White else CinemaColors.InkSoft,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontFamily = CinemaSans,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ArchivesGrid(
    weeks: List<WeekSummary>,
    currentWeek: String,
    onSelectWeek: (WeekSummary) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Archives des numéros publiés (${weeks.size})",
            color = CinemaColors.Ivory,
            fontSize = 16.sp,
            fontFamily = CinemaSerif,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 28.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(weeks, key = { it.week }) { w ->
                var focused by remember { mutableStateOf(false) }
                val isCurrent = w.week == currentWeek
                val shape = RoundedCornerShape(8.dp)
                Column(
                    modifier = Modifier
                        .width(196.dp)
                        .clip(shape)
                        .background(if (focused) CinemaColors.Surface2 else if (isCurrent) CinemaColors.GoldSoft else CinemaColors.Surface)
                        .border(
                            BorderStroke(if (focused) 3.dp else 1.dp, if (focused) CinemaColors.Gold else if (isCurrent) CinemaColors.GoldBorder else CinemaColors.Line),
                            shape,
                        )
                        .onFocusChanged { focused = it.isFocused }
                        .focusable()
                        .clickable { onSelectWeek(w) }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = w.short.uppercase(),
                        color = CinemaColors.Gold,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = w.range.ifBlank { w.week },
                        color = CinemaColors.Ivory,
                        fontSize = 14.sp,
                        fontFamily = CinemaSerif,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                    )
                    if (w.heroTitle.isNotBlank()) {
                        Text(
                            text = w.heroTitle,
                            color = CinemaColors.InkSoft,
                            fontSize = 11.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
