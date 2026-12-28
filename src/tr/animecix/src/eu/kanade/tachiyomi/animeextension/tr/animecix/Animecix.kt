package eu.kanade.tachiyomi.animeextension.tr.animecix

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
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

@Source
abstract class Animecix :
    AniSource(),
    ConfigurableAnimeSource {

    override val supportsLatest = true

    private val preferences by getPreferencesLazy()
    private var preferredQuality by preferences.delegate(PREF_QUALITY_KEY, PREF_QUALITY_DEFAULT)

    override fun headersBuilder(): Headers.Builder = Headers.Builder()
        .add("User-Agent", USER_AGENT)
        .add("Referer", "$baseUrl/")
        .add("Accept", "application/json")

    // ============================== Popular ===============================

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        val response = apiGet("$baseUrl/secure/homepage/lists?page=1")
            .parseAs<AnimecixHomepageResponse>(jsonInstance)
        val animes = response.lists
            .flatMap { it.items }
            .filter { it.titleType == "anime" && it.name.isNotBlank() }
            .distinctBy { it.id }
            .map(::titleToSAnime)
        return AnimesPage(animes, hasNextPage = false)
    }

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        val url = "$baseUrl/secure/last-episodes".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
            .toString()
        val response = apiGet(url).parseAs<AnimecixLastEpisodesResponse>(jsonInstance)
        val animes = response.data
            .filter { it.titleType == null || it.titleType == "anime" }
            .distinctBy { it.titleId }
            .map { item ->
                SAnime.create().apply {
                    this.url = "/titles/${item.titleId}"
                    title = item.titleName
                    thumbnail_url = item.titlePoster
                    fetch_type = FetchType.Episodes
                }
            }
        return AnimesPage(animes, hasNextPage = page < response.lastPage)
    }

    // =============================== Search ===============================

    override fun getFilterList(): AnimeFilterList = AnimeFilterList()

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return getPopularAnime(page)
        }
        val url = "$baseUrl/secure/search".toHttpUrl().newBuilder()
            .addPathSegment(trimmed)
            .addQueryParameter("limit", "20")
            .build()
            .toString()
        val response = apiGet(url).parseAs<AnimecixSearchResponse>(jsonInstance)
        val animes = response.results
            .filter { it.titleType == null || it.titleType == "anime" }
            .map(::titleToSAnime)
        return AnimesPage(animes, hasNextPage = false)
    }

    // =========================== Details & Episodes ========================

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        if (!fetchDetails && !fetchEpisodes) {
            return SAnimeUpdate(anime = anime, episodes = episodes)
        }
        val titleId = extractTitleId(anime.url)
        val detail = apiGet("$baseUrl/secure/titles/$titleId?titleId=$titleId")
            .parseAs<AnimecixTitleDetailResponse>(jsonInstance)
            .title

        val updatedAnime = if (fetchDetails) {
            titleToSAnime(detail)
        } else {
            anime
        }

        val updatedEpisodes = if (fetchEpisodes) {
            buildEpisodes(detail)
        } else {
            episodes
        }

        return SAnimeUpdate(anime = updatedAnime, episodes = updatedEpisodes)
    }

    private fun buildEpisodes(detail: AnimecixTitleDto): List<SEpisode> {
        val seasons = detail.seasons
        if (seasons.isEmpty()) {
            return listOf(
                SEpisode.create().apply {
                    url = "/episode-videos?titleId=${detail.id}&season=1&episode=1"
                    name = "Film / Bölüm 1"
                    episode_number = 1f
                },
            )
        }

        val multipleSeasons = seasons.size > 1
        val episodes = mutableListOf<SEpisode>()
        for (season in seasons.sortedBy { it.number }) {
            val count = season.episodeCount
            for (epNum in 1..count) {
                episodes.add(
                    SEpisode.create().apply {
                        url = "/episode-videos?titleId=${detail.id}&season=${season.number}&episode=$epNum"
                        name = if (multipleSeasons) {
                            "${season.number}. Sezon $epNum. Bölüm"
                        } else {
                            "$epNum. Bölüm"
                        }
                        episode_number = if (multipleSeasons) {
                            season.number * 1000f + epNum
                        } else {
                            epNum.toFloat()
                        }
                    },
                )
            }
        }
        return episodes.reversed()
    }

    // ============================ Video Links =============================

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> {
        val apiUrl = "$baseUrl/secure${episode.url}"
        val videos = apiGet(apiUrl).parseAs<List<AnimecixEpisodeVideoDto>>(jsonInstance)
            .filter { it.approved && it.url.isNotBlank() }

        return videos.mapNotNull { item ->
            val label = buildHosterLabel(item)
            when {
                "tau-video" in item.url -> Hoster(
                    hosterUrl = item.url,
                    hosterName = label,
                    internalData = item.url,
                )

                item.url.endsWith(".mp4") || item.url.endsWith(".m3u8") -> Hoster(
                    hosterUrl = item.url,
                    hosterName = label,
                    videoList = listOf(
                        Video(
                            videoUrl = item.url,
                            videoTitle = label,
                            headers = headersBuilder().build(),
                        ),
                    ),
                )

                else -> null
            }
        }
    }

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> {
        hoster.videoList?.let { return it }

        val embedUrl = hoster.internalData.ifBlank { hoster.hosterUrl }
        if ("tau-video" !in embedUrl) return emptyList()

        val videoId = embedUrl.substringAfterLast("/").substringBefore("?")
        if (videoId.isBlank()) return emptyList()

        val tauBase = "https://" + embedUrl.toHttpUrl().host
        val tauHeaders = Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .add("Referer", embedUrl)
            .add("Accept", "application/json")
            .build()

        val response = client.newCall(GET("$tauBase/api/video/$videoId", tauHeaders))
            .awaitSuccess()
            .use { it.body.string() }
            .parseAs<TauVideoResponse>(jsonInstance)

        val videoHeaders = Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .add("Referer", "$tauBase/")
            .build()

        return response.urls
            .filter { it.url.isNotBlank() }
            .map { source ->
                Video(
                    videoUrl = source.url,
                    videoTitle = "${hoster.hosterName} - ${source.label}",
                    headers = videoHeaders,
                )
            }
    }

    override fun List<Video>.sortVideos(): List<Video> {
        val preferred = preferredQuality
        return sortedWith(
            compareByDescending<Video> { it.videoTitle.contains(preferred) }
                .thenByDescending { QUALITY_REGEX.find(it.videoTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 0 },
        )
    }

    // ============================= URL Overrides ==========================

    override fun getAnimeUrl(anime: SAnime): String {
        val id = extractTitleId(anime.url)
        return "$baseUrl/titles/$id"
    }

    // ============================ Preferences =============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addListPreference(
            key = PREF_QUALITY_KEY,
            title = "Tercih edilen kalite",
            entries = QUALITY_OPTIONS,
            entryValues = QUALITY_OPTIONS,
            default = PREF_QUALITY_DEFAULT,
            summary = "%s",
        )
    }

    // ============================== Helpers ===============================

    private fun titleToSAnime(dto: AnimecixTitleDto): SAnime = SAnime.create().apply {
        url = "/titles/${dto.id}"
        title = dto.name.ifBlank { dto.nameEnglish ?: dto.nameRomanji.orEmpty() }
        thumbnail_url = dto.poster
        description = buildString {
            if (!dto.description.isNullOrBlank()) append(dto.description.trim())
            if (dto.year != null && dto.year > 0) {
                if (isNotEmpty()) append("\n\n")
                append("Yıl: ${dto.year}")
            }
        }
        genre = dto.genres.mapNotNull { it.displayName?.ifBlank { null } ?: it.name.ifBlank { null } }
            .joinToString()
            .ifBlank { null }
        fetch_type = FetchType.Episodes
    }

    private fun buildHosterLabel(item: AnimecixEpisodeVideoDto): String = buildString {
        append(item.name.ifBlank { "Tau Video" })
        val extra = item.extra?.trim()?.takeIf { it.isNotEmpty() }
        if (extra != null) {
            append(" (")
            append(extra.take(40))
            append(")")
        }
    }

    private fun extractTitleId(url: String): String = url.substringAfter("/titles/").substringBefore("/").substringBefore("?")

    private suspend fun apiGet(url: String): String = client.newCall(GET(url, headers)).awaitSuccess().use { it.body.string() }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val QUALITY_REGEX = Regex("""(\d+)p""")
        private const val PREF_QUALITY_KEY = "pref_quality"
        private const val PREF_QUALITY_DEFAULT = "1080p"
        private val QUALITY_OPTIONS = listOf("1080p", "720p", "480p", "360p")
    }
}
