package fr.selectiontv.androidtv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import fr.selectiontv.androidtv.data.JellyfinClient
import fr.selectiontv.androidtv.data.MesEcransClient
import fr.selectiontv.androidtv.data.PrefsStore
import fr.selectiontv.androidtv.data.SelectionTvRepository
import fr.selectiontv.androidtv.model.TvWork
import fr.selectiontv.androidtv.ui.SelectionTvApp
import java.net.URLEncoder

class MainActivity : ComponentActivity() {
    private lateinit var prefs: PrefsStore
    private val repository = SelectionTvRepository()
    private val jellyfinClient = JellyfinClient()
    private val mesEcransClient = MesEcransClient()
    private val resumeTick = mutableIntStateOf(0)
    private var hasPausedOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PrefsStore(this)

        // Configure Coil with balanced disk & memory cache for Fire TV devices with modest RAM.
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("posters_cache"))
                        .maxSizeBytes(48L * 1024L * 1024L)
                        .build()
                }
                .crossfade(false)
                .build(),
        )

        setContent {
            SelectionTvApp(
                repository = repository,
                jellyfinClient = jellyfinClient,
                mesEcransClient = mesEcransClient,
                prefs = prefs,
                resumeTick = resumeTick.intValue,
                onOpenInJellyfin = ::openInOfficialJellyfin,
                onOpenTrailer = { work -> openTrailerByTitle(work.title, work.year) },
                onOpenTrailerByTitle = ::openTrailerByTitle,
            )
        }
    }

    override fun onPause() {
        super.onPause()
        hasPausedOnce = true
    }

    override fun onResume() {
        super.onResume()
        if (hasPausedOnce) {
            resumeTick.intValue++
        }
    }

    private fun openInOfficialJellyfin(itemId: String, serverUrl: String) {
        val packages = listOf(
            "org.jellyfin.androidtv",
            "org.jellyfin.androidtv.selectiontv",
            "org.jellyfin.androidtv.debug",
        )
        for (pkg in packages) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setClassName(pkg, "org.jellyfin.androidtv.ui.startup.StartupActivity")
                putExtra("ItemId", itemId)
                putExtra("HideSplash", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { startActivity(intent) }.isSuccess) return
        }

        // Fallback if Jellyfin Android TV is not installed on this device
        if (serverUrl.isNotBlank()) {
            val webUrl = "${serverUrl.trimEnd('/')}/web/#/details?id=${URLEncoder.encode(itemId, "UTF-8")}"
            if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))) }.isSuccess) return
        }
        Toast.makeText(this, "Installez l’application officielle Jellyfin pour ouvrir la fiche.", Toast.LENGTH_LONG).show()
    }

    private fun openTrailerByTitle(title: String, year: Int?) {
        val q = URLEncoder.encode("$title ${year ?: ""} bande annonce trailer".trim(), "UTF-8")
        val uri = Uri.parse("https://www.youtube.com/results?search_query=$q")
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.onFailure {
            Toast.makeText(this, "Aucune application vidéo/YouTube trouvée pour la bande-annonce.", Toast.LENGTH_SHORT).show()
        }
    }
}
