package fr.selectiontv.androidtv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import fr.selectiontv.androidtv.model.DiscoveryFilter
import fr.selectiontv.androidtv.model.MesEcransData
import fr.selectiontv.androidtv.model.MesEcransDirector
import fr.selectiontv.androidtv.model.MesEcransFiche
import fr.selectiontv.androidtv.model.MesEcransFilm
import fr.selectiontv.androidtv.model.MesEcransReview
import fr.selectiontv.androidtv.model.MesEcransTab
import fr.selectiontv.androidtv.model.TextNorm
import java.util.Locale

data class MesEcransRail(
    val id: String,
    val title: String,
    val subtitle: String,
    val items: List<MesEcransFilm>,
    val featured: Boolean = false,
)

fun buildResolvedEnCours(
    data: MesEcransData,
    isWatched: (MesEcransFilm) -> Boolean,
): List<MesEcransFilm> {
    val queuesByPlaisir = data.files.associateBy { TextNorm.norm(it.plaisir) }
    val usedIds = hashSetOf<String>()
    val result = mutableListOf<MesEcransFilm>()

    for (film in data.enCours) {
        val filmIdKey = film.jfId.ifBlank { TextNorm.norm(film.titre) }
        if (!isWatched(film)) {
            usedIds += filmIdKey
            result += film
            continue
        }
        // Automatically promote the first unwatched movie from the same pleasure queue!
        val queue = queuesByPlaisir[TextNorm.norm(film.plaisir)]
        val replacement = queue?.items?.firstOrNull { cand ->
            val ck = cand.jfId.ifBlank { TextNorm.norm(cand.titre) }
            !isWatched(cand) && !usedIds.contains(ck)
        }
        if (replacement != null) {
            val rk = replacement.jfId.ifBlank { TextNorm.norm(replacement.titre) }
            usedIds += rk
            result += replacement.copy(
                key = "promoted:${film.plaisir}:$rk",
                plaisir = film.plaisir,
                promotedFromQueue = true,
            )
        } else {
            usedIds += filmIdKey
            result += film
        }
    }
    return result
}

fun buildMesEcransRails(
    data: MesEcransData,
    tab: MesEcransTab,
    filter: DiscoveryFilter,
    isWatched: (MesEcransFilm) -> Boolean,
    isStarted: (MesEcransFilm) -> Boolean,
): List<MesEcransRail> {
    fun filterDiscovery(list: List<MesEcransFilm>): List<MesEcransFilm> = list.filter { f ->
        when (filter) {
            DiscoveryFilter.ALL -> true
            DiscoveryFilter.SHORT -> f.dureeMin in 1..95
            DiscoveryFilter.WISHES -> f.envie
            DiscoveryFilter.CLASSICS -> (f.annee ?: 9999) < 1970
            DiscoveryFilter.SEVENTIES_NINETIES -> (f.annee ?: 0) in 1970..1999
            DiscoveryFilter.RECENT -> (f.annee ?: 0) >= 2000
        }
    }

    return when (tab) {
        MesEcransTab.A_VOIR -> buildList {
            val current3 = buildResolvedEnCours(data, isWatched)
            if (current3.isNotEmpty()) {
                val majLabel = if (data.maj.isNotBlank()) "Plan du ${data.maj}" else "3 plaisirs"
                add(MesEcransRail("me-encours", "Vos 3 films du moment", majLabel, current3, featured = true))
            }
            val resumeList = (data.reprendre + data.decouvertes.filter { isStarted(it) })
                .filter { !isWatched(it) }
                .distinctBy { it.jfId.ifBlank { TextNorm.norm(it.titre) } }
                .take(12)
            if (resumeList.isNotEmpty()) {
                add(MesEcransRail("me-reprendre", "À reprendre sur Jellyfin", "${resumeList.size} en cours", resumeList))
            }
            val recentAdds = data.nouveautes.filter { !isWatched(it) }.distinctBy { it.key }
            if (recentAdds.isNotEmpty()) {
                val sub = if (data.nouveautesDate.isNotBlank()) "Lot du ${data.nouveautesDate}" else "${recentAdds.size} titres"
                add(MesEcransRail("me-nouveautes", "Derniers ajouts chez vous", sub, recentAdds))
            }
            val shortList = (data.files.flatMap { it.items } + data.decouvertes)
                .filter { !isWatched(it) && it.dureeMin in 1..95 }
                .distinctBy { it.jfId.ifBlank { TextNorm.norm(it.titre) } }
                .take(16)
            if (shortList.isNotEmpty()) {
                add(MesEcransRail("me-court", "Court ce soir (moins d’1 h 35)", "${shortList.size} films prêts", shortList))
            }
        }
        MesEcransTab.FILES -> data.files.mapNotNull { q ->
            val list = q.items.filter { !isWatched(it) }.distinctBy { it.key }.ifEmpty { q.items.distinctBy { it.key } }
            if (list.isEmpty()) null else MesEcransRail("me-file-${TextNorm.norm(q.plaisir)}", q.plaisir, "${list.size} dans la file", list)
        }
        MesEcransTab.ENVIES -> data.envies.mapNotNull { ev ->
            val list = ev.items.distinctBy { it.key }
            if (list.isEmpty()) null else MesEcransRail("me-envie-${TextNorm.norm(ev.envie)}", ev.envie, "${list.size} films", list)
        }
        MesEcransTab.CINEASTES -> emptyList() // Rendered by dedicated Director browser view
        MesEcransTab.DECOUVERTES -> buildList {
            val pool = filterDiscovery(data.decouvertes.filter { !isWatched(it) })
            if (pool.isEmpty()) return@buildList
            val top = pool.take(24)
            add(MesEcransRail("me-dec-top", "Les plus proches de vos goûts", "${pool.size} films filtrés", top))
            val wishes = pool.filter { it.envie }.drop(0).take(24)
            if (wishes.isNotEmpty() && filter != DiscoveryFilter.WISHES) {
                add(MesEcransRail("me-dec-wishes", "Dans vos envies SensCritique", "${wishes.size} prêts sur Jellyfin", wishes))
            }
            val rest = pool.drop(24)
            if (rest.isNotEmpty()) {
                val classics = rest.filter { (it.annee ?: 9999) < 1975 }.take(24)
                if (classics.isNotEmpty()) add(MesEcransRail("me-dec-classic", "Grands classiques & patrimoine", "${classics.size} titres", classics))
                val modern = rest.filter { (it.annee ?: 0) >= 1975 }.take(24)
                if (modern.isNotEmpty()) add(MesEcransRail("me-dec-modern", "Cinéma moderne & contemporain", "${modern.size} titres", modern))
                val more = rest.drop(48).take(30)
                if (more.isNotEmpty()) add(MesEcransRail("me-dec-more", "Suite de vos découvertes", "${more.size} pépites", more))
            }
        }
    }
}

@Composable
fun MesEcransHeroStage(
    film: MesEcransFilm?,
    fiche: MesEcransFiche?,
    watched: Boolean,
    progressMin: Int,
    review: MesEcransReview?,
    syncText: String,
    minuteTick: Int,
) {
    @Suppress("UNUSED_VARIABLE")
    val tick = minuteTick

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(176.dp)
            .background(Color(0xFF101219)),
    ) {
        val artUrl = film?.backdropUrl?.takeIf { it.isNotBlank() } ?: film?.posterUrl.orEmpty()
        if (artUrl.isNotBlank()) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.56f)
                    .align(Alignment.CenterEnd),
                alpha = 0.36f,
            )
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.60f)
                    .align(Alignment.CenterEnd)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF101219), Color(0xBB101219), Color(0x38101219)),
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
                if (film == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "MES ÉCRANS · FILMS",
                            color = CinemaColors.Gold,
                            fontSize = 10.sp,
                            fontFamily = CinemaSans,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                        Text(
                            text = "Votre cinémathèque personnelle",
                            color = CinemaColors.Ivory,
                            fontSize = 21.sp,
                            fontFamily = CinemaSerif,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val eyebrow = listOfNotNull(
                                film.plaisir.takeIf { it.isNotBlank() },
                                film.rankInQueue?.let { "File #$it" },
                                if (film.promotedFromQueue) "Suivant de la file" else null,
                            ).joinToString(" · ").ifBlank { "Mes écrans · Films" }.uppercase()
                            Text(
                                text = eyebrow,
                                color = CinemaColors.Gold,
                                fontSize = 9.5.sp,
                                fontFamily = CinemaSans,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (film.envie) {
                                CinemaBadge("★ Envie SC", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 9.sp)
                            }
                            if (review != null) {
                                val rTxt = buildString {
                                    append("Mon avis : ")
                                    if (review.rating != null) append("${review.rating}/10 ")
                                    append(review.verdict)
                                }.trim()
                                CinemaBadge(rTxt, CinemaColors.EmeraldBg, CinemaColors.EmeraldInk, CinemaColors.Emerald, 9.sp)
                            }
                        }

                        Text(
                            text = film.titre,
                            color = CinemaColors.Ivory,
                            fontSize = 21.sp,
                            lineHeight = 24.sp,
                            fontFamily = CinemaSerif,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        val metaLine = listOfNotNull(
                            film.reals.take(2).joinToString(", ").takeIf { it.isNotBlank() },
                            film.annee?.toString(),
                            film.pays.take(2).joinToString(", ").takeIf { it.isNotBlank() },
                            TextNorm.formatDuration(film.dureeMin).takeIf { it.isNotBlank() },
                        ).joinToString(" · ")

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (metaLine.isNotBlank()) {
                                Text(metaLine, color = CinemaColors.InkSoft, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            val remaining = if (progressMin in 1 until film.dureeMin) film.dureeMin - progressMin else film.dureeMin
                            if (remaining > 0) {
                                Text(
                                    text = "· ${TextNorm.formatEndTime(remaining)}",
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
                            if (film.jfId.isNotBlank()) {
                                CinemaBadge(
                                    text = when {
                                        watched -> "✓ Vu"
                                        progressMin > 0 -> "▶ Reprendre ($progressMin min)"
                                        else -> "▶ Prêt sur Jellyfin"
                                    },
                                    bg = if (watched) Color(0x18FFFFFF) else CinemaColors.EmeraldBg,
                                    fg = if (watched) CinemaColors.InkSoft else CinemaColors.EmeraldInk,
                                    border = if (watched) CinemaColors.Line else CinemaColors.Emerald,
                                    fontSize = 9.5.sp,
                                )
                            }
                            film.scMoy?.let { moy ->
                                CinemaBadge("SensCritique ${String.format(Locale.FRANCE, "%.1f", moy)}", fontSize = 9.5.sp)
                            }
                            for (g in film.genres.take(2)) {
                                CinemaBadge(g, fontSize = 9.sp)
                            }
                        }

                        val pitch = fiche?.pourquoi?.takeIf { it.isNotBlank() }
                            ?: film.pourquoiCourt.takeIf { it.isNotBlank() }
                            ?: film.resume.takeIf { it.isNotBlank() }
                            ?: "Appuyez sur OK pour ouvrir la fiche complète et lancer le film dans Jellyfin."
                        Text(
                            text = pitch,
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
                            text = "OK : fiche complète, Jellyfin & avis canapé  ·  ↑ Changer d’onglet ou d’univers",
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

            val poster = film?.posterUrl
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
                        contentDescription = film.titre,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
fun MesEcransFilmCard(
    film: MesEcransFilm,
    watched: Boolean,
    progressMin: Int,
    review: MesEcransReview?,
    featured: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val posterShape = RoundedCornerShape(7.dp)
    val cardWidth = if (featured) 118.dp else 102.dp

    Column(
        modifier = modifier
            .width(cardWidth)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        if (featured && film.plaisir.isNotBlank()) {
            Text(
                text = film.plaisir.uppercase(),
                color = if (focused) CinemaColors.Gold else CinemaColors.Muted,
                fontSize = 8.5.sp,
                fontFamily = CinemaSans,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(posterShape)
                .background(CinemaColors.Surface2)
                .border(
                    BorderStroke(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) CinemaColors.Gold else if (featured) CinemaColors.GoldBorder else Color(0x22FFFFFF),
                    ),
                    posterShape,
                ),
        ) {
            if (film.posterUrl.isNotBlank()) {
                AsyncImage(
                    model = film.posterUrl,
                    contentDescription = film.titre,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    alpha = when {
                        focused -> 1f
                        watched -> 0.52f
                        else -> 0.96f
                    },
                )
            } else {
                Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.BottomStart) {
                    Text(
                        text = film.titre,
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

            // Bottom-left status
            Box(Modifier.align(Alignment.BottomStart).padding(5.dp)) {
                when {
                    watched -> CinemaBadge("✓ Vu", Color(0xCC0F141C), CinemaColors.InkSoft, CinemaColors.Line, 8.5.sp)
                    film.promotedFromQueue -> CinemaBadge("▶ Suivant", CinemaColors.EmeraldBg, CinemaColors.EmeraldInk, CinemaColors.Emerald, 8.sp)
                    film.rankInQueue != null -> CinemaBadge("#${film.rankInQueue}", Color(0xD80D1119), CinemaColors.Gold, CinemaColors.GoldBorder, 8.5.sp)
                    film.jfId.isNotBlank() -> CinemaBadge("▶", CinemaColors.EmeraldBg, CinemaColors.EmeraldInk, CinemaColors.Emerald, 8.5.sp)
                }
            }

            // Top-right badges (SC score, envie, saved review)
            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (review?.rating != null) {
                    CinemaBadge("${review.rating}/10", CinemaColors.EmeraldBg, CinemaColors.EmeraldInk, CinemaColors.Emerald, 8.sp)
                } else if (film.scMoy != null) {
                    CinemaBadge(String.format(Locale.FRANCE, "%.1f", film.scMoy), Color(0xD80D1119), CinemaColors.Ivory, CinemaColors.Line, 8.sp)
                }
                if (film.envie) {
                    CinemaBadge("★", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 8.sp)
                }
            }

            // Progress bar if started
            if (progressMin > 0 && film.dureeMin > 0) {
                val frac = (progressMin.toFloat() / film.dureeMin.toFloat()).coerceIn(0.05f, 0.95f)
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
            text = film.titre,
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
fun MesEcransDirectorsBrowser(
    directors: List<MesEcransDirector>,
    isWatched: (MesEcransFilm) -> Boolean,
    progressOf: (MesEcransFilm) -> Int,
    reviewOf: (MesEcransFilm) -> MesEcransReview?,
    onFocusFilm: (MesEcransFilm) -> Unit,
    onSelectFilm: (MesEcransFilm) -> Unit,
) {
    var selectedIdx by remember(directors) { mutableIntStateOf(0) }
    val activeDirector = directors.getOrNull(selectedIdx)

    LaunchedEffect(activeDirector) {
        activeDirector?.manquants?.firstOrNull()?.let(onFocusFilm)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 10.dp, bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "directors-strip") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Vos ${directors.size} cinéastes préférés",
                    color = CinemaColors.Ivory,
                    fontSize = 14.5.sp,
                    fontFamily = CinemaSerif,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 28.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(directors, key = { _, d -> d.nom }) { idx, dir ->
                        var focused by remember { mutableStateOf(false) }
                        val selected = idx == selectedIdx
                        val shape = RoundedCornerShape(8.dp)
                        Column(
                            modifier = Modifier
                                .width(172.dp)
                                .clip(shape)
                                .background(
                                    when {
                                        focused -> CinemaColors.Surface2
                                        selected -> CinemaColors.GoldSoft
                                        else -> CinemaColors.Surface
                                    },
                                )
                                .border(
                                    BorderStroke(
                                        width = if (focused) 2.5.dp else 1.dp,
                                        color = if (focused) CinemaColors.Gold else if (selected) CinemaColors.GoldBorder else CinemaColors.Line,
                                    ),
                                    shape,
                                )
                                .onFocusChanged {
                                    focused = it.isFocused
                                    if (it.isFocused) selectedIdx = idx
                                }
                                .focusable()
                                .clickable { selectedIdx = idx }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = dir.nom,
                                color = if (focused || selected) Color.White else CinemaColors.Ivory,
                                fontSize = 13.sp,
                                fontFamily = CinemaSerif,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Moy. ${String.format(Locale.FRANCE, "%.1f", dir.moy)}/10 · ${dir.vus} vus",
                                color = CinemaColors.Gold,
                                fontSize = 10.sp,
                                fontFamily = CinemaSans,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${dir.dispo} film(s) prêts sur Jellyfin",
                                color = CinemaColors.InkSoft,
                                fontSize = 10.sp,
                                fontFamily = CinemaSans,
                            )
                        }
                    }
                }
            }
        }

        if (activeDirector != null) {
            item(key = "director-films-${activeDirector.nom}") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = "À découvrir chez ${activeDirector.nom}",
                            color = CinemaColors.Ivory,
                            fontSize = 14.5.sp,
                            fontFamily = CinemaSerif,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${activeDirector.manquants.size} sélectionnés",
                            color = CinemaColors.Muted,
                            fontSize = 11.sp,
                        )
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(activeDirector.manquants, key = { it.key }) { film ->
                            MesEcransFilmCard(
                                film = film,
                                watched = isWatched(film),
                                progressMin = progressOf(film),
                                review = reviewOf(film),
                                featured = false,
                                onFocus = { onFocusFilm(film) },
                                onClick = { onSelectFilm(film) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MesEcransDetailOverlay(
    film: MesEcransFilm,
    fiche: MesEcransFiche?,
    watched: Boolean,
    progressMin: Int,
    review: MesEcransReview?,
    onOpenInJellyfin: (String) -> Unit,
    onOpenTrailer: (MesEcransFilm) -> Unit,
    onTogglePlayed: (MesEcransFilm) -> Unit,
    onOpenReview: (MesEcransFilm) -> Unit,
    onDismiss: () -> Unit,
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(film.key) {
        runCatching { primaryFocus.requestFocus() }
    }

    val metaParts = listOfNotNull(
        film.reals.take(2).joinToString(", ").takeIf { it.isNotBlank() },
        film.annee?.toString(),
        film.pays.take(2).joinToString(", ").takeIf { it.isNotBlank() },
        film.genres.take(2).joinToString(", ").takeIf { it.isNotBlank() },
        TextNorm.formatDuration(film.dureeMin).takeIf { it.isNotBlank() },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE806080C)),
        contentAlignment = Alignment.Center,
    ) {
        val bgArt = film.backdropUrl.ifBlank { film.posterUrl }
        if (bgArt.isNotBlank()) {
            AsyncImage(
                model = bgArt,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                alpha = 0.20f,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(listOf(Color(0xEE0A0C10), Color(0xCC0A0C10), Color(0xAA0A0C10)))),
            )
        }

        val shape = RoundedCornerShape(12.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .fillMaxHeight(0.86f)
                .clip(shape)
                .background(Color(0xF512161F))
                .border(1.dp, Color(0x33F6F1E7), shape)
                .padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(155.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CinemaColors.Surface2)
                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(8.dp)),
            ) {
                if (film.posterUrl.isNotBlank()) {
                    AsyncImage(
                        model = film.posterUrl,
                        contentDescription = film.titre,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = listOfNotNull(
                        "MES ÉCRANS · FILMS",
                        film.plaisir.takeIf { it.isNotBlank() }?.uppercase(),
                        film.rankInQueue?.let { "FILE #$it" },
                    ).joinToString(" · "),
                    color = CinemaColors.Gold,
                    fontSize = 10.5.sp,
                    fontFamily = CinemaSans,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )

                Text(
                    text = film.titre,
                    color = CinemaColors.Ivory,
                    fontSize = 25.sp,
                    lineHeight = 29.sp,
                    fontFamily = CinemaSerif,
                    fontWeight = FontWeight.Bold,
                )

                if (metaParts.isNotEmpty()) {
                    val remaining = if (progressMin in 1 until film.dureeMin) film.dureeMin - progressMin else film.dureeMin
                    val endSuffix = if (remaining > 0) " · ${TextNorm.formatEndTime(remaining)}" else ""
                    Text(
                        text = metaParts.joinToString(" · ") + endSuffix,
                        color = CinemaColors.InkSoft,
                        fontSize = 13.sp,
                        fontFamily = CinemaSans,
                    )
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (film.jfId.isNotBlank()) {
                        CinemaBadge(
                            text = if (watched) "✓ Déjà vu" else if (progressMin > 0) "▶ En cours ($progressMin min)" else "▶ Prêt sur votre Jellyfin",
                            bg = if (watched) Color(0x18FFFFFF) else CinemaColors.EmeraldBg,
                            fg = if (watched) CinemaColors.InkSoft else CinemaColors.EmeraldInk,
                            border = if (watched) CinemaColors.Line else CinemaColors.Emerald,
                            fontSize = 10.5.sp,
                        )
                    }
                    film.scMoy?.let { moy ->
                        CinemaBadge("SensCritique ${String.format(Locale.FRANCE, "%.1f", moy)}", fontSize = 10.5.sp)
                    }
                    if (film.envie) {
                        CinemaBadge("★ Dans vos envies", CinemaColors.GoldSoft, CinemaColors.Gold, CinemaColors.GoldBorder, 10.5.sp)
                    }
                    if (review != null) {
                        val txt = buildString {
                            append("Votre avis : ")
                            if (review.rating != null) append("${review.rating}/10 · ")
                            append(review.verdict)
                        }
                        CinemaBadge(txt, CinemaColors.EmeraldBg, CinemaColors.EmeraldInk, CinemaColors.Emerald, 10.5.sp)
                    }
                }

                if (film.acteurs.isNotEmpty()) {
                    Text(
                        text = "Avec : ${film.acteurs.joinToString(", ")}",
                        color = CinemaColors.Muted,
                        fontSize = 11.5.sp,
                        fontFamily = CinemaSans,
                    )
                }

                // Structured editorial blocks from Fiches films et séries.md
                val whyBlock = fiche?.pourquoi?.takeIf { it.isNotBlank() } ?: film.pourquoiCourt
                if (whyBlock.isNotBlank()) {
                    FicheBlock(label = "POURQUOI VOUS", text = whyBlock, accent = CinemaColors.Gold)
                }
                val storyBlock = fiche?.histoire?.takeIf { it.isNotBlank() } ?: film.resume
                if (storyBlock.isNotBlank()) {
                    FicheBlock(label = "L’HISTOIRE", text = storyBlock, accent = CinemaColors.Ivory)
                }
                if (!fiche?.avant.isNullOrBlank()) {
                    FicheBlock(label = "AVANT DE LANCER", text = fiche!!.avant, accent = CinemaColors.InkSoft)
                }
                if (!fiche?.garde.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(CinemaColors.AmberBg)
                            .border(1.dp, CinemaColors.Amber, RoundedCornerShape(6.dp))
                            .padding(10.dp),
                    ) {
                        Text(
                            text = "Mise en garde : ${fiche!!.garde}",
                            color = CinemaColors.AmberInk,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontFamily = CinemaSans,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (film.jfId.isNotBlank()) {
                        TvPillButton(
                            text = if (progressMin > 0) "▶ Reprendre dans Jellyfin" else "▶ Ouvrir dans Jellyfin",
                            onClick = { onOpenInJellyfin(film.jfId) },
                            accent = CinemaColors.EmeraldBg,
                            fontSize = 12.5.sp,
                            horizontalPadding = 16.dp,
                            verticalPadding = 9.dp,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )
                    }
                    TvPillButton(
                        text = if (review != null) "★ Modifier mon avis" else "★ Donner mon avis",
                        onClick = { onOpenReview(film) },
                        accent = CinemaColors.GoldSoft,
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        verticalPadding = 9.dp,
                        modifier = if (film.jfId.isBlank()) Modifier.focusRequester(primaryFocus) else Modifier,
                    )
                    TvPillButton(
                        text = "Bande-annonce",
                        onClick = { onOpenTrailer(film) },
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        verticalPadding = 9.dp,
                    )
                    if (film.jfId.isNotBlank()) {
                        TvPillButton(
                            text = if (watched) "Marquer non vu" else "✓ Marquer vu",
                            onClick = { onTogglePlayed(film) },
                            fontSize = 12.sp,
                            horizontalPadding = 14.dp,
                            verticalPadding = 9.dp,
                        )
                    }
                    TvPillButton(
                        text = "Fermer",
                        onClick = onDismiss,
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        verticalPadding = 9.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun FicheBlock(label: String, text: String, accent: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = label,
            color = accent,
            fontSize = 10.sp,
            fontFamily = CinemaSans,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.9.sp,
        )
        Text(
            text = text,
            color = Color(0xFFE7E1D6),
            fontSize = 13.sp,
            lineHeight = 18.5.sp,
            fontFamily = CinemaSerif,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MesEcransReviewOverlay(
    film: MesEcransFilm,
    existing: MesEcransReview?,
    onSave: (verdict: String, rating: Int, markWatched: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val verdicts = listOf(
        "Coup de cœur ♥" to 9,
        "Très bien" to 8,
        "Bien" to 7,
        "Moyen" to 5,
        "Déçu" to 4,
        "Lâché" to 3,
    )
    var selectedVerdict by remember { mutableStateOf(existing?.verdict?.ifBlank { "Très bien" } ?: "Très bien") }
    var selectedRating by remember { mutableIntStateOf(existing?.rating ?: 8) }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEB06080C)),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .clip(shape)
                .background(Color(0xF812161F))
                .border(1.dp, CinemaColors.GoldBorder, shape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "AVIS CANAPÉ · CARNET MES ÉCRANS",
                color = CinemaColors.Gold,
                fontSize = 10.5.sp,
                fontFamily = CinemaSans,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
            Text(
                text = film.titre + (film.annee?.let { " ($it)" } ?: ""),
                color = CinemaColors.Ivory,
                fontSize = 21.sp,
                fontFamily = CinemaSerif,
                fontWeight = FontWeight.Bold,
            )

            Text("1. Votre ressenti :", color = CinemaColors.InkSoft, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                verdicts.forEachIndexed { idx, (label, defaultScore) ->
                    TvPillButton(
                        text = label,
                        selected = selectedVerdict == label,
                        accent = if (selectedVerdict == label) CinemaColors.GoldSoft else null,
                        onClick = {
                            selectedVerdict = label
                            selectedRating = defaultScore
                        },
                        fontSize = 12.sp,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                        modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }

            Text("2. Note sur 10 :", color = CinemaColors.InkSoft, fontSize = 12.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (score in 1..10) {
                    TvPillButton(
                        text = "$score",
                        selected = selectedRating == score,
                        accent = if (selectedRating == score) CinemaColors.EmeraldBg else null,
                        onClick = { selectedRating = score },
                        fontSize = 12.sp,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                    )
                }
            }

            Text(
                text = "L’avis est sauvegardé sur votre PC pour la revue du dimanche, et le film sera marqué vu dans Jellyfin (sauf si « Lâché »).",
                color = CinemaColors.Muted,
                fontSize = 11.sp,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TvPillButton(
                    text = "✓ Enregistrer ($selectedRating/10 · $selectedVerdict)",
                    accent = CinemaColors.EmeraldBg,
                    onClick = {
                        val markWatched = selectedVerdict != "Lâché"
                        onSave(selectedVerdict, selectedRating, markWatched)
                    },
                    fontSize = 12.5.sp,
                    horizontalPadding = 16.dp,
                    verticalPadding = 9.dp,
                )
                TvPillButton(
                    text = "Annuler",
                    onClick = onDismiss,
                    fontSize = 12.sp,
                    horizontalPadding = 14.dp,
                    verticalPadding = 9.dp,
                )
            }
        }
    }
}
