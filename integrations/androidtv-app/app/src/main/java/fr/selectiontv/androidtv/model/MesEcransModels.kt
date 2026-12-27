package fr.selectiontv.androidtv.model

enum class AppUniverse(val id: String, val label: String) {
    SELECTION_TV("selection_tv", "Sélection TV"),
    MES_ECRANS("mes_ecrans", "Mes écrans"),
}

enum class MesEcransTab(val label: String) {
    A_VOIR("À voir"),
    FILES("Files d’attente"),
    ENVIES("Selon l’envie"),
    CINEASTES("Cinéastes"),
    DECOUVERTES("Découvertes"),
}

enum class DiscoveryFilter(val label: String) {
    ALL("Tout"),
    SHORT("< 1 h 35"),
    WISHES("Mes envies ★"),
    CLASSICS("Avant 1970"),
    SEVENTIES_NINETIES("1970-1999"),
    RECENT("2000+");

    fun next(): DiscoveryFilter = entries[(ordinal + 1) % entries.size]
}

data class MesEcransFiche(
    val titre: String,
    val pourquoi: String,
    val histoire: String,
    val avant: String,
    val garde: String,
    val brut: String,
)

data class MesEcransFilm(
    val key: String,
    val titre: String,
    val annee: Int?,
    val jfId: String,
    val dureeMin: Int,
    val reals: List<String>,
    val acteurs: List<String>,
    val genres: List<String>,
    val pays: List<String>,
    val resume: String,
    val plaisir: String,
    val pourquoiCourt: String,
    val scMoy: Double?,
    val envie: Boolean,
    val commence: Boolean,
    val vuPlan: Boolean,
    val ficheIndex: Int?,
    val rankInQueue: Int? = null,
    val promotedFromQueue: Boolean = false,
    val posterUrl: String = "",
    val backdropUrl: String = "",
)

data class MesEcransQueue(
    val plaisir: String,
    val items: List<MesEcransFilm>,
)

data class MesEcransEnvie(
    val envie: String,
    val items: List<MesEcransFilm>,
)

data class MesEcransDirector(
    val nom: String,
    val moy: Double,
    val vus: Int,
    val dispo: Int,
    val manquants: List<MesEcransFilm>,
)

data class MesEcransReview(
    val date: String,
    val title: String,
    val year: Int?,
    val jellyfinId: String?,
    val verdict: String,
    val rating: Int?,
)

data class MesEcransData(
    val maj: String,
    val genere: String,
    val totalJellyfin: Int,
    val totalVus: Int,
    val totalNotes: Int,
    val totalEnvies: Int,
    val fiches: List<MesEcransFiche>,
    val enCours: List<MesEcransFilm>,
    val files: List<MesEcransQueue>,
    val envies: List<MesEcransEnvie>,
    val reprendre: List<MesEcransFilm>,
    val nouveautesDate: String,
    val nouveautes: List<MesEcransFilm>,
    val cineastes: List<MesEcransDirector>,
    val decouvertes: List<MesEcransFilm>,
)
