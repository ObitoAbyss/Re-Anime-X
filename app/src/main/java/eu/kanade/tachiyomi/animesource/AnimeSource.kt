package eu.kanade.tachiyomi.animesource

import android.graphics.Bitmap
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SAnimeSeasonUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.ThumbnailInfo
import eu.kanade.tachiyomi.animesource.model.Video
import rx.Observable

interface AnimeSource {
    val id: Long
    val name: String
    val lang: String get() = ""

    @Deprecated("Use suspend getAnimeDetails")
    fun fetchAnimeDetails(anime: SAnime): Observable<SAnime> = Observable.just(anime)
    suspend fun getAnimeDetails(anime: SAnime): SAnime = fetchAnimeDetails(anime).toBlocking().first()

    @Deprecated("Use suspend getEpisodeList")
    fun fetchEpisodeList(anime: SAnime): Observable<List<SEpisode>> = Observable.just(emptyList())
    suspend fun getEpisodeList(anime: SAnime): List<SEpisode> = fetchEpisodeList(anime).toBlocking().first()

    suspend fun getSeasonList(anime: SAnime): List<SAnime> = throw UnsupportedOperationException()

    suspend fun getHosterList(episode: SEpisode): List<Hoster> = throw UnsupportedOperationException()
    suspend fun getVideoList(hoster: Hoster): List<Video> = hoster.videoList ?: throw UnsupportedOperationException()
    suspend fun resolveVideo(video: Video): Video? = video

    @Deprecated("Use suspend getHosterList / getVideoList(hoster)")
    fun fetchVideoList(episode: SEpisode): Observable<List<Video>> = Observable.just(emptyList())
    suspend fun getVideoList(episode: SEpisode): List<Video> = fetchVideoList(episode).toBlocking().first()

    suspend fun getAnimeEpisodeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeEpisodeUpdate {
        val updated = if (fetchDetails) {
            getAnimeDetails(anime).also { det ->
                if (det.url.isBlank()) det.url = anime.url
                if (det.title.isBlank()) det.title = anime.title
                if (det.artist.isNullOrBlank() && !anime.artist.isNullOrBlank()) det.artist = anime.artist
                if (det.author.isNullOrBlank() && !anime.author.isNullOrBlank()) det.author = anime.author
                if (det.description.isNullOrBlank() && !anime.description.isNullOrBlank()) det.description = anime.description
                if (det.genre.isNullOrBlank() && !anime.genre.isNullOrBlank()) det.genre = anime.genre
                if (det.status == SAnime.UNKNOWN && anime.status != SAnime.UNKNOWN) det.status = anime.status
                if (det.thumbnail_url.isNullOrBlank() && !anime.thumbnail_url.isNullOrBlank()) det.thumbnail_url = anime.thumbnail_url
                if (det.background_url.isNullOrBlank() && !anime.background_url.isNullOrBlank()) det.background_url = anime.background_url
                if (det.season_number < 0.0 && anime.season_number >= 0.0) det.season_number = anime.season_number
                if (det.fetch_type == eu.kanade.tachiyomi.animesource.model.FetchType.Episodes &&
                    anime.fetch_type == eu.kanade.tachiyomi.animesource.model.FetchType.Seasons
                ) {
                    det.fetch_type = anime.fetch_type
                }
            }
        } else {
            anime
        }
        return SAnimeEpisodeUpdate(
            anime = updated,
            episodes = if (fetchEpisodes) getEpisodeList(updated) else episodes,
        )
    }

    suspend fun getAnimeSeasonUpdate(
        anime: SAnime,
        seasons: List<SAnime>,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
    ): SAnimeSeasonUpdate {
        val updated = if (fetchDetails) {
            getAnimeDetails(anime).also { det ->
                if (det.url.isBlank()) det.url = anime.url
                if (det.title.isBlank()) det.title = anime.title
                if (det.artist.isNullOrBlank() && !anime.artist.isNullOrBlank()) det.artist = anime.artist
                if (det.author.isNullOrBlank() && !anime.author.isNullOrBlank()) det.author = anime.author
                if (det.description.isNullOrBlank() && !anime.description.isNullOrBlank()) det.description = anime.description
                if (det.genre.isNullOrBlank() && !anime.genre.isNullOrBlank()) det.genre = anime.genre
                if (det.status == SAnime.UNKNOWN && anime.status != SAnime.UNKNOWN) det.status = anime.status
                if (det.thumbnail_url.isNullOrBlank() && !anime.thumbnail_url.isNullOrBlank()) det.thumbnail_url = anime.thumbnail_url
                if (det.background_url.isNullOrBlank() && !anime.background_url.isNullOrBlank()) det.background_url = anime.background_url
                if (det.season_number < 0.0 && anime.season_number >= 0.0) det.season_number = anime.season_number
                if (det.fetch_type == eu.kanade.tachiyomi.animesource.model.FetchType.Episodes &&
                    anime.fetch_type == eu.kanade.tachiyomi.animesource.model.FetchType.Seasons
                ) {
                    det.fetch_type = anime.fetch_type
                }
            }
        } else {
            anime
        }
        return SAnimeSeasonUpdate(
            anime = updated,
            seasons = if (fetchSeasons) getSeasonList(updated) else seasons,
        )
    }

    val supportsRelatedAnime: Boolean get() = false
    suspend fun getRelatedAnimeList(anime: SAnime): List<AnimeRelation> = emptyList()
    suspend fun getVideoThumbnails(video: Video): ThumbnailInfo? = null
    suspend fun getImageTile(url: String): Bitmap? = null
    fun createHttpServer(): HttpServer? = null
}

interface AnimeCatalogueSource : AnimeSource {
    override val lang: String
    val supportsLatest: Boolean

    @Deprecated("Use suspend getPopularAnime")
    fun fetchPopularAnime(page: Int): Observable<AnimesPage> = Observable.just(AnimesPage(emptyList(), false))
    suspend fun getPopularAnime(page: Int): AnimesPage = fetchPopularAnime(page).toBlocking().first()

    @Deprecated("Use suspend getSearchAnime")
    fun fetchSearchAnime(page: Int, query: String, filters: AnimeFilterList): Observable<AnimesPage> =
        Observable.just(AnimesPage(emptyList(), false))
    suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList): AnimesPage =
        fetchSearchAnime(page, query, filters).toBlocking().first()

    @Deprecated("Use suspend getLatestUpdates")
    fun fetchLatestUpdates(page: Int): Observable<AnimesPage> = Observable.just(AnimesPage(emptyList(), false))
    suspend fun getLatestUpdates(page: Int): AnimesPage = fetchLatestUpdates(page).toBlocking().first()

    fun getFilterList(): AnimeFilterList = AnimeFilterList()
}

interface AnimeSourceFactory {
    fun createSources(): List<AnimeSource>
}

interface ConfigurableAnimeSource : AnimeSource {
    fun setupPreferenceScreen(screen: PreferenceScreen)
}

interface UnmeteredSource
