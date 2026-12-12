package eu.kanade.tachiyomi.animesource.online

import android.graphics.Bitmap

import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.asObservableSuccess
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.util.asJsoup
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import rx.Observable
import uy.kohesive.injekt.injectLazy
import java.security.MessageDigest

abstract class AnimeHttpSource : AnimeCatalogueSource {
    protected val network: NetworkHelper by injectLazy()

    abstract val baseUrl: String
    open val versionId: Int = 1

    override val id: Long by lazy {
        val key = "${name.lowercase()}/$lang/$versionId"
        val bytes = MessageDigest.getInstance("MD5").digest(key.toByteArray())
        (0..7).map { bytes[it].toLong() and 0xff shl 8 * (7 - it) }.reduce(Long::or) and Long.MAX_VALUE
    }

    val headers: Headers by lazy { headersBuilder().build() }
    open val client: OkHttpClient get() = network.client

    protected open fun headersBuilder(): Headers.Builder = Headers.Builder().apply {
        add("User-Agent", network.defaultUserAgentProvider())
    }

    open fun getHomeUrl(): String = baseUrl
    open fun getAnimeUrl(anime: SAnime): String = animeDetailsRequest(anime).url.toString()
    open fun getEpisodeUrl(episode: SEpisode): String = baseUrl + episode.url

    override fun fetchPopularAnime(page: Int): Observable<AnimesPage> =
        client.newCall(popularAnimeRequest(page)).asObservableSuccess().map { popularAnimeParse(it) }

    protected abstract fun popularAnimeRequest(page: Int): Request
    protected abstract fun popularAnimeParse(response: Response): AnimesPage

    override fun fetchSearchAnime(page: Int, query: String, filters: AnimeFilterList): Observable<AnimesPage> =
        client.newCall(searchAnimeRequest(page, query, filters)).asObservableSuccess().map { searchAnimeParse(it) }

    protected abstract fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request
    protected abstract fun searchAnimeParse(response: Response): AnimesPage

    override fun fetchLatestUpdates(page: Int): Observable<AnimesPage> =
        client.newCall(latestUpdatesRequest(page)).asObservableSuccess().map { latestUpdatesParse(it) }

    protected abstract fun latestUpdatesRequest(page: Int): Request
    protected abstract fun latestUpdatesParse(response: Response): AnimesPage

    override fun fetchAnimeDetails(anime: SAnime): Observable<SAnime> =
        client.newCall(animeDetailsRequest(anime)).asObservableSuccess().map { animeDetailsParse(it).apply { initialized = true } }

    protected fun joinBaseUrl(path: String): String {
        val clean = path.trim()
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            return clean
        }
        val b = baseUrl.trimEnd('/')
        val p = clean.trimStart('/')
        return if (p.isEmpty()) b else "$b/$p"
    }

    open fun animeDetailsRequest(anime: SAnime): Request = GET(joinBaseUrl(anime.url), headers)
    protected abstract fun animeDetailsParse(response: Response): SAnime

    override fun fetchEpisodeList(anime: SAnime): Observable<List<SEpisode>> =
        client.newCall(episodeListRequest(anime)).asObservableSuccess().map { episodeListParse(it) }

    protected open fun episodeListRequest(anime: SAnime): Request = animeDetailsRequest(anime)
    protected abstract fun episodeListParse(response: Response): List<SEpisode>

    override suspend fun getSeasonList(anime: SAnime): List<SAnime> =
        client.newCall(seasonListRequest(anime)).awaitSuccess().use { seasonListParse(it) }

    protected open fun seasonListRequest(anime: SAnime): Request = animeDetailsRequest(anime)
    protected open fun seasonListParse(response: Response): List<SAnime> = throw UnsupportedOperationException()

    override suspend fun getHosterList(episode: SEpisode): List<Hoster> =
        client.newCall(hosterListRequest(episode)).awaitSuccess().use { hosterListParse(it) }.sortHosters()

    protected open fun hosterListRequest(episode: SEpisode): Request = GET(joinBaseUrl(episode.url), headers)
    protected open fun hosterListParse(response: Response): List<Hoster> = throw UnsupportedOperationException()

    override suspend fun getVideoList(hoster: Hoster): List<Video> {
        val preset = hoster.videoList
        if (preset != null) return preset.sortVideos()
        return client.newCall(videoListRequest(hoster)).awaitSuccess().use { videoListParse(it, hoster) }.sortVideos()
    }

    protected open fun videoListRequest(hoster: Hoster): Request = GET(hoster.hosterUrl, headers)
    protected open fun videoListParse(response: Response, hoster: Hoster): List<Video> = throw UnsupportedOperationException()

    override suspend fun resolveVideo(video: Video): Video? = video

    override fun fetchVideoList(episode: SEpisode): Observable<List<Video>> =
        client.newCall(videoListRequest(episode)).asObservableSuccess().map { videoListParse(it).sort() }

    protected open fun videoListRequest(episode: SEpisode): Request = GET(joinBaseUrl(episode.url), headers)
    protected open fun videoListParse(response: Response): List<Video> = emptyList()

    open suspend fun getVideoUrl(video: Video): String =
        video.videoUrl.takeIf { it.startsWith("http") } ?: videoUrlParse(client.newCall(videoUrlRequest(video)).awaitSuccess())

    open fun videoUrlRequest(video: Video): Request = GET(video.videoUrl, headers)
    open fun videoUrlParse(response: Response): String = response.request.url.toString()

    protected open fun relatedAnimeListRequest(anime: SAnime): Request = animeDetailsRequest(anime)
    protected open fun relatedAnimeListParse(response: Response): List<AnimeRelation> = emptyList()
    open suspend fun fetchRelatedAnimeList(anime: SAnime): List<AnimeRelation> = emptyList()

    override val supportsRelatedAnime: Boolean get() = false
    override suspend fun getImageTile(url: String): Bitmap? = null
    open val supportsRelatedAnimes: Boolean get() = false
    open val disableRelatedAnimes: Boolean get() = false
    open val disableRelatedAnimesBySearch: Boolean get() = false

    open fun List<Video>.sort(): List<Video> = this
    open fun List<Video>.sortVideos(): List<Video> = this.sort()
    open fun List<Hoster>.sortHosters(): List<Hoster> = this
}

abstract class ParsedAnimeHttpSource : AnimeHttpSource() {
    override fun popularAnimeParse(response: Response): AnimesPage {
        val doc = response.asJsoup()
        val animes = doc.select(popularAnimeSelector()).map { popularAnimeFromElement(it) }
        val hasNext = popularAnimeNextPageSelector()?.let { doc.select(it).first() != null } ?: false
        return AnimesPage(animes, hasNext)
    }
    protected abstract fun popularAnimeSelector(): String
    protected abstract fun popularAnimeFromElement(element: Element): SAnime
    protected abstract fun popularAnimeNextPageSelector(): String?

    override fun searchAnimeParse(response: Response): AnimesPage {
        val doc = response.asJsoup()
        val animes = doc.select(searchAnimeSelector()).map { searchAnimeFromElement(it) }
        val hasNext = searchAnimeNextPageSelector()?.let { doc.select(it).first() != null } ?: false
        return AnimesPage(animes, hasNext)
    }
    protected abstract fun searchAnimeSelector(): String
    protected abstract fun searchAnimeFromElement(element: Element): SAnime
    protected abstract fun searchAnimeNextPageSelector(): String?

    override fun latestUpdatesParse(response: Response): AnimesPage {
        val doc = response.asJsoup()
        val animes = doc.select(latestUpdatesSelector()).map { latestUpdatesFromElement(it) }
        val hasNext = latestUpdatesNextPageSelector()?.let { doc.select(it).first() != null } ?: false
        return AnimesPage(animes, hasNext)
    }
    protected abstract fun latestUpdatesSelector(): String
    protected abstract fun latestUpdatesFromElement(element: Element): SAnime
    protected abstract fun latestUpdatesNextPageSelector(): String?

    override fun animeDetailsParse(response: Response): SAnime = animeDetailsParse(response.asJsoup())
    protected abstract fun animeDetailsParse(document: Document): SAnime

    override fun episodeListParse(response: Response): List<SEpisode> =
        response.asJsoup().select(episodeListSelector()).map { episodeFromElement(it) }
    protected abstract fun episodeListSelector(): String
    protected abstract fun episodeFromElement(element: Element): SEpisode

    override fun videoListParse(response: Response): List<Video> =
        response.asJsoup().select(videoListSelector()).map { videoFromElement(it) }
    protected abstract fun videoListSelector(): String
    protected abstract fun videoFromElement(element: Element): Video
    protected abstract fun videoUrlParse(document: Document): String
}
