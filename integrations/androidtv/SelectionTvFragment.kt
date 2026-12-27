package org.jellyfin.androidtv.ui.selectiontv

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaType
import org.json.JSONArray
import org.json.JSONObject
import org.koin.android.ext.android.inject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class SelectionTvFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sessionRepository by inject<SessionRepository>()
	private val navigationRepository by inject<NavigationRepository>()
	private val playbackLauncher by inject<PlaybackLauncher>()
	private val indexMutex = Mutex()
	private val yearBuckets = ConcurrentHashMap<String, List<BaseItemDto>>()
	private val yearLocks = ConcurrentHashMap<String, Mutex>()

	private var webView: WebView? = null
	private var refreshOnResume = false
	@Volatile private var boundAccount: String? = null
	private var preparationJob: Job? = null
	@Volatile private var preparationError = false
	@Volatile private var preparationCount = 0
	@Volatile private var jsBackTrapActive = false

	private fun currentAccount(): String? = sessionRepository.currentSession.value?.let {
		"${it.serverId}:${it.userId}"
	}
	private fun accountIsCurrent(): Boolean = boundAccount != null && boundAccount == currentAccount()

	@Volatile
	private var libraryIndex: List<BaseItemDto>? = null

	@Volatile
	private var libraryLookupIndex: LibraryLookupIndex? = null

	private data class LookupRequest(
		val key: String,
		val title: String,
		val year: Int?,
		val imdbId: String?,
		val tmdbId: String?,
		val aliases: List<String> = emptyList(),
		val needPlayed: Boolean = false,
		val account: String? = null,
	)

	private data class LibraryLookupIndex(
		val items: List<BaseItemDto>,
		val byImdb: Map<String, BaseItemDto>,
		val byTmdb: Map<String, BaseItemDto>,
		val byName: Map<String, List<BaseItemDto>>,
	)

	private fun qualityOf(item: BaseItemDto): String {
		val streamWidth = item.mediaSources
			?.firstOrNull()
			?.mediaStreams
			?.firstOrNull { it.width != null && it.width!! > 0 }
			?.width
			?: item.width
			?: 0
		return when {
			streamWidth >= 3800 -> "4K"
			streamWidth >= 1900 -> "1080p"
			streamWidth >= 1200 -> "720p"
			else -> ""
		}
	}

	private fun backdropUrlOf(item: BaseItemDto): String {
		val base = api.baseUrl?.trimEnd('/') ?: return ""
		if (item.backdropImageTags.isNullOrEmpty()) return ""
		return "$base/Items/${item.id}/Images/Backdrop?maxWidth=1280&quality=80"
	}

	private fun putRichItemFields(target: JSONObject, item: BaseItemDto) {
		target.put("itemId", item.id.toString())
		target.put("name", item.name ?: "")
		target.put("played", item.userData?.played ?: JSONObject.NULL)
		val quality = qualityOf(item)
		if (quality.isNotEmpty()) target.put("quality", quality)
		val runTicks = item.runTimeTicks ?: 0L
		if (runTicks > 0L) target.put("runTimeMinutes", (runTicks / 600_000_000L).toInt())
		val posTicks = item.userData?.playbackPositionTicks ?: 0L
		if (posTicks > 0L) target.put("playbackPositionMinutes", (posTicks / 600_000_000L).toInt())
		val backdrop = backdropUrlOf(item)
		if (backdrop.isNotEmpty()) target.put("backdropUrl", backdrop)
	}

	private inner class SelectionTvJavascriptBridge {
		@JavascriptInterface
		fun protocolVersion(): Int = BRIDGE_PROTOCOL_VERSION

		@JavascriptInterface
		fun isLibraryReady(): Boolean = accountIsCurrent() && libraryIndex != null

		@JavascriptInterface
		fun libraryStatus(): String = JSONObject().apply {
			put("state", if (!accountIsCurrent() || preparationError) "error" else if (libraryIndex != null) "ready" else "loading")
			put("count", preparationCount)
		}.toString()

		@JavascriptInterface
		fun supportsLiveQuick(): Boolean = true

		@JavascriptInterface
		fun setBackTrap(active: Boolean) {
			jsBackTrapActive = active
		}

		@JavascriptInterface
		fun lookupQuick(payload: String) {
			if (!accountIsCurrent()) return
			val request = parseLookup(payload) ?: return
			lifecycleScope.launch {
				val item = try {
					withTimeout(QUICK_LOOKUP_TIMEOUT_MS) {
						withContext(Dispatchers.IO) {
							val index = libraryLookupIndex
							val matched = if (index != null) {
								exactLookupMatch(index, request) ?: conservativeLookupMatch(index, request)
							} else {
								fallbackSearch(request)
							}
							if (matched != null) {
								if (request.needPlayed) requireLivePlayed(matched)
								else liveItemById(matched.id) ?: matched
							} else {
								null
							}
						}
					}
				} catch (timeout: TimeoutCancellationException) {
					deliverResult(JSONObject().apply {
						put("key", request.key)
						put("error", "Vérification Jellyfin expirée.")
						put("errorType", "Timeout")
						put("quick", true)
					}.toString())
					return@launch
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (error: Exception) {
					deliverResult(JSONObject().apply {
						put("key", request.key)
						put("error", "Vérification Jellyfin impossible.")
						put("errorType", error.javaClass.simpleName)
						put("quick", true)
					}.toString())
					return@launch
				}

				deliverResult(JSONObject().apply {
					put("key", request.key)
					put("found", item != null)
					put("quick", true)
					put("libraryCount", libraryIndex?.size ?: 0)
					if (item != null) putRichItemFields(this, item)
				}.toString())
			}
		}

		@JavascriptInterface
		fun lookup(payload: String) {
			if (!accountIsCurrent()) return
			val request = parseLookup(payload) ?: return
			lifecycleScope.launch {
				val item = try {
					withTimeout(LOOKUP_TIMEOUT_MS) {
						withContext(Dispatchers.IO) {
							val matched = findLibraryItem(request)
							if (matched != null) {
								if (request.needPlayed) requireLivePlayed(matched)
								else liveItemById(matched.id) ?: matched
							} else {
								null
							}
						}
					}
				} catch (timeout: TimeoutCancellationException) {
					deliverResult(JSONObject().apply {
						put("key", request.key)
						put("error", "La recherche Jellyfin a expiré. Réessayez.")
						put("errorType", "Timeout")
					}.toString())
					return@launch
				} catch (cancelled: CancellationException) {
					throw cancelled
				} catch (error: Exception) {
					deliverResult(JSONObject().apply {
						put("key", request.key)
						put("error", "Recherche Jellyfin impossible. Vérifiez la connexion au serveur, puis réessayez.")
						put("errorType", error.javaClass.simpleName)
					}.toString())
					return@launch
				}
				val result = JSONObject().apply {
					put("key", request.key)
					put("found", item != null)
					put("libraryCount", libraryIndex?.size ?: 0)
					if (item != null) putRichItemFields(this, item)
				}
				deliverResult(result.toString())
			}
		}

		@JavascriptInterface
		fun lookupAndOpen(payload: String) {
			if (!accountIsCurrent()) return
			val request = parseLookup(payload) ?: return
			launchOpenLookup(request)
		}

		@JavascriptInterface
		fun openItem(itemId: String) {
			if (!accountIsCurrent()) return
			val id = runCatching { UUID.fromString(itemId) }.getOrNull() ?: return
			val account = currentAccount()
			activity?.runOnUiThread {
				if (account != currentAccount()) return@runOnUiThread
				navigationRepository.navigate(Destinations.itemDetails(id))
			}
		}

		@JavascriptInterface
		fun playItem(itemId: String, resume: Boolean) {
			if (!accountIsCurrent()) return
			val id = runCatching { UUID.fromString(itemId) }.getOrNull() ?: return
			val account = currentAccount()
			lifecycleScope.launch {
				val item = withContext(Dispatchers.IO) { liveItemById(id) } ?: return@launch
				if (account != currentAccount()) return@launch
				val positionMs = if (resume) {
					((item.userData?.playbackPositionTicks ?: 0L) / 10_000L).toInt().takeIf { it > 0 }
				} else {
					0
				}
				activity?.runOnUiThread {
					if (!isAdded || account != currentAccount()) return@runOnUiThread
					runCatching {
						playbackLauncher.launch(requireContext(), listOf(item), positionMs)
					}.onFailure {
						navigationRepository.navigate(Destinations.itemDetails(id))
					}
				}
			}
		}

		@JavascriptInterface
		fun setPlayed(itemId: String, played: Boolean) {
			if (!accountIsCurrent()) return
			val id = runCatching { UUID.fromString(itemId) }.getOrNull() ?: return
			lifecycleScope.launch(Dispatchers.IO) {
				runCatching {
					if (played) api.playStateApi.markPlayedItem(itemId = id)
					else api.playStateApi.markUnplayedItem(itemId = id)
				}
			}
		}

		@JavascriptInterface
		fun loadPrivateUploads(hours: Int) {
			if (!accountIsCurrent()) return
			val safeHours = hours.coerceIn(1, 168)
			lifecycleScope.launch(Dispatchers.IO) {
				val raw = jellyfinServerRequest("GET", "SelectionTv/Uploads?hours=$safeHours", null) ?: return@launch
				val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
				val sourceItems = parsed.optJSONArray("Items") ?: parsed.optJSONArray("items") ?: JSONArray()
				val enrichedArray = JSONArray()
				val index = libraryLookupIndex
				for (i in 0 until sourceItems.length()) {
					val src = sourceItems.optJSONObject(i) ?: continue
					val titleGuess = src.optString("TitleGuess", src.optString("titleGuess", src.optString("TopicTitle", ""))).trim()
					val topicTitle = src.optString("TopicTitle", src.optString("topicTitle", "")).trim()
					val year = src.optInt("Year", src.optInt("year", 0)).takeIf { it > 1900 }
					val directorGuess = src.optString("DirectorGuess", src.optString("directorGuess", "")).trim()
					val out = JSONObject().apply {
						put("topicTitle", topicTitle)
						put("topicUrl", src.optString("TopicUrl", src.optString("topicUrl", "")))
						put("title", titleGuess.ifEmpty { topicTitle })
						put("titleGuess", titleGuess)
						if (year != null) put("year", year)
						if (directorGuess.isNotEmpty()) put("director", directorGuess)
						put("quality", extractQualityFromTopic(topicTitle))
					}
					if (index != null && titleGuess.isNotEmpty()) {
						val req = LookupRequest(
							key = "upload:$i",
							title = titleGuess,
							year = year,
							imdbId = null,
							tmdbId = null,
						)
						val matched = exactLookupMatch(index, req) ?: conservativeLookupMatch(index, req)
						if (matched != null) {
							val live = liveItemById(matched.id) ?: matched
							out.put("jellyfinItemId", live.id.toString())
							out.put("title", live.name ?: titleGuess)
							out.put("played", live.userData?.played ?: JSONObject.NULL)
							val q = qualityOf(live)
							if (q.isNotEmpty()) out.put("quality", q)
						}
					}
					if (i < 16 && titleGuess.isNotEmpty()) {
						val enrichReq = JSONObject().apply {
							put("title", out.optString("title"))
							if (year != null) put("year", year)
							if (directorGuess.isNotEmpty()) put("director", directorGuess)
							put("topicTitle", topicTitle)
						}
						val extraRaw = jellyfinServerRequest("POST", "SelectionTv/Enrich", enrichReq.toString())
						val extra = extraRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
						if (extra != null) {
							val img = extra.optString("ImageUrl", extra.optString("imageUrl", ""))
							if (img.startsWith("https://")) out.put("image", img)
							val ratings = JSONObject()
							val imdbR = extra.optString("ImdbRating", extra.optString("imdbRating", ""))
							val scR = extra.optString("SensCritiqueRating", extra.optString("sensCritiqueRating", ""))
							if (imdbR.isNotEmpty()) ratings.put("imdb", imdbR)
							if (scR.isNotEmpty()) ratings.put("senscritique", scR)
							if (ratings.length() > 0) out.put("ratings", ratings)
						}
					}
					enrichedArray.put(out)
				}
				val envelope = JSONObject().apply {
					put("items", enrichedArray)
					put("windowHours", safeHours)
				}
				deliverJsCallback("SelectionTvAndroidPrivateUploads", envelope.toString())
			}
		}

		@JavascriptInterface
		fun loadWatchlist() {
			if (!accountIsCurrent()) return
			lifecycleScope.launch(Dispatchers.IO) {
				val raw = jellyfinServerRequest("GET", "SelectionTv/Watchlist", null) ?: return@launch
				val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
				val items = parsed.optJSONArray("Items") ?: parsed.optJSONArray("items") ?: JSONArray()
				deliverJsCallback("SelectionTvAndroidWatchlist", JSONObject().put("items", items).toString())
			}
		}

		@JavascriptInterface
		fun toggleWatchlist(payload: String) {
			if (!accountIsCurrent()) return
			val parsed = runCatching { JSONObject(payload) }.getOrNull() ?: return
			val action = parsed.optString("action", "add")
			val item = parsed.optJSONObject("item") ?: return
			lifecycleScope.launch(Dispatchers.IO) {
				if (action == "remove") {
					val key = URLEncoder.encode(item.optString("key", ""), "UTF-8")
					jellyfinServerRequest("DELETE", "SelectionTv/Watchlist?key=$key", null)
				} else {
					jellyfinServerRequest("POST", "SelectionTv/Watchlist", item.toString())
				}
			}
		}

		@JavascriptInterface
		fun loadPersonalSignals() {
			if (!accountIsCurrent()) return
			lifecycleScope.launch(Dispatchers.IO) {
				val raw = jellyfinServerRequest("GET", "SelectionTv/PersonalSignals", null) ?: return@launch
				val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return@launch
				val normalized = JSONObject().apply {
					put("wishes", parsed.optJSONArray("Wishes") ?: parsed.optJSONArray("wishes") ?: JSONArray())
					put("favoriteDirectors", parsed.optJSONArray("FavoriteDirectors") ?: parsed.optJSONArray("favoriteDirectors") ?: JSONArray())
					put("rated", parsed.optJSONArray("Rated") ?: parsed.optJSONArray("rated") ?: JSONArray())
				}
				deliverJsCallback("SelectionTvAndroidPersonalSignals", normalized.toString())
			}
		}

		@JavascriptInterface
		fun openTrailer(url: String) {
			val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
			val host = uri.host?.lowercase().orEmpty()
			if (uri.scheme != "https" || (host != "www.youtube.com" && host != "youtube.com" && host != "youtu.be")) return
			activity?.runOnUiThread {
				runCatching {
					startActivity(Intent(Intent.ACTION_VIEW, uri))
				}
			}
		}

		@JavascriptInterface
		fun checkAppUpdate() {
			lifecycleScope.launch(Dispatchers.IO) {
				runCatching {
					val conn = (URL(UPDATE_RELEASE_API).openConnection() as HttpURLConnection).apply {
						requestMethod = "GET"
						connectTimeout = 6000
						readTimeout = 6000
						setRequestProperty("Accept", "application/vnd.github+json")
						setRequestProperty("User-Agent", "Jellyfin-Selection-TV-AndroidTV")
					}
					try {
						if (conn.responseCode != 200) return@runCatching
						val body = conn.inputStream.bufferedReader().use { it.readText() }
						val release = JSONObject(body)
						val publishedAt = release.optString("published_at", "")
						if (publishedAt.isBlank()) return@runCatching
						val releaseMillis = Instant.parse(publishedAt).toEpochMilli()
						val installedMillis = context?.packageManager
							?.getPackageInfo(requireContext().packageName, 0)
							?.lastUpdateTime
							?: 0L
						val available = installedMillis > 0L && releaseMillis > installedMillis + 15 * 60 * 1000L
						deliverJsCallback(
							"SelectionTvAndroidUpdateInfo",
							JSONObject().apply {
								put("available", available)
								put("publishedAt", publishedAt)
								put("url", UPDATE_DOWNLOAD_PAGE)
							}.toString()
						)
					} finally {
						conn.disconnect()
					}
				}
			}
		}

		@JavascriptInterface
		fun openUpdatePage() {
			activity?.runOnUiThread {
				runCatching {
					startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UPDATE_DOWNLOAD_PAGE)))
				}
			}
		}
	}

	private fun jellyfinServerRequest(method: String, relativePath: String, jsonBody: String?): String? {
		val base = api.baseUrl?.trimEnd('/') ?: return null
		val token = api.accessToken ?: return null
		return runCatching {
			val url = URL("$base/${relativePath.trimStart('/')}")
			val conn = (url.openConnection() as HttpURLConnection).apply {
				requestMethod = method
				connectTimeout = 8000
				readTimeout = 20000
				setRequestProperty("Accept", "application/json")
				setRequestProperty("Authorization", "MediaBrowser Token=\"$token\"")
				if (jsonBody != null) {
					doOutput = true
					setRequestProperty("Content-Type", "application/json; charset=utf-8")
				}
			}
			try {
				if (jsonBody != null) {
					OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
				}
				if (conn.responseCode !in 200..299) return@runCatching null
				conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
			} finally {
				conn.disconnect()
			}
		}.getOrNull()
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

	@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	) = content {
		Column(
			modifier = Modifier.fillMaxSize(),
		) {
			MainToolbar(MainToolbarActiveButton.SelectionTv)

			AndroidView(
				modifier = Modifier.fillMaxSize(),
				factory = { context ->
					if (webView != null && !accountIsCurrent()) resetAccount()
					webView?.also { retained ->
						(retained.parent as? ViewGroup)?.removeView(retained)
					} ?: WebView(context).also { view ->
						boundAccount = currentAccount()
						webView = view
						view.isFocusable = true
						view.isFocusableInTouchMode = true
						view.settings.javaScriptEnabled = true
						view.settings.domStorageEnabled = true
						view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
						view.settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
						view.settings.mediaPlaybackRequiresUserGesture = true
						view.settings.useWideViewPort = true
						view.settings.loadWithOverviewMode = true
						view.settings.setSupportMultipleWindows(false)
						view.addJavascriptInterface(SelectionTvJavascriptBridge(), JS_BRIDGE_NAME)
						view.webViewClient = object : WebViewClient() {
							override fun shouldOverrideUrlLoading(
								view: WebView?,
								request: WebResourceRequest?,
							): Boolean {
								val uri = request?.url ?: return true
								if (uri.scheme == SELECTION_TV_SCHEME && uri.host == "open") {
									handleOpenCommand(uri)
									return true
								}
								return !isAllowedSelectionTvUrl(uri)
							}
						}
						view.webChromeClient = WebChromeClient()
						view.setOnKeyListener { _, keyCode, event ->
							if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false

							if (keyCode == KeyEvent.KEYCODE_BACK && jsBackTrapActive) {
								view.evaluateJavascript(
									"window.SelectionTvTvRemote && window.SelectionTvTvRemote('back');",
									null,
								)
								return@setOnKeyListener true
							}

							val command = when (keyCode) {
								KeyEvent.KEYCODE_DPAD_UP -> "up"
								KeyEvent.KEYCODE_DPAD_DOWN -> "down"
								KeyEvent.KEYCODE_DPAD_LEFT -> "left"
								KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
								KeyEvent.KEYCODE_DPAD_CENTER,
								KeyEvent.KEYCODE_ENTER,
								KeyEvent.KEYCODE_NUMPAD_ENTER,
								KeyEvent.KEYCODE_BUTTON_A -> "activate"
								else -> null
							} ?: return@setOnKeyListener false

							if (event.repeatCount > 0) return@setOnKeyListener true

							view.evaluateJavascript(
								"window.SelectionTvTvRemote && window.SelectionTvTvRemote('$command');",
								null,
							)
							true
						}
						view.loadUrl(SELECTION_TV_URL)
						view.post {
							view.requestFocus()
						}

						startPreparation()
					}
				},
			)
		}
	}

	private fun handleOpenCommand(uri: Uri) {
		val request = LookupRequest(
			account = currentAccount(),
			key = uri.getQueryParameter("key").orEmpty(),
			title = uri.getQueryParameter("title").orEmpty(),
			year = uri.getQueryParameter("year")?.toIntOrNull(),
			imdbId = uri.getQueryParameter("imdbId")?.takeIf { it.isNotBlank() },
			tmdbId = uri.getQueryParameter("tmdbId")?.takeIf { it.isNotBlank() },
			aliases = uri.getQueryParameter("aliases")
				.orEmpty()
				.split("\n")
				.map { it.trim() }
				.filter { it.isNotBlank() },
		).takeIf { it.key.isNotBlank() && it.title.isNotBlank() } ?: return

		launchOpenLookup(request)
	}

	private fun launchOpenLookup(request: LookupRequest) {
		lifecycleScope.launch {
			val item = try {
				withTimeout(LOOKUP_TIMEOUT_MS) {
					withContext(Dispatchers.IO) { findLibraryItemForOpen(request) }
				}
			} catch (timeout: TimeoutCancellationException) {
				deliverOpenResult(
					JSONObject().apply {
						put("key", request.key)
						put("error", true)
						put("errorType", "Timeout")
					}.toString()
				)
				return@launch
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (error: Exception) {
				deliverOpenResult(
					JSONObject().apply {
						put("key", request.key)
						put("error", true)
						put("errorType", error.javaClass.simpleName)
					}.toString()
				)
				return@launch
			}

			if (request.account != currentAccount()) return@launch
			if (item != null) {
				deliverOpenResult(
					JSONObject().apply {
						put("key", request.key)
						put("found", true)
						putRichItemFields(this, item)
					}.toString()
				)
				navigationRepository.navigate(Destinations.itemDetails(item.id))
			} else {
				val diagnostic = "Aucune correspondance certaine dans Jellyfin."
				deliverOpenResult(
					JSONObject().apply {
						put("key", request.key)
						put("found", false)
						put("diagnostic", diagnostic)
					}.toString()
				)
			}
		}
	}

	private fun parseLookup(payload: String): LookupRequest? = runCatching {
		val json = JSONObject(payload)
		val title = json.optString("title").trim()
		val key = json.optString("key").trim()
		if (title.isEmpty() || key.isEmpty()) return null

		val aliases = buildList {
			val array = json.optJSONArray("aliases")
			if (array != null) {
				for (index in 0 until array.length()) {
					val value = array.optString(index).trim()
					if (value.isNotBlank()) add(value)
				}
			}
		}

		LookupRequest(
			account = currentAccount(),
			key = key,
			title = title,
			year = json.optString("year").toIntOrNull(),
			imdbId = json.optString("imdbId").takeIf { it.isNotBlank() },
			tmdbId = json.optString("tmdbId").takeIf { it.isNotBlank() },
			aliases = aliases,
			needPlayed = json.optBoolean("needPlayed", false),
		)
	}.getOrNull()

	private fun startPreparation() {
		if (preparationJob?.isActive == true || libraryIndex != null || !accountIsCurrent()) return
		val account = boundAccount
		preparationError = false
		preparationJob = lifecycleScope.launch(Dispatchers.IO) {
			try {
				val items = withTimeout(PREPARATION_TIMEOUT_MS) { ensureLibraryIndex() }
				if (account == boundAccount && accountIsCurrent()) deliverLibraryReady(items.size)
			} catch (timeout: TimeoutCancellationException) {
				if (account == boundAccount) preparationError = true
			} catch (cancelled: CancellationException) {
				throw cancelled
			} catch (error: Exception) {
				if (account == boundAccount) preparationError = true
			}
		}
	}

	private suspend fun ensureLibraryIndex(): List<BaseItemDto> {
		val account = boundAccount
		check(accountIsCurrent())
		libraryIndex?.let { return it }

		return indexMutex.withLock {
			libraryIndex?.let { return@withLock it }

			val all = mutableListOf<BaseItemDto>()
			val seen = mutableSetOf<UUID>()
			var startIndex = 0
			var expectedTotal = 0

			while (startIndex < MAX_LIBRARY_ITEMS) {
				val result = withTimeout(QUICK_LOOKUP_TIMEOUT_MS) { api.itemsApi.getItems(
					userId = sessionRepository.currentSession.value?.userId,
					recursive = true,
					mediaTypes = listOf(MediaType.VIDEO),
					fields = setOf(
						ItemFields.PROVIDER_IDS,
						ItemFields.ORIGINAL_TITLE,
					),
					startIndex = startIndex,
					limit = LIBRARY_PAGE_SIZE,
					enableImages = false,
					enableUserData = false,
					enableTotalRecordCount = true,
				).content }

				check(account == boundAccount && accountIsCurrent())
				val batch = result.items
				if (batch.isEmpty()) break

				var added = 0
				for (item in batch) {
					if (seen.add(item.id)) {
						all += item
						added++
					}
				}

				preparationCount = all.size
				startIndex += batch.size
				expectedTotal = result.totalRecordCount
				if (expectedTotal > 0 && startIndex >= expectedTotal) break
				if (added == 0) break
				if (expectedTotal <= 0 && batch.size < LIBRARY_PAGE_SIZE) break
			}

			check(account == boundAccount && accountIsCurrent())
			val frozen = all.toList()
			val lookup = buildLibraryLookupIndex(frozen)
			libraryLookupIndex = lookup
			libraryIndex = frozen
			frozen
		}
	}

	private fun buildLibraryLookupIndex(items: List<BaseItemDto>): LibraryLookupIndex {
		val byImdb = linkedMapOf<String, BaseItemDto>()
		val byTmdb = linkedMapOf<String, BaseItemDto>()
		val byName = linkedMapOf<String, MutableList<BaseItemDto>>()

		for (item in items) {
			providerId(item, "imdb")
				.lowercase()
				.takeIf { it.isNotBlank() }
				?.let { byImdb.putIfAbsent(it, item) }

			providerId(item, "tmdb")
				.takeIf { it.isNotBlank() }
				?.let { if (item.type == BaseItemKind.MOVIE) byTmdb.putIfAbsent(it, item) }

			itemNames(item)
				.asSequence()
				.map(::normalizeTitle)
				.filter { it.isNotBlank() }
				.distinct()
				.forEach { name -> byName.getOrPut(name) { mutableListOf() }.add(item) }
		}

		return LibraryLookupIndex(
			items = items,
			byImdb = byImdb.toMap(),
			byTmdb = byTmdb.toMap(),
			byName = byName.mapValues { (_, values) -> values.toList() },
		)
	}

	private suspend fun findLibraryItem(request: LookupRequest): BaseItemDto? {
		libraryLookupIndex?.let { index ->
			exactLookupMatch(index, request)?.let { return it }
			conservativeLookupMatch(index, request)?.let { return it }
		}
		fallbackSearch(request)?.let { return it }

		val index = libraryLookupIndex ?: return null
		exactLookupMatch(index, request)?.let { return it }
		return conservativeLookupMatch(index, request)
	}

	private suspend fun findLibraryItemForOpen(request: LookupRequest): BaseItemDto? {
		val currentIndex = libraryIndex.orEmpty()
		val indexed = exactIndexMatch(currentIndex, request)
			?: conservativeIndexMatch(currentIndex, request)

		if (indexed != null) {
			liveItemById(indexed.id)?.let { return it }
		}

		fallbackSearch(request)?.let { return it }

		return null
	}

	private suspend fun requireLivePlayed(matched: BaseItemDto): BaseItemDto {
		val live = liveItemById(matched.id)
			?: throw java.io.IOException("Live Jellyfin detail unavailable")
		if (live.userData?.played == null) throw java.io.IOException("Jellyfin played state unknown")
		return live
	}

	private suspend fun liveItemById(id: UUID): BaseItemDto? = runCatching {
		api.itemsApi.getItems(
			userId = sessionRepository.currentSession.value?.userId,
			ids = setOf(id),
			fields = setOf(
				ItemFields.PROVIDER_IDS,
				ItemFields.ORIGINAL_TITLE,
				ItemFields.MEDIA_SOURCES,
			),
			limit = 1,
			enableImages = true,
			enableUserData = true,
			enableTotalRecordCount = false,
		).content.items.firstOrNull { it.id == id }
	}.getOrNull()

	private fun exactLookupMatch(
		index: LibraryLookupIndex,
		request: LookupRequest,
	): BaseItemDto? {
		val reqImdb = request.imdbId?.lowercase().orEmpty()
		if (reqImdb.isNotBlank()) {
			index.byImdb[reqImdb]?.let { return it }
		}

		val reqTmdb = request.tmdbId.orEmpty()
		if (reqTmdb.isNotBlank()) {
			index.byTmdb[reqTmdb]?.let { return it }
		}

		val candidates = requestTitleCandidates(request)
			.asSequence()
			.map(::normalizeTitle)
			.filter { it.isNotBlank() }
			.flatMap { index.byName[it].orEmpty().asSequence() }
			.distinctBy { it.id }
			.toList()

		return chooseByYear(candidates, request.year)
	}

	private fun conservativeLookupMatch(
		index: LibraryLookupIndex,
		request: LookupRequest,
	): BaseItemDto? {
		val targets = requestTitleCandidates(request)
			.map(::normalizeTitle)
			.filter { it.isNotBlank() }

		if (targets.isEmpty()) return null

		val ids = linkedSetOf<UUID>()
		val candidates = mutableListOf<BaseItemDto>()
		for ((name, items) in index.byName) {
			if (targets.none { target -> strongTitleContainment(name, target) }) continue
			for (item in items) {
				if (ids.add(item.id)) candidates += item
			}
		}

		return chooseByYear(candidates, request.year)
	}

	private fun chooseByYear(
		candidates: List<BaseItemDto>,
		year: Int?,
	): BaseItemDto? {
		if (candidates.isEmpty()) return null
		if (year == null) return candidates.singleOrNull()

		candidates.filter { it.productionYear == year }.let { exact ->
			if (exact.isNotEmpty()) return exact.singleOrNull()
		}
		val near = candidates.filter { item ->
			item.productionYear?.let { kotlin.math.abs(it - year) <= 1 } == true
		}
		if (near.size == 1) return near.first()
		if (candidates.size == 1 && candidates.first().productionYear == null) {
			return candidates.first()
		}
		return null
	}

	private fun exactIndexMatch(
		items: Collection<BaseItemDto>,
		request: LookupRequest,
	): BaseItemDto? {
		val reqImdb = request.imdbId?.lowercase().orEmpty()
		val reqTmdb = request.tmdbId.orEmpty()

		if (reqImdb.isNotBlank()) {
			items.firstOrNull { item ->
				providerId(item, "imdb").lowercase() == reqImdb
			}?.let { return it }
		}

		if (reqTmdb.isNotBlank()) {
			items.firstOrNull { item ->
				item.type == BaseItemKind.MOVIE && providerId(item, "tmdb") == reqTmdb
			}?.let { return it }
		}

		val targetNames = requestTitleCandidates(request)
			.map(::normalizeTitle)
			.filter { it.isNotBlank() }
			.toSet()

		val candidates = items.filter { item ->
			itemNames(item).any { normalizeTitle(it) in targetNames }
		}

		if (candidates.isEmpty()) return null

		val reqYear = request.year
		if (reqYear != null) {
			candidates.filter { it.productionYear == reqYear }.let { exact ->
				if (exact.isNotEmpty()) return exact.singleOrNull()
			}

			val near = candidates.filter { item ->
				item.productionYear?.let { kotlin.math.abs(it - reqYear) <= 1 } == true
			}
			if (near.size == 1) return near.first()
			return null
		}

		return candidates.singleOrNull()
	}

	private fun conservativeIndexMatch(
		items: Collection<BaseItemDto>,
		request: LookupRequest,
	): BaseItemDto? {
		val targets = requestTitleCandidates(request)
			.map(::normalizeTitle)
			.filter { it.isNotBlank() }

		val candidates = items.filter { item ->
			itemNames(item)
				.map(::normalizeTitle)
				.any { name -> targets.any { target -> strongTitleContainment(name, target) } }
		}

		if (candidates.isEmpty()) return null

		val reqYear = request.year
		if (reqYear != null) {
			val exactYear = candidates.filter { it.productionYear == reqYear }
			if (exactYear.size == 1) return exactYear.first()

			val nearYear = candidates.filter { item ->
				item.productionYear?.let { kotlin.math.abs(it - reqYear) <= 1 } == true
			}
			if (nearYear.size == 1) return nearYear.first()

			if (candidates.size == 1 && candidates.first().productionYear == null) {
				return candidates.first()
			}
			return null
		}

		return candidates.singleOrNull()
	}

	private fun strongTitleContainment(left: String, right: String): Boolean {
		if (left == right) return true
		val shorter = if (left.length <= right.length) left else right
		val longer = if (left.length > right.length) left else right
		val tokenCount = shorter.split(" ").count { it.isNotBlank() }
		if (shorter.length < 14 || tokenCount < 3) return false
		return longer.startsWith("$shorter ") ||
			longer.endsWith(" $shorter") ||
			longer.contains(" $shorter ")
	}

	private fun jellyfinSearchTerms(request: LookupRequest): List<String> =
		linkedSetOf<String>().apply {
			val candidates = requestTitleCandidates(request)
			addAll(candidates)
			for (candidate in candidates) {
				val simplified = candidate.replace(Regex("[\\p{Punct}«»“”„’‘]+"), " ")
					.replace(Regex("\\s+"), " ").trim()
				if (simplified.isNotBlank()) add(simplified)
			}
		}.take(MAX_SEARCH_TERMS)

	private val nativeSearchGroups = listOf(
		setOf(
			BaseItemKind.MOVIE,
			BaseItemKind.SERIES,
			BaseItemKind.EPISODE,
			BaseItemKind.VIDEO,
		),
		setOf(
			BaseItemKind.LIVE_TV_PROGRAM,
			BaseItemKind.LIVE_TV_CHANNEL,
			BaseItemKind.PLAYLIST,
			BaseItemKind.BOX_SET,
		),
	)

	private suspend fun nativeSearchWave(term: String): List<BaseItemDto> = coroutineScope {
		nativeSearchGroups.map { group ->
			async {
				api.itemsApi.getItems(
					userId = sessionRepository.currentSession.value?.userId,
					searchTerm = term,
					includeItemTypes = group,
					recursive = true,
					fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE, ItemFields.MEDIA_SOURCES),
					limit = 100,
					enableImages = true,
					enableUserData = true,
					enableTotalRecordCount = false,
				).content.items
			}
		}.awaitAll().flatten().distinctBy { it.id }
	}

	private suspend fun yearIdentityMatch(request: LookupRequest): BaseItemDto? {
		val year = request.year ?: return null
		if (request.imdbId.isNullOrBlank() && request.tmdbId.isNullOrBlank()) return null
		val account = currentAccount() ?: return null
		val key = "$account:$year"
		val items = yearLocks.getOrPut(key) { Mutex() }.withLock {
			yearBuckets[key]?.let { return@withLock it }
			val collected = mutableListOf<BaseItemDto>()
			var offset = 0
			while (offset < 2000) {
				val result = api.itemsApi.getItems(
					userId = sessionRepository.currentSession.value?.userId,
					recursive = true,
					years = setOf(year),
					includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.VIDEO, BaseItemKind.SERIES),
					fields = setOf(ItemFields.PROVIDER_IDS, ItemFields.ORIGINAL_TITLE),
					startIndex = offset, limit = 500,
					enableImages = false, enableUserData = true,
					enableTotalRecordCount = true,
				).content
				check(account == currentAccount())
				collected += result.items
				offset += result.items.size
				if (result.items.isEmpty() || offset >= result.totalRecordCount || result.items.size < 500) break
			}
			collected.toList().also { yearBuckets[key] = it }
		}
		return items.firstOrNull { item ->
			(!request.imdbId.isNullOrBlank() && providerId(item, "imdb").equals(request.imdbId, ignoreCase = true)) ||
			(!request.tmdbId.isNullOrBlank() && item.type == BaseItemKind.MOVIE && providerId(item, "tmdb") == request.tmdbId)
		}
	}

	private suspend fun fallbackSearch(request: LookupRequest): BaseItemDto? {
		yearIdentityMatch(request)?.let { return it }
		val accumulated = linkedMapOf<UUID, BaseItemDto>()

		for (term in jellyfinSearchTerms(request)) {
			nativeSearchWave(term).forEach { item -> accumulated[item.id] = item }

			val best = accumulated.values
				.map { item -> item to browserStyleScore(item, request) }
				.maxByOrNull { it.second }

			if (best != null && best.second >= FALLBACK_MATCH_THRESHOLD) {
				return best.first
			}
		}

		return null
	}

	private fun browserStyleScore(item: BaseItemDto, request: LookupRequest): Int {
		var score = 0
		val targetNames = requestTitleCandidates(request).map(::normalizeTitle)
		val names = itemNames(item).map(::normalizeTitle)
		val itemYear = item.productionYear
		val reqYear = request.year
		val itemImdb = providerId(item, "imdb").lowercase()
		val itemTmdb = providerId(item, "tmdb")

		if (!request.imdbId.isNullOrBlank() && itemImdb.isNotBlank() &&
			itemImdb == request.imdbId.lowercase()
		) score += 1000

		if (!request.tmdbId.isNullOrBlank() && itemTmdb.isNotBlank() &&
			itemTmdb == request.tmdbId && item.type == BaseItemKind.MOVIE
		) score += 900

		targetNames.forEachIndexed { index, target ->
			score = when {
				names.contains(target) -> maxOf(score, 160 - index * 8)
				names.any { strongTitleContainment(it, target) } ->
					maxOf(score, 155 - index * 5)
				names.any { it.contains(target) || target.contains(it) } ->
					maxOf(score, 55 - index * 5)
				else -> score
			}
		}

		if (reqYear != null && itemYear == reqYear) score += 60
		else if (reqYear != null && itemYear != null && kotlin.math.abs(itemYear - reqYear) <= 1) score += 10

		return score
	}

	private fun providerId(item: BaseItemDto, key: String): String =
		item.providerIds.orEmpty().entries
			.firstOrNull { it.key.equals(key, ignoreCase = true) }
			?.value
			.orEmpty()

	private fun itemNames(item: BaseItemDto): List<String> =
		listOfNotNull(item.name, item.originalTitle).filter { it.isNotBlank() }

	private fun requestTitleCandidates(request: LookupRequest): List<String> =
		linkedSetOf<String>().apply {
			addAll(titleCandidates(request.title))
			request.aliases.forEach { alias -> addAll(titleCandidates(alias)) }
		}.take(MAX_SEARCH_TERMS)

	private fun titleCandidates(title: String): List<String> {
		val raw = title.trim()
		val out = linkedSetOf<String>()

		fun add(value: String) {
			val cleaned = value.replace(Regex("\\s+"), " ").trim()
			if (cleaned.isNotBlank()) out += cleaned
		}

		add(raw)

		Regex("\\(([^()]{2,100})\\)")
			.findAll(raw)
			.map { it.groupValues[1] }
			.forEach(::add)

		add(raw.replace(Regex("\\s*\\([^()]+\\)\\s*"), " ").replace(Regex("\\s+"), " "))

		if (Regex("\\s+-\\s+").containsMatchIn(raw)) {
			add(raw.split(Regex("\\s+-\\s+"), limit = 2).first())
		}

		return out.take(3)
	}

	private fun normalizeTitle(value: String): String {
		var text = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
			.replace(Regex("\\p{Mn}+"), "")
			.replace(Regex("[^a-z0-9]+"), " ")
			.trim()
			.replace(Regex("\\s+"), " ")

		text = text
			.replace(Regex("\\bmr\\b"), "mister")
			.replace(Regex("\\bmrs\\b"), "missus")
			.replace(Regex("\\bdr\\b"), "doctor")

		return text
	}

	private fun deliverJsCallback(fnName: String, json: String) {
		if (!accountIsCurrent()) return
		val script = "window.$fnName && window.$fnName($json);"
		webView?.post {
			webView?.evaluateJavascript(script, null)
		}
	}

	private fun deliverLibraryReady(count: Int) {
		if (!accountIsCurrent()) return
		val script = "window.SelectionTvAndroidLibraryReady && window.SelectionTvAndroidLibraryReady($count);"
		webView?.post {
			webView?.evaluateJavascript(script, null)
		}
	}

	private fun deliverResult(json: String) = deliverJsCallback("SelectionTvAndroidResult", json)

	private fun deliverOpenResult(json: String) = deliverJsCallback("SelectionTvAndroidOpenResult", json)

	private fun isAllowedSelectionTvUrl(uri: Uri): Boolean =
		uri.scheme == "https" &&
			uri.host == "kingrabbit89.github.io" &&
			(uri.path ?: "").startsWith("/selection-tv/")

	override fun onPause() {
		refreshOnResume = true
		webView?.onPause()
		super.onPause()
	}

	override fun onResume() {
		super.onResume()
		if (webView != null && !accountIsCurrent()) {
			yearBuckets.clear()
			yearLocks.clear()
			preparationJob?.cancel()
			preparationJob = null
			libraryIndex = null
			libraryLookupIndex = null
			preparationCount = 0
			boundAccount = currentAccount()
			webView?.reload()
			startPreparation()
		}
		webView?.onResume()
		if (refreshOnResume) {
			refreshOnResume = false
			webView?.evaluateJavascript("window.SelectionTvAndroidResume && window.SelectionTvAndroidResume();", null)
		}
	}

	private fun resetAccount() {
		yearBuckets.clear()
		yearLocks.clear()
		preparationJob?.cancel()
		preparationJob = null
		jsBackTrapActive = false
		webView?.apply {
			(parent as? ViewGroup)?.removeView(this)
			removeJavascriptInterface(JS_BRIDGE_NAME)
			stopLoading()
			destroy()
		}
		webView = null
		libraryIndex = null
		libraryLookupIndex = null
		preparationCount = 0
		boundAccount = null
	}

	override fun onDestroyView() {
		webView?.let { (it.parent as? ViewGroup)?.removeView(it) }
		super.onDestroyView()
	}

	override fun onDestroy() {
		resetAccount()
		super.onDestroy()
	}

	private companion object {
		const val JS_BRIDGE_NAME = "SelectionTvAndroid"
		const val BRIDGE_PROTOCOL_VERSION = 4
		const val SELECTION_TV_SCHEME = "selectiontv"
		const val SELECTION_TV_URL = "https://kingrabbit89.github.io/selection-tv/latest.html?tv=1"
		const val UPDATE_RELEASE_API = "https://api.github.com/repos/kingrabbit89/selection-tv/releases/tags/androidtv-latest"
		const val UPDATE_DOWNLOAD_PAGE = "https://kingrabbit89.github.io/selection-tv/androidtv/"
		const val LIBRARY_PAGE_SIZE = 500
		const val MAX_LIBRARY_ITEMS = 50_000
		const val FALLBACK_MATCH_THRESHOLD = 150
		const val MAX_SEARCH_TERMS = 6
		const val PREPARATION_TIMEOUT_MS = 60_000L
		const val LOOKUP_TIMEOUT_MS = 20_000L
		const val QUICK_LOOKUP_TIMEOUT_MS = 8_000L
	}
}
