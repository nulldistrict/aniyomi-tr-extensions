package eu.kanade.tachiyomi.animeextension.tr.anizume

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.ChapterType
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.TimeStamp
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.network.await
import keiyoushi.annotation.Source
import keiyoushi.source.AniSource
import keiyoushi.source.model.SAnimeUpdate
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.parseAs
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import kotlin.text.Regex

@Source
abstract class Anizume :
    AniSource(),
    ConfigurableAnimeSource {

    override val supportsLatest = true

    override fun headersBuilder(): Headers.Builder = Headers.Builder()
        .add("User-Agent", USER_AGENT)
        .add("Referer", baseUrl)
        .add("Accept", "text/html,application/json")

    private val videoHeaders: Headers by lazy {
        Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .add("Referer", "$baseUrl/")
            .build()
    }

    // ============================== Popular ===============================

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        val html = apiGet("$baseUrl/")
        return AnimesPage(
            animes = parseHomepageAnimes(html),
            hasNextPage = false,
        )
    }

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        val html = apiGet("$baseUrl/")
        return AnimesPage(
            animes = parseHomepageAnimes(html),
            hasNextPage = false,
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
        if (trimmed.isNotBlank()) {
            val url = "$baseUrl/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", trimmed)
                .build()
                .toString()
            val data = apiGet(url).parseAs<AnizumeSearchResponse>(jsonInstance)
            return AnimesPage(
                animes = data.animes.map { dto ->
                    SAnime.create().apply {
                        this.url = dto.url
                        this.title = dto.title
                        this.thumbnail_url = dto.image?.takeIf { it.startsWith("/") }?.let { "$baseUrl$it" } ?: dto.image
                        fetch_type = FetchType.Seasons
                    }
                },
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
        val html = if (fetchDetails) {
            apiGet("$baseUrl/anime/$slug")
        } else {
            ""
        }
        val updatedAnime = if (fetchDetails && html.isNotBlank()) {
            parseAnimeDetail(html, slug)
        } else {
            anime
        }

        val updatedEpisodes = if (fetchEpisodes && html.isNotBlank()) {
            parseEpisodesFromDetail(html, slug)
        } else {
            episodes
        }
        return SAnimeUpdate(updatedAnime, updatedEpisodes)
    }

    // ========================== Hosters & Videos ===========================

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> {
        val episodePath = parseEpisodePath(episode.url)
        val html = apiGet("$baseUrl$episodePath")
        val sources = parseAnimeSources(html)

        return sources
            .filter { it.sourceUrl?.isNotBlank() == true }
            .map { source ->
                val hostName = source.Name ?: "Bilinmiyor"
                val videoUrl = source.sourceUrl!!
                Hoster(
                    hosterUrl = "$baseUrl$episodePath",
                    hosterName = hostName,
                    videoList = listOf(
                        Video(
                            videoUrl = videoUrl,
                            videoTitle = hostName,
                            headers = videoHeaders,
                            timestamps = extractSkipTimes(html),
                        ),
                    ),
                    internalData = "$episodePath|$hostName",
                )
            }
    }

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> {
        val parts = hoster.internalData.split("|")
        if (parts.size < 2) return hoster.videoList.orEmpty()
        val episodePath = parts[0]
        val sourceName = parts[1]

        val html = apiGet("$baseUrl$episodePath")
        val sources = parseAnimeSources(html)
        val source = sources.firstOrNull { it.Name?.equals(sourceName, ignoreCase = true) == true }
        val videoUrl = source?.sourceUrl

        if (videoUrl.isNullOrBlank()) return hoster.videoList.orEmpty()

        val timestamps = extractSkipTimes(html)

        return listOf(
            Video(
                videoUrl = videoUrl,
                videoTitle = sourceName,
                headers = videoHeaders,
                timestamps = timestamps,
            ),
        )
    }

    // ============================= Parsing =============================

    private fun parseHomepageAnimes(html: String): List<SAnime> {
        val animes = mutableListOf<SAnime>()
        val linkRegex = Regex("""<a[^>]*href="/anime/([^?"]+)"[^>]*>(.*?)</a>""")
        val seen = mutableSetOf<String>()
        for (match in linkRegex.findAll(html)) {
            val groupValues = match.groupValues
            val slug = groupValues[1]
            val title = groupValues[2].removeTags().trim()
            if (title.isNotBlank() && slug != "anime-istekleri" && seen.add(slug)) {
                animes.add(
                    SAnime.create().apply {
                        url = "/anime/$slug"
                        this.title = title
                        fetch_type = FetchType.Seasons
                    },
                )
            }
        }
        return animes
    }

    private fun parseAnimeDetail(html: String, slug: String): SAnime {
        val titleMatch = Regex("""<h1[^>]*class="y-work-title"[^>]*>(.*?)</h1>""").find(html)
        var title = slug
        if (titleMatch != null) {
            title = titleMatch.groupValues[1].removeTags().trim()
        }

        val posterMatch = Regex("""<meta property="og:image"[^>]*content="([^"]+)"""").find(html)
        var poster = ""
        if (posterMatch != null) {
            poster = posterMatch.groupValues[1]
        }

        val descMatch = Regex("""<meta name="description"[^>]*content="([^"]+)"""").find(html)
        var description: String? = null
        if (descMatch != null) {
            description = descMatch.groupValues[1].removeTags().trim()
        }

        return SAnime.create().apply {
            url = "/anime/$slug"
            title = title
            thumbnail_url = poster
            background_url = poster
            description = description
            fetch_type = FetchType.Seasons
        }
    }

    private fun parseEpisodesFromDetail(html: String, slug: String): List<SEpisode> {
        val episodes = mutableListOf<SEpisode>()
        val epRegex = Regex("""href="/anime/$slug/sezon-(\d+)/bolum-(\d+)""")
        for (match in epRegex.findAll(html)) {
            val groupValues = match.groupValues
            val seasonNum = groupValues[1].toIntOrNull() ?: 1
            val epNum = groupValues[2].toIntOrNull() ?: 0
            episodes.add(
                SEpisode.create().apply {
                    url = "/anime/$slug/sezon-$seasonNum/bolum-$epNum"
                    episode_number = epNum.toFloat()
                    name = "Bölüm $epNum"
                },
            )
        }
        return episodes.distinctBy { it.url }.sortedBy { it.episode_number.toInt() }
    }

    private fun parseAnimeSources(html: String): List<AnizumeEpisodeSource> {
        val jsonMatch = Regex("""<script type="application/json" id="anime-sources">(.*?)</script>""").find(html)
        if (jsonMatch == null) return emptyList()
        return jsonMatch.groupValues[1].parseAs<List<AnizumeEpisodeSource>>(jsonInstance)
    }

    private fun extractSkipTimes(html: String): List<TimeStamp> {
        val introStart = Regex("""data-intro-start="(\d+)"""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val introEnd = Regex("""data-intro-end="(\d+)"""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val endingStart = Regex("""data-ending-start="(\d+)"""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val endingEnd = Regex("""data-ending-end="(\d+)"""").find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val timestamps = mutableListOf<TimeStamp>()
        if (introEnd > introStart) {
            timestamps.add(TimeStamp(introStart.toDouble(), introEnd.toDouble(), "Opening", ChapterType.Opening))
        }
        if (endingEnd > endingStart) {
            timestamps.add(TimeStamp(endingStart.toDouble(), endingEnd.toDouble(), "Ending", ChapterType.Ending))
        }
        return timestamps
    }

    // ============================= URL Overrides ===========================

    override fun getAnimeUrl(anime: SAnime): String = "$baseUrl/anime/${parseAnimeSlug(anime.url)}"

    override fun getEpisodeUrl(episode: SEpisode): String {
        val cleanUrl = parseEpisodePath(episode.url)
        return "$baseUrl$cleanUrl"
    }

    // ============================ Preferences ==============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        // No preferences for now
    }

    // ============================ Mappers & Helpers ========================

    private fun parseAnimeSlug(url: String): String {
        val clean = url.removePrefix(baseUrl).substringBefore("?").substringBefore("#").trim('/')
        val segments = clean.split("/")
        return if (segments.firstOrNull() == "anime" && segments.size >= 2) segments[1] else segments.first()
    }

    private fun parseEpisodePath(url: String): String {
        val clean = url.removePrefix(baseUrl).substringBefore("?").substringBefore("#").trim('/')
        return if (clean.startsWith("/")) clean else "/$clean"
    }

    private fun String.removeTags(): String = this
        .replace(Regex("<[^>]*>"), "")
        .replace("&quot;", "\"")
        .replace("&#x27;", "'")
        .replace("&#xF6;", "ö")
        .replace("&#xFC;", "ü")
        .replace("&#xE7;", "ç")
        .replace("&#x11F;", "ğ")
        .replace("&#x131;", "ı")
        .replace("&#x15E;", "Ş")
        .replace("&#x130;", "İ")
        .replace("&#xD;&#xA;", "\n")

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
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
