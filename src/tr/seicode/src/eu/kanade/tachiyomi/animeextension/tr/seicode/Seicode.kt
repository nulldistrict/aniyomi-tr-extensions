package eu.kanade.tachiyomi.animeextension.tr.seicode

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.await
import keiyoushi.annotation.Source
import keiyoushi.source.AniSource
import keiyoushi.source.model.SAnimeUpdate
import keiyoushi.utils.addListPreference
import keiyoushi.utils.delegate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.parseAs
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import kotlin.text.Regex

@Source
abstract class Seicode :
    AniSource(),
    ConfigurableAnimeSource {

    override val supportsLatest = true

    private val preferences by getPreferencesLazy()
    private var preferredQuality by preferences.delegate(PREF_QUALITY_KEY, PREF_QUALITY_DEFAULT)

    override fun headersBuilder(): Headers.Builder = Headers.Builder()
        .add("User-Agent", USER_AGENT)
        .add("Referer", baseUrl)
        .add("Accept", "application/json")

    private val videoHeaders: Headers by lazy {
        Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .add("Referer", baseUrl)
            .build()
    }

    // ============================== Popular ===============================

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        val url = "$API_BASE/anime/latest".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
            .toString()
        val data = apiGet(url).parseAs<List<SeicodeAnimeDto>>(jsonInstance)
        return AnimesPage(
            animes = data.map(::summaryToSAnime),
            hasNextPage = true,
        )
    }

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        val url = "$API_BASE/anime/episodes/latest".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
            .toString()
        val data = apiGet(url).parseAs<SeicodeLatestEpisodesResponse>(jsonInstance)
        val animes = data.episodes
            .distinctBy { it.slug }
            .map(::latestToSAnime)
        return AnimesPage(
            animes = animes,
            hasNextPage = page < data.totalPages,
        )
    }

    // =============================== Search ===============================

    override fun getFilterList(): AnimeFilterList = AnimeFilterList()

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val url = "$API_BASE/anime/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", trimmed)
                .build()
                .toString()
            val results = apiGet(url).parseAs<List<SeicodeAnimeDto>>(jsonInstance)
            return AnimesPage(
                animes = results.map(::summaryToSAnime),
                hasNextPage = false,
            )
        }
        return getPopularAnime(page)
    }

    // =========================== Details & Episodes ========================

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        val slug = parseAnimeSlug(anime.url)
        val detail = if (fetchDetails) {
            apiGet("$API_BASE/anime/$slug").parseAs<SeicodeAnimeDto>(jsonInstance)
        } else {
            null
        }
        val updatedAnime = if (detail != null) {
            detailToSAnime(detail).apply {
                fetch_type = FetchType.Episodes
            }
        } else {
            anime
        }

        val updatedEpisodes = if (fetchEpisodes && detail != null) {
            parseEpisodes(slug, detail)
        } else {
            episodes
        }
        return SAnimeUpdate(updatedAnime, updatedEpisodes)
    }

    private fun parseEpisodes(slug: String, detail: SeicodeAnimeDto): List<SEpisode> = detail.seasons
        .flatMap { season ->
            val seasonNum = season.seasonNumber ?: 1
            season.episodes.map { ep ->
                val epNum = ep.episodeNumber ?: 0
                SEpisode.create().apply {
                    url = "/anime/$slug/season/$seasonNum/episode/$epNum"
                    episode_number = epNum.toFloat()
                    name = "Bölüm $epNum"
                }
            }
        }

    // ========================== Hosters & Videos ===========================

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> {
        val slug = parseAnimeSlug(episode.url)
        val detail = apiGet("$API_BASE/anime/$slug").parseAs<SeicodeAnimeDto>(jsonInstance)

        val targetEpNum = episode.episode_number.toInt()
        val videoLinks = detail.seasons
            .flatMap { season ->
                season.episodes
                    .filter { it.episodeNumber == targetEpNum }
                    .mapNotNull { it.videoLinks }
            }
            .firstOrNull()
            ?: emptyMap()

        return videoLinks.entries
            .filter { it.value.isNotBlank() }
            .map { entry ->
                Hoster(
                    hosterUrl = baseUrl,
                    hosterName = entry.key,
                    videoList = listOf(
                        Video(
                            videoUrl = entry.value,
                            videoTitle = entry.key,
                            resolution = parseResolutionFromUrl(entry.value),
                            headers = videoHeaders,
                        ),
                    ),
                    internalData = entry.value,
                )
            }
    }

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> {
        val videoUrl = hoster.internalData
        if (videoUrl.isNullOrBlank()) return emptyList()

        return listOf(
            Video(
                videoUrl = videoUrl,
                videoTitle = hoster.hosterName,
                resolution = parseResolutionFromUrl(videoUrl),
                headers = videoHeaders,
            ),
        )
    }

    private fun parseResolutionFromUrl(url: String): Int? = RESOLUTION_REGEX.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull()

    // ============================= URL Overrides ===========================

    override fun getAnimeUrl(anime: SAnime): String = "$baseUrl/anime/${parseAnimeSlug(anime.url)}"

    override fun getEpisodeUrl(episode: SEpisode): String = "$baseUrl${episode.url}"

    // ============================ Preferences ==============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addListPreference(
            key = PREF_QUALITY_KEY,
            default = PREF_QUALITY_DEFAULT,
            title = "Tercih edilen kalite",
            summary = "%s",
            entries = QUALITY_LIST,
            entryValues = QUALITY_LIST,
        )
    }

    // ============================ Mappers & Helpers ========================

    private fun summaryToSAnime(dto: SeicodeAnimeDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = pickTitle(dto.turkish, dto.english, dto.romaji, dto.originalName, dto.japanese, dto.slug)
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        description = dto.summary
        fetch_type = if (dto.type == "movie") FetchType.Episodes else FetchType.Seasons
    }

    private fun latestToSAnime(dto: SeicodeLatestEpisodeDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = dto.english ?: dto.slug
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        fetch_type = if (dto.type == "movie") FetchType.Episodes else FetchType.Seasons
    }

    private fun detailToSAnime(dto: SeicodeAnimeDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = pickTitle(dto.turkish, dto.english, dto.romaji, dto.originalName, dto.japanese, dto.slug)
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        description = dto.summary
        genre = dto.genres.joinToString(", ").ifBlank { null }
        author = dto.productionCompanies.mapNotNull { it.name }.joinToString(", ").ifBlank { null }
        fetch_type = if (dto.type == "movie") FetchType.Episodes else FetchType.Seasons
    }

    private fun pickTitle(
        turkish: String?,
        english: String?,
        romaji: String?,
        original: String?,
        japanese: String?,
        fallback: String,
    ): String {
        val candidates = listOf(turkish, english, romaji, original, japanese)
        return candidates.firstOrNull { !it.isNullOrBlank() }?.trim() ?: fallback
    }

    private fun parseAnimeSlug(url: String): String {
        val clean = url.removePrefix(baseUrl).substringBefore("?").substringBefore("#").trim('/')
        val segments = clean.split("/")
        return if (segments.firstOrNull() == "anime" && segments.size >= 2) segments[1] else segments.first()
    }

    // ============================= API =============================

    private suspend fun apiGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .get()
            .headers(headersBuilder().build())
            .build()
        return client.newCall(request).await().use { response ->
            if (!response.isSuccessful) {
                throw java.io.IOException("API hatası (HTTP ${response.code}): $url")
            }
            response.body.string()
        }
    }

    companion object {
        private const val API_BASE = "https://seicode.net/api"
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private const val PREF_QUALITY_KEY = "pref_quality"
        private const val PREF_QUALITY_DEFAULT = "1080"
        private val QUALITY_LIST = listOf("2160", "1080", "720", "480", "360")

        private val RESOLUTION_REGEX = Regex("""-(\d{3,4})p\.""")
    }
}
