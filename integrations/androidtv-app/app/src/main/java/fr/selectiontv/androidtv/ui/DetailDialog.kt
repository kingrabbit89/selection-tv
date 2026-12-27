package fr.selectiontv.androidtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import fr.selectiontv.androidtv.model.JellyfinMatch
import fr.selectiontv.androidtv.model.TextNorm
import fr.selectiontv.androidtv.model.TvWork

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailOverlay(
    work: TvWork,
    match: JellyfinMatch?,
    personalCue: String?,
    inWatchlist: Boolean,
    isJellyfinConnected: Boolean,
    onOpenInJellyfin: (String) -> Unit,
    onOpenTrailer: (TvWork) -> Unit,
    onTogglePlayed: (TvWork, JellyfinMatch) -> Unit,
    onToggleWatchlist: (TvWork) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(work.key) {
        runCatching { primaryFocus.requestFocus() }
    }

    val durationMin = (match?.runTimeMinutes ?: 0).takeIf { it > 0 } ?: work.durationMinutes
    val metaParts = listOfNotNull(
        work.director.takeIf { it.isNotBlank() },
        work.year?.toString(),
        work.country.takeIf { it.isNotBlank() },
        work.genre.takeIf { it.isNotBlank() },
        TextNorm.formatDuration(durationMin).takeIf { it.isNotBlank() },
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE806080C)),
        contentAlignment = Alignment.Center,
    ) {
        val backdrop = match?.backdropUrl?.takeIf { it.isNotBlank() } ?: work.posterUrls.firstOrNull().orEmpty()
        if (backdrop.isNotBlank()) {
            AsyncImage(
                model = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                alpha = 0.18f,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xEE0A0C10), Color(0xCC0A0C10), Color(0xAA0A0C10)),
                        ),
                    ),
            )
        }

        val panelShape = RoundedCornerShape(12.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .fillMaxHeight(0.84f)
                .clip(panelShape)
                .background(Color(0xF412161F))
                .border(1.dp, Color(0x33F6F1E7), panelShape)
                .padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // Left poster
            Box(
                modifier = Modifier
                    .width(155.dp)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CinemaColors.Surface2)
                    .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.BottomStart,
            ) {
                val posterUrl = work.posterUrls.firstOrNull()
                if (!posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = posterUrl,
                        contentDescription = work.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = work.title,
                        color = CinemaColors.Ivory,
                        fontFamily = CinemaSerif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Right editorial info + actions
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = listOf(work.sectionTitle, work.slot).filter { it.isNotBlank() }.joinToString(" · ").uppercase(),
                        color = CinemaColors.Gold,
                        fontSize = 10.5.sp,
                        fontFamily = CinemaSans,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        maxLines = 1,
                    )
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    text = work.title,
                    color = CinemaColors.Ivory,
                    fontSize = 25.sp,
                    lineHeight = 29.sp,
                    fontFamily = CinemaSerif,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            color = CinemaColors.InkSoft,
                            fontSize = 12.5.sp,
                            fontFamily = CinemaSans,
                        )
                    }
                    if (durationMin > 0) {
                        Text(
                            text = "· ${TextNorm.formatEndTime(durationMin)}",
                            color = CinemaColors.Gold,
                            fontSize = 12.5.sp,
                            fontFamily = CinemaSans,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (match != null) {
                        CinemaBadge(
                            text = if (match.played) "✓ Vu dans Jellyfin" else "▶ Disponible dans Jellyfin",
                            bg = if (match.played) Color(0x18FFFFFF) else CinemaColors.EmeraldBg,
                            fg = if (match.played) CinemaColors.InkSoft else CinemaColors.EmeraldInk,
                            border = if (match.played) CinemaColors.Line else CinemaColors.Emerald,
                        )
                        if (match.quality.isNotBlank()) {
                            CinemaBadge(
                                text = match.quality,
                                bg = CinemaColors.GoldSoft,
                                fg = CinemaColors.Gold,
                                border = CinemaColors.GoldBorder,
                            )
                        }
                        if (match.playbackPositionMinutes > 0) {
                            CinemaBadge(
                                text = "Reprise ${TextNorm.formatDuration(match.playbackPositionMinutes)}",
                                bg = CinemaColors.GoldSoft,
                                fg = CinemaColors.Gold,
                                border = CinemaColors.GoldBorder,
                            )
                        }
                    } else if (isJellyfinConnected) {
                        CinemaBadge(
                            text = "Absent de Jellyfin",
                            bg = Color(0x12FFFFFF),
                            fg = CinemaColors.Muted,
                        )
                    }
                    if (personalCue != null) {
                        CinemaBadge(
                            text = "★ $personalCue",
                            bg = CinemaColors.GoldSoft,
                            fg = CinemaColors.Gold,
                            border = CinemaColors.GoldBorder,
                        )
                    }
                    if (work.expiryDays != null) {
                        val secured = match != null
                        CinemaBadge(
                            text = if (secured) "✓ Sécurisé dans Jellyfin" else if (work.expiryDays == 0) "Expire aujourd’hui" else "Expire dans ${work.expiryDays} j",
                            bg = if (secured) CinemaColors.EmeraldBg else CinemaColors.AmberBg,
                            fg = if (secured) CinemaColors.EmeraldInk else CinemaColors.AmberInk,
                            border = if (secured) CinemaColors.Emerald else CinemaColors.Amber,
                        )
                    }
                    for (r in work.ratings) {
                        CinemaBadge(text = r)
                    }
                }

                Spacer(Modifier.height(12.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = work.description.ifBlank { "Aucune note critique supplémentaire pour ce titre." },
                        color = Color(0xFFEAE4D9),
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        fontFamily = CinemaSerif,
                    )
                }

                Spacer(Modifier.height(14.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (match != null) {
                        TvPillButton(
                            text = "▶ Ouvrir dans Jellyfin",
                            onClick = { onOpenInJellyfin(match.itemId) },
                            accent = CinemaColors.EmeraldBg,
                            fontSize = 12.5.sp,
                            horizontalPadding = 16.dp,
                            verticalPadding = 9.dp,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )
                    } else if (!isJellyfinConnected) {
                        TvPillButton(
                            text = "Connecter Jellyfin",
                            onClick = onOpenSettings,
                            accent = CinemaColors.GoldSoft,
                            fontSize = 12.5.sp,
                            horizontalPadding = 16.dp,
                            verticalPadding = 9.dp,
                            modifier = Modifier.focusRequester(primaryFocus),
                        )
                    }

                    TvPillButton(
                        text = "Bande-annonce",
                        onClick = { onOpenTrailer(work) },
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        verticalPadding = 9.dp,
                        modifier = if (match == null && isJellyfinConnected) Modifier.focusRequester(primaryFocus) else Modifier,
                    )

                    if (match != null) {
                        TvPillButton(
                            text = if (match.played) "Marquer non vu" else "✓ Marquer vu",
                            onClick = { onTogglePlayed(work, match) },
                            fontSize = 12.sp,
                            horizontalPadding = 14.dp,
                            verticalPadding = 9.dp,
                        )
                    }

                    TvPillButton(
                        text = if (inWatchlist) "✓ Dans À récupérer" else "＋ À récupérer",
                        onClick = { onToggleWatchlist(work) },
                        accent = if (inWatchlist) CinemaColors.GoldSoft else null,
                        fontSize = 12.sp,
                        horizontalPadding = 14.dp,
                        verticalPadding = 9.dp,
                    )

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
