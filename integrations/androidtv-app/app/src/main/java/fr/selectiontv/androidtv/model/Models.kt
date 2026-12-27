package fr.selectiontv.androidtv.model

import java.text.Normalizer

enum class TvTab(val label: String) {
    CE_SOIR("Ce soir"),
    JELLYFIN("Jellyfin"),
    SEMAINE("Semaine"),
    REPLAY("Replay"),
    UPLOADS("Uploads"),
    A_RECUPERER("À récupérer"),
    ARCHIVES("Archives"),
}

enum class TvFilter(val label: String) {
    ALL("Tous"),
    SHORT("< 1 h 45"),
    HIGH_RATED("≥ 7,5"),
    MISSING("Manquants");

    fun next(): TvFilter {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

data class WeekSummary(
    val week: String,
    val short: String,
    val range: String,
    val path: String,
    val heroTitle: String,
    val heroMeta: String,
    val heroImage: String,
    val status: String,
)

data class TvWork(
    val key: String,
    val titleKey: String,
    val title: String,
    val year: Int?,
    val director: String,
    val country: String,
    val genre: String,
    val durationMinutes: Int,
    val slot: String,
    val badge: String,
    val ratings: List<String>,
    val bestScore10: Double,
    val description: String,
    val posterUrls: List<String>,
    val imdbId: String?,
    val tmdbId: String?,
    val aliases: List<String>,
    val sectionId: String,
    val sectionTitle: String,
    val expiryDays: Int? = null,
    val isReserve: Boolean = false,
    val isPrivateUpload: Boolean = false,
    val topicUrl: String = "",
    val uploadQuality: String = "",
)

data class TvSection(
    val id: String,
    val title: String,
    val works: List<TvWork>,
    val reserves: List<TvWork> = emptyList(),
    val targetCount: Int = 0,
)

data class JellyfinMatch(
    val itemId: String,
    val name: String,
    val played: Boolean,
    val quality: String,
    val runTimeMinutes: Int,
    val playbackPositionMinutes: Int,
    val backdropUrl: String,
)

data class WatchlistEntry(
    val key: String,
    val title: String,
    val year: String = "",
    val imdbId: String = "",
    val context: String = "Sélection TV",
    val badge: String = "",
    val url: String = "",
)

data class PersonalRated(
    val title: String,
    val rating: Double,
    val heart: Boolean,
)

data class PersonalSignals(
    val wishes: Set<String> = emptySet(),
    val favoriteDirectors: Set<String> = emptySet(),
    val rated: Map<String, PersonalRated> = emptyMap(),
)

data class JellyfinConfig(
    val serverUrl: String = "",
    val accessToken: String = "",
    val userId: String = "",
    val username: String = "",
    val serverId: String = "",
) {
    val isConnected: Boolean
        get() = serverUrl.isNotBlank() && accessToken.isNotBlank() && userId.isNotBlank()
}

data class QuickConnectSession(
    val code: String,
    val secret: String,
)

data class IssueBundle(
    val week: String,
    val short: String,
    val range: String,
    val sections: List<TvSection>,
    val weeks: List<WeekSummary>,
)

object TextNorm {
    private val nonAlnum = Regex("[^a-z0-9]+")
    private val combining = Regex("\\p{Mn}+")

    fun norm(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val lower = value.lowercase()
        var hasNonAscii = false
        for (i in 0 until lower.length) {
            if (lower[i].code >= 128) {
                hasNonAscii = true
                break
            }
        }
        val base = if (hasNonAscii) {
            Normalizer.normalize(lower, Normalizer.Form.NFD).replace(combining, "")
        } else {
            lower
        }
        val cleaned = base.replace(nonAlnum, " ").trim()
        if (!cleaned.contains("mr") && !cleaned.contains("mrs") && !cleaned.contains("dr")) {
            return cleaned
        }
        return cleaned
            .replace(Regex("\\bmr\\b"), "mister")
            .replace(Regex("\\bmrs\\b"), "missus")
            .replace(Regex("\\bdr\\b"), "doctor")
    }

    fun clean(value: String?): String =
        (value ?: "").replace(Regex("\\s+"), " ").trim()

    fun prettyHeading(raw: String?): String {
        var t = clean(raw).replace(Regex("\\s*\u2014\\s*"), " : ")
        t = t.replace(Regex("\\b(LUNDI|MARDI|MERCREDI|JEUDI|VENDREDI|SAMEDI|DIMANCHE)\\b")) { m ->
            m.value.first() + m.value.drop(1).lowercase()
        }
        t = t.replace(Regex("\\b(JANVIER|FÉVRIER|FEVRIER|MARS|AVRIL|MAI|JUIN|JUILLET|AOÛT|AOUT|SEPTEMBRE|OCTOBRE|NOVEMBRE|DÉCEMBRE|DECEMBRE)\\b")) { m ->
            m.value.lowercase()
        }
        return t
    }

    fun parseDurationMinutes(text: String?): Int {
        val s = text ?: return 0
        Regex("(\\d+)\\s*h\\s*(\\d{1,2})?", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h > 0 || min > 0) return h * 60 + min
        }
        Regex("(\\d{2,3})\\s*min", RegexOption.IGNORE_CASE).find(s)?.let { m ->
            return m.groupValues[1].toIntOrNull() ?: 0
        }
        return 0
    }

    fun formatDuration(mins: Int): String {
        if (mins <= 0) return ""
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "$h h ${m.toString().padStart(2, '0')}" else "$m min"
    }

    fun formatEndTime(mins: Int): String {
        if (mins <= 0) return ""
        val cal = java.util.Calendar.getInstance()
        cal.add(java.util.Calendar.MINUTE, mins)
        val h = cal.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
        val m = cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
        return "Finit à $h h $m"
    }
}
