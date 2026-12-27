package fr.selectiontv.androidtv.data

import android.content.Context
import fr.selectiontv.androidtv.model.AppUniverse
import fr.selectiontv.androidtv.model.JellyfinConfig
import fr.selectiontv.androidtv.model.TextNorm
import fr.selectiontv.androidtv.model.WatchlistEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class PrefsStore(context: Context) {
    val cacheDir: File = context.cacheDir
    private val prefs = context.getSharedPreferences("selection_tv_prefs", Context.MODE_PRIVATE)

    fun loadLastUniverse(): AppUniverse {
        val raw = prefs.getString("last_universe", AppUniverse.SELECTION_TV.id)
        return AppUniverse.entries.firstOrNull { it.id == raw } ?: AppUniverse.SELECTION_TV
    }

    fun saveLastUniverse(universe: AppUniverse) {
        prefs.edit().putString("last_universe", universe.id).apply()
    }

    fun loadJellyfinConfig(): JellyfinConfig = JellyfinConfig(
        serverUrl = prefs.getString("jf_server_url", "") ?: "",
        accessToken = prefs.getString("jf_access_token", "") ?: "",
        userId = prefs.getString("jf_user_id", "") ?: "",
        username = prefs.getString("jf_username", "") ?: "",
        serverId = prefs.getString("jf_server_id", "") ?: "",
    )

    fun saveJellyfinConfig(cfg: JellyfinConfig) {
        prefs.edit()
            .putString("jf_server_url", cfg.serverUrl.trim().trimEnd('/'))
            .putString("jf_access_token", cfg.accessToken)
            .putString("jf_user_id", cfg.userId)
            .putString("jf_username", cfg.username)
            .putString("jf_server_id", cfg.serverId)
            .apply()
    }

    fun clearJellyfinSession() {
        val currentUrl = prefs.getString("jf_server_url", "") ?: ""
        saveJellyfinConfig(JellyfinConfig(serverUrl = currentUrl))
    }

    fun loadLocalWatchlist(): Map<String, WatchlistEntry> {
        val raw = prefs.getString("local_watchlist", null) ?: return emptyMap()
        val out = linkedMapOf<String, WatchlistEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val key = TextNorm.norm(o.optString("key").ifBlank { title })
                if (key.isBlank()) continue
                out[key] = WatchlistEntry(
                    key = key,
                    title = title.ifBlank { key },
                    year = o.optString("year"),
                    imdbId = o.optString("imdbId"),
                    context = o.optString("context", "Sélection TV"),
                    badge = o.optString("badge"),
                    url = o.optString("url"),
                )
            }
        }
        return out
    }

    fun saveLocalWatchlist(map: Map<String, WatchlistEntry>) {
        val arr = JSONArray()
        for (entry in map.values) {
            arr.put(JSONObject().apply {
                put("key", entry.key)
                put("title", entry.title)
                put("year", entry.year)
                put("imdbId", entry.imdbId)
                put("context", entry.context)
                put("badge", entry.badge)
                put("url", entry.url)
            })
        }
        prefs.edit().putString("local_watchlist", arr.toString()).apply()
    }
}
