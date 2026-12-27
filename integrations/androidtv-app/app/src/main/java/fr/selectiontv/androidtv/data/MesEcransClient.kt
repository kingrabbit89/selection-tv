package fr.selectiontv.androidtv.data

import fr.selectiontv.androidtv.model.JellyfinConfig
import fr.selectiontv.androidtv.model.MesEcransData
import fr.selectiontv.androidtv.model.MesEcransDirector
import fr.selectiontv.androidtv.model.MesEcransEnvie
import fr.selectiontv.androidtv.model.MesEcransFiche
import fr.selectiontv.androidtv.model.MesEcransFilm
import fr.selectiontv.androidtv.model.MesEcransQueue
import fr.selectiontv.androidtv.model.MesEcransReview
import fr.selectiontv.androidtv.model.TextNorm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class MesEcransClient {
    companion object {
        private const val CLIENT_AUTH =
            "MediaBrowser Client=\"SelectionTV\", Device=\"AndroidTV\", DeviceId=\"selection-tv-native-1\", Version=\"1.1.0\""
        private const val CACHE_FILE_NAME = "mes_ecrans_v1.json.gz"
    }

    suspend fun loadCache(cacheDir: File, cfg: JellyfinConfig): MesEcransData? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(cacheDir, CACHE_FILE_NAME)
            if (!file.exists() || file.length() <= 0L) return@runCatching null
            val raw = GZIPInputStream(FileInputStream(file)).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val wrap = JSONObject(raw)
            val expectedBase = normalizeServerUrl(cfg.serverUrl)
            if (wrap.optString("base") != expectedBase || wrap.optString("userId") != cfg.userId) {
                return@runCatching null
            }
            val payload = wrap.optJSONObject("data") ?: return@runCatching null
            parsePayload(expectedBase, payload)
        }.getOrNull()
    }

    suspend fun fetchAndCache(cacheDir: File, cfg: JellyfinConfig): MesEcransData? = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val raw = request("GET", "$base/SelectionTv/MesEcrans", cfg.accessToken, null, readTimeoutMs = 15_000)
            if (raw.isBlank()) return@runCatching null
            val payload = JSONObject(raw)
            val parsed = parsePayload(base, payload)
            saveCache(cacheDir, base, cfg.userId, payload)
            parsed
        }.getOrNull()
    }

    suspend fun fetchReviews(cfg: JellyfinConfig): Map<String, MesEcransReview> = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val raw = request("GET", "$base/SelectionTv/MesEcrans/Avis", cfg.accessToken, null, readTimeoutMs = 10_000)
            if (raw.isBlank()) return@runCatching emptyMap()
            parseReviews(JSONObject(raw))
        }.getOrElse { emptyMap() }
    }

    suspend fun submitReview(
        cfg: JellyfinConfig,
        film: MesEcransFilm,
        verdict: String,
        rating: Int?,
        comment: String = "",
    ): Map<String, MesEcransReview>? = withContext(Dispatchers.IO) {
        runCatching {
            val base = normalizeServerUrl(cfg.serverUrl)
            val body = JSONObject().apply {
                put("title", film.titre)
                if (film.annee != null) put("year", film.annee)
                if (film.jfId.isNotBlank()) put("jellyfinId", film.jfId)
                put("verdict", verdict)
                if (rating != null) put("rating", rating)
                if (comment.isNotBlank()) put("comment", comment)
            }.toString()
            val raw = request("POST", "$base/SelectionTv/MesEcrans/Avis", cfg.accessToken, body, readTimeoutMs = 10_000)
            if (raw.isBlank()) return@runCatching null
            parseReviews(JSONObject(raw))
        }.getOrNull()
    }

    fun clearCache(cacheDir: File) {
        runCatching { File(cacheDir, CACHE_FILE_NAME).delete() }
    }

    private fun saveCache(cacheDir: File, base: String, userId: String, payload: JSONObject) {
        runCatching {
            if (!cacheDir.exists()) cacheDir.mkdirs()
            val tmp = File(cacheDir, "$CACHE_FILE_NAME.tmp")
            val dest = File(cacheDir, CACHE_FILE_NAME)
            val wrap = JSONObject().apply {
                put("base", base)
                put("userId", userId)
                put("data", payload)
            }
            GZIPOutputStream(FileOutputStream(tmp)).bufferedWriter(Charsets.UTF_8).use { it.write(wrap.toString()) }
            if (dest.exists()) dest.delete()
            tmp.renameTo(dest)
        }
    }

    private fun parseReviews(obj: JSONObject): Map<String, MesEcransReview> {
        val arr = obj.optJSONArray("Items") ?: obj.optJSONArray("items") ?: return emptyMap()
        val out = linkedMapOf<String, MesEcransReview>()
        for (i in 0 until arr.length()) {
            val it = arr.optJSONObject(i) ?: continue
            val title = it.optString("Title", it.optString("title")).trim()
            if (title.isBlank()) continue
            val jfId = it.optString("JellyfinId", it.optString("jellyfinId")).trim().ifBlank { null }
            val rev = MesEcransReview(
                date = it.optString("Date", it.optString("date")),
                title = title,
                year = it.optInt("Year", it.optInt("year", 0)).takeIf { y -> y > 1880 },
                jellyfinId = jfId,
                verdict = it.optString("Verdict", it.optString("verdict")),
                rating = it.optInt("Rating", it.optInt("rating", 0)).takeIf { r -> r in 1..10 },
            )
            val key = jfId ?: TextNorm.norm(title)
            out[key] = rev
            out[TextNorm.norm(title)] = rev
        }
        return out
    }

    private fun parsePayload(base: String, root: JSONObject): MesEcransData {
        val fichesArr = root.optJSONArray("fiches") ?: JSONArray()
        val fiches = ArrayList<MesEcransFiche>(fichesArr.length())
        for (i in 0 until fichesArr.length()) {
            val f = fichesArr.optJSONObject(i) ?: continue
            fiches += MesEcransFiche(
                titre = f.optString("titre"),
                pourquoi = f.optString("pourquoi"),
                histoire = f.optString("histoire"),
                avant = f.optString("avant"),
                garde = f.optString("garde"),
                brut = f.optString("brut"),
            )
        }

        fun parseFilm(o: JSONObject?, prefix: String, idx: Int, defaultPlaisir: String = "", rank: Int? = null): MesEcransFilm? {
            if (o == null) return null
            val titre = o.optString("titre").trim()
            if (titre.isBlank()) return null
            val jfId = o.optString("jf").trim()
            val annee = o.optInt("annee", 0).takeIf { it > 1880 }
            val sc = o.optJSONObject("sc")
            val scMoy = if (sc != null && !sc.isNull("moy")) sc.optDouble("moy", Double.NaN).takeIf { !it.isNaN() && it > 0.0 } else null
            val ficheIdx = if (!o.isNull("fiche")) o.optInt("fiche", -1).takeIf { it in fiches.indices } else null
            val whyRaw = when (val p = o.opt("pourquoi")) {
                is String -> p
                is JSONArray -> (0 until p.length()).mapNotNull { k -> p.optString(k).takeIf { it.isNotBlank() } }.joinToString(" · ")
                else -> ""
            }.ifBlank { o.optString("texte") }

            val cleanBase = base.trimEnd('/')
            val poster = if (jfId.isNotBlank()) "$cleanBase/Items/$jfId/Images/Primary?maxWidth=420&quality=82" else ""
            val backdrop = if (jfId.isNotBlank()) "$cleanBase/Items/$jfId/Images/Backdrop?maxWidth=1280&quality=78" else ""

            return MesEcransFilm(
                key = "$prefix:$idx:${jfId.ifBlank { TextNorm.norm(titre) }}",
                titre = titre,
                annee = annee,
                jfId = jfId,
                dureeMin = o.optInt("duree", 0),
                reals = stringList(o.optJSONArray("reals")),
                acteurs = stringList(o.optJSONArray("acteurs")),
                genres = stringList(o.optJSONArray("genres")),
                pays = stringList(o.optJSONArray("pays")),
                resume = o.optString("resume"),
                plaisir = o.optString("plaisir", defaultPlaisir),
                pourquoiCourt = whyRaw,
                scMoy = scMoy,
                envie = o.optBoolean("envie", false),
                commence = o.optBoolean("commence", false),
                vuPlan = o.optBoolean("vu", false),
                ficheIndex = ficheIdx,
                rankInQueue = rank,
                posterUrl = poster,
                backdropUrl = backdrop,
            )
        }

        val enCours = parseFilmList(root.optJSONArray("enCours"), "encours", ::parseFilm)

        val files = mutableListOf<MesEcransQueue>()
        val filesArr = root.optJSONArray("files") ?: JSONArray()
        for (i in 0 until filesArr.length()) {
            val fl = filesArr.optJSONObject(i) ?: continue
            val plaisir = fl.optString("plaisir").trim()
            val itemsArr = fl.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<MesEcransFilm>()
            for (k in 0 until itemsArr.length()) {
                parseFilm(itemsArr.optJSONObject(k), "file$i", k, plaisir, rank = k + 1)?.let { list += it }
            }
            if (plaisir.isNotBlank() && list.isNotEmpty()) files += MesEcransQueue(plaisir, list)
        }

        val envies = mutableListOf<MesEcransEnvie>()
        val enviesArr = root.optJSONArray("envies") ?: JSONArray()
        for (i in 0 until enviesArr.length()) {
            val ev = enviesArr.optJSONObject(i) ?: continue
            val label = ev.optString("envie").trim()
            val itemsArr = ev.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<MesEcransFilm>()
            for (k in 0 until itemsArr.length()) {
                parseFilm(itemsArr.optJSONObject(k), "envie$i", k, label)?.let { list += it }
            }
            if (label.isNotBlank() && list.isNotEmpty()) envies += MesEcransEnvie(label, list)
        }

        val reprendre = parseFilmList(root.optJSONArray("reprendre"), "rep", ::parseFilm)
        val nouvObj = root.optJSONObject("nouveautes")
        val nouveautesDate = nouvObj?.optString("date").orEmpty()
        val nouveautes = parseFilmList(nouvObj?.optJSONArray("items"), "nouv", ::parseFilm)

        val cineastes = mutableListOf<MesEcransDirector>()
        val cinArr = root.optJSONArray("cineastes") ?: JSONArray()
        for (i in 0 until cinArr.length()) {
            val c = cinArr.optJSONObject(i) ?: continue
            val nom = c.optString("nom").trim()
            if (nom.isBlank()) continue
            val manqArr = c.optJSONArray("manquants") ?: JSONArray()
            val manq = mutableListOf<MesEcransFilm>()
            for (k in 0 until manqArr.length()) {
                parseFilm(manqArr.optJSONObject(k), "dir$i", k, nom)?.let { manq += it }
            }
            if (manq.isNotEmpty()) {
                cineastes += MesEcransDirector(
                    nom = nom,
                    moy = c.optDouble("moy", 0.0),
                    vus = c.optInt("vus", 0),
                    dispo = c.optInt("dispo", manq.size),
                    manquants = manq,
                )
            }
        }

        val decouvertes = parseFilmList(root.optJSONArray("decouvertes"), "dec", ::parseFilm)
        val stats = root.optJSONObject("stats")

        return MesEcransData(
            maj = root.optString("maj"),
            genere = root.optString("genere"),
            totalJellyfin = stats?.optInt("jellyfin", 0) ?: 0,
            totalVus = stats?.optInt("vus", 0) ?: 0,
            totalNotes = stats?.optInt("notes", 0) ?: 0,
            totalEnvies = stats?.optInt("envies", 0) ?: 0,
            fiches = fiches,
            enCours = enCours,
            files = files,
            envies = envies,
            reprendre = reprendre,
            nouveautesDate = nouveautesDate,
            nouveautes = nouveautes,
            cineastes = cineastes,
            decouvertes = decouvertes,
        )
    }

    private fun parseFilmList(
        arr: JSONArray?,
        prefix: String,
        parser: (JSONObject?, String, Int, String, Int?) -> MesEcransFilm?,
    ): List<MesEcransFilm> {
        if (arr == null) return emptyList()
        val list = ArrayList<MesEcransFilm>(arr.length())
        for (i in 0 until arr.length()) {
            parser(arr.optJSONObject(i), prefix, i, "", null)?.let { list += it }
        }
        return list
    }

    private fun stringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotBlank()) out += s
        }
        return out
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
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        } finally {
            conn.disconnect()
        }
    }
}
