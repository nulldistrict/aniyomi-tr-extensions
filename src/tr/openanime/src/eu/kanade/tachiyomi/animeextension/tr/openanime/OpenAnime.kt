package eu.kanade.tachiyomi.animeextension.tr.openanime

import android.util.Base64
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
import keiyoushi.source.model.SAnimeSeasonUpdate
import keiyoushi.source.model.SAnimeUpdate
import keiyoushi.utils.addEditTextPreference
import keiyoushi.utils.addListPreference
import keiyoushi.utils.delegate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Source
abstract class OpenAnime :
    AniSource(),
    ConfigurableAnimeSource {

    override val supportsLatest = true

    private val preferences by getPreferencesLazy()
    private var preferredQuality by preferences.delegate(PREF_QUALITY_KEY, PREF_QUALITY_DEFAULT)
    private var preferredTitleLang by preferences.delegate(PREF_TITLE_LANG_KEY, PREF_TITLE_LANG_DEFAULT)
    private var preferredFansub by preferences.delegate(PREF_FANSUB_KEY, "")

    private val sessionMutex = Mutex()
    private var cachedSessionId: String? = null
    private var sessionExpiresAt: Long = 0L

    private val cdnMutex = Mutex()
    private var cachedCdnHost: String? = null
    private var cdnExpiresAt: Long = 0L

    private val seasonCache = object : LinkedHashMap<String, SeasonEpisodesResponse>(MAX_SEASON_CACHE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SeasonEpisodesResponse>?): Boolean = size > MAX_SEASON_CACHE
    }

    override fun headersBuilder(): Headers.Builder = Headers.Builder()
        .add("User-Agent", USER_AGENT)
        .add("Origin", baseUrl)
        .add("Referer", "$baseUrl/")
        .add("Accept", "application/json")

    private val videoHeaders: Headers by lazy {
        Headers.Builder()
            .add("User-Agent", USER_AGENT)
            .add("Origin", baseUrl)
            .add("Referer", "$baseUrl/")
            .build()
    }

    // ============================== Popular ===============================

    override suspend fun getPopularAnime(page: Int): AnimesPage {
        val url = "$API_BASE/anime".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("keywords", "")
            .addQueryParameter("score", "")
            .addQueryParameter("date", "")
            .addQueryParameter("sort", "score-desc")
            .addQueryParameter("type", "all")
            .build()
            .toString()
        val data = apiGet(url).parseAs<AnimeListResponse>(jsonInstance)
        return AnimesPage(
            animes = data.animes.map(::summaryToSAnime),
            hasNextPage = data.page < data.totalPages,
        )
    }

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): AnimesPage {
        val url = "$API_BASE/anime/episodes/latest".toHttpUrl().newBuilder()
            .addQueryParameter("limit", "16")
            .addQueryParameter("page", page.toString())
            .build()
            .toString()
        val data = apiGet(url).parseAs<LatestEpisodesResponse>(jsonInstance)
        val animes = data.episodes
            .distinctBy { it.slug }
            .map(::latestToSAnime)
        return AnimesPage(
            animes = animes,
            hasNextPage = data.page < data.totalPages,
        )
    }

    // =============================== Search ===============================

    override fun getFilterList(): AnimeFilterList = OpenAnimeFilters.getFilterList()

    override suspend fun getSearchAnime(
        page: Int,
        query: String,
        filters: AnimeFilterList,
    ): AnimesPage {
        val trimmed = query.trim()

        extractSlugFromUrl(trimmed)?.let { slug ->
            val detail = apiGet("$API_BASE/anime/$slug").parseAs<AnimeDetailDto>(jsonInstance)
            return AnimesPage(listOf(detailToSAnime(detail)), hasNextPage = false)
        }

        if (trimmed.isNotEmpty()) {
            val url = "$API_BASE/anime/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", trimmed)
                .build()
                .toString()
            val results = apiGet(url).parseAs<List<AnimeSummaryDto>>(jsonInstance)
            return AnimesPage(
                animes = results.map(::summaryToSAnime),
                hasNextPage = false,
            )
        }

        val params = OpenAnimeFilters.parse(filters)
        val url = "$API_BASE/anime".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("keywords", params.keywords.joinToString(","))
            .addQueryParameter("score", params.score)
            .addQueryParameter("date", params.date)
            .addQueryParameter("sort", params.sort)
            .apply {
                if (params.filterMode == "or") addQueryParameter("filter", "or")
                if (params.type != "all") addQueryParameter("type", params.type)
                if (params.studio.isNotEmpty()) addQueryParameter("studio", params.studio)
            }
            .build()
            .toString()
        val data = apiGet(url).parseAs<AnimeListResponse>(jsonInstance)
        return AnimesPage(
            animes = data.animes.map(::summaryToSAnime),
            hasNextPage = data.page < data.totalPages,
        )
    }

    // =========================== Details & Seasons =========================

    override suspend fun fetchAnimeSeasonUpdate(
        anime: SAnime,
        seasons: List<SAnime>,
        fetchDetails: Boolean,
        fetchSeasons: Boolean,
    ): SAnimeSeasonUpdate {
        if (!fetchDetails && !fetchSeasons) return SAnimeSeasonUpdate(anime, seasons)
        val slug = parseAnimeSlug(anime.url)
        val detail = apiGet("$API_BASE/anime/$slug").parseAs<AnimeDetailDto>(jsonInstance)
        val updatedAnime = if (fetchDetails) detailToSAnime(detail) else anime
        val updatedSeasons = if (fetchSeasons) parseSeasons(detail) else seasons
        return SAnimeSeasonUpdate(updatedAnime, updatedSeasons)
    }

    private fun parseSeasons(detail: AnimeDetailDto): List<SAnime> {
        val valid = detail.seasons.filter { (it.seasonNumber ?: -1) >= 0 }
        val filtered = if (valid.any { it.hasEpisode == true }) {
            valid.filter { it.hasEpisode == true }
        } else {
            valid
        }
        return filtered
            .sortedBy { it.seasonNumber }
            .map { season ->
                val seasonNum = season.seasonNumber ?: 1
                SAnime.create().apply {
                    url = "/anime/${detail.slug}/season/$seasonNum"
                    title = season.name?.takeIf { it.isNotBlank() } ?: "$seasonNum. Sezon"
                    thumbnail_url = season.poster ?: detail.pictures?.avatar
                    background_url = detail.pictures?.banner
                    description = season.overview?.takeIf { it.isNotBlank() } ?: detail.summary
                    fetch_type = FetchType.Episodes
                    season_number = seasonNum.toDouble()
                    status = if (detail.inProduction == true) SAnime.ONGOING else SAnime.COMPLETED
                    genre = (detail.genres.ifEmpty { detail.genresEnglish }).joinToString(", ").ifBlank { null }
                    author = detail.productionCompanies.mapNotNull { it.name }.joinToString(", ").ifBlank { null }
                }
            }
    }

    // =========================== Details & Episodes ========================

    override suspend fun fetchAnimeUpdate(
        anime: SAnime,
        episodes: List<SEpisode>,
        fetchDetails: Boolean,
        fetchEpisodes: Boolean,
    ): SAnimeUpdate {
        val seasonMatch = SEASON_URL_REGEX.find(anime.url)
        if (seasonMatch != null) {
            val slug = seasonMatch.groupValues[1]
            val seasonNum = seasonMatch.groupValues[2].toInt()
            val seasonResp = if (fetchEpisodes) fetchSeasonEpisodes(slug, seasonNum) else null

            val updatedAnime = if (fetchDetails) {
                val detail = apiGet("$API_BASE/anime/$slug").parseAs<AnimeDetailDto>(jsonInstance)
                val seasonMeta = detail.seasons.firstOrNull { it.seasonNumber == seasonNum }
                detailToSAnime(detail).apply {
                    url = anime.url
                    fetch_type = FetchType.Episodes
                    season_number = seasonNum.toDouble()
                    title = seasonMeta?.name?.takeIf { it.isNotBlank() } ?: "$seasonNum. Sezon"
                    thumbnail_url = seasonMeta?.poster ?: detail.pictures?.avatar
                    description = seasonMeta?.overview?.takeIf { it.isNotBlank() } ?: detail.summary
                }
            } else {
                anime
            }

            val updatedEpisodes = if (fetchEpisodes && seasonResp != null) {
                parseSeasonEpisodes(slug, seasonNum, seasonResp)
            } else {
                episodes
            }
            return SAnimeUpdate(updatedAnime, updatedEpisodes)
        }

        val slug = parseAnimeSlug(anime.url)
        val detail = if (fetchDetails) {
            apiGet("$API_BASE/anime/$slug").parseAs<AnimeDetailDto>(jsonInstance)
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

        val updatedEpisodes = if (fetchEpisodes) {
            val movieResp = fetchSeasonEpisodes(slug, 1)
            val hasUpload = movieResp.seasonData?.episodes?.any { !it.processing && it.files.isNotEmpty() } == true
            if (hasUpload) {
                val movieTitle = pickTitle(
                    turkish = detail?.turkish ?: movieResp.animeMeta?.turkish,
                    english = detail?.english ?: movieResp.animeMeta?.english,
                    romaji = detail?.romaji ?: movieResp.animeMeta?.romaji,
                    original = detail?.originalName ?: movieResp.animeMeta?.originalName,
                    japanese = detail?.japanese ?: movieResp.animeMeta?.japanese,
                    fallback = slug,
                )
                listOf(
                    SEpisode.create().apply {
                        url = "/anime/$slug/season/1/episode/1"
                        name = movieTitle
                        episode_number = 1f
                        date_upload = parseDate(detail?.firstAirDate)
                        preview_url = detail?.pictures?.banner ?: movieResp.animeMeta?.pictures?.banner
                        summary = detail?.summary ?: movieResp.animeMeta?.summary
                    },
                )
            } else {
                emptyList()
            }
        } else {
            episodes
        }
        return SAnimeUpdate(updatedAnime, updatedEpisodes)
    }

    private fun parseSeasonEpisodes(
        slug: String,
        seasonNum: Int,
        resp: SeasonEpisodesResponse,
    ): List<SEpisode> {
        val seasonData = resp.seasonData ?: return emptyList()
        val staticByNumber = seasonData.static
            .filter { it.episodeNumber != null }
            .associateBy { it.episodeNumber!! }

        val episodeNumbers = seasonData.episodes
            .filter { !it.processing && it.files.isNotEmpty() }
            .mapNotNull { it.episodeNumber }
            .distinct()
            .sortedDescending()

        return episodeNumbers.map { epNum ->
            val meta = staticByNumber[epNum]
            val epTitle = meta?.name?.takeIf { it.isNotBlank() }
            SEpisode.create().apply {
                url = "/anime/$slug/season/$seasonNum/episode/$epNum"
                episode_number = epNum.toFloat()
                name = if (epTitle != null) "Bölüm $epNum - $epTitle" else "Bölüm $epNum"
                date_upload = parseDate(meta?.airDate)
                summary = meta?.summary?.takeIf { it.isNotBlank() }
                preview_url = meta?.avatar
            }
        }
    }

    // ========================== Hosters & Videos ===========================

    override suspend fun fetchHosterList(episode: SEpisode): List<Hoster> {
        val (slug, seasonNum, epNum) = parseEpisodeUrl(episode.url)
        val seasonResp = getSeasonEpisodesCached(slug, seasonNum)
        val cdnHost = getCdnHost()
        val seasonData = seasonResp.seasonData ?: return emptyList()

        val staticMeta = seasonData.static.firstOrNull { it.episodeNumber == epNum }
        val timestamps = buildTimestamps(staticMeta?.skiptimes)

        val uploads = seasonData.episodes
            .filter { upload ->
                !upload.processing &&
                    upload.files.isNotEmpty() &&
                    (upload.episodeNumber == epNum || (seasonData.type == "movie" && upload.episodeNumber == null))
            }

        val mergedByFansub = linkedMapOf<String, Pair<String, MutableList<EpisodeFileDto>>>()
        for (upload in uploads) {
            val fid = upload.fansub?.id ?: upload.fansub?.secureName ?: "unknown"
            val fname = upload.fansub?.name?.takeIf { it.isNotBlank() } ?: "Bilinmeyen Fansub"
            val entry = mergedByFansub.getOrPut(fid) { fname to mutableListOf() }
            for (file in upload.files) {
                val fileName = file.file?.takeIf { it.isNotBlank() } ?: continue
                if (entry.second.none { it.file == fileName }) {
                    entry.second.add(file)
                }
            }
        }

        val hosters = mergedByFansub.mapNotNull { (fid, pair) ->
            val (fname, files) = pair
            val videos = buildVideos(slug, seasonNum, cdnHost, fname, files, timestamps)
            if (videos.isEmpty()) return@mapNotNull null
            Hoster(
                hosterUrl = "$baseUrl/anime/$slug/$seasonNum/$epNum",
                hosterName = fname,
                videoList = videos,
                internalData = "$slug|$seasonNum|$epNum|$fid",
            )
        }

        return hosters.sortHosters()
    }

    override suspend fun fetchVideoList(hoster: Hoster): List<Video> {
        val parts = hoster.internalData.split("|")
        if (parts.size < 4) return hoster.videoList.orEmpty()
        val slug = parts[0]
        val seasonNum = parts[1].toIntOrNull() ?: return hoster.videoList.orEmpty()
        val epNum = parts[2].toIntOrNull() ?: return hoster.videoList.orEmpty()
        val fansubId = parts[3]

        val url = "$API_BASE/anime/$slug/season/$seasonNum/episode/$epNum".toHttpUrl().newBuilder()
            .addQueryParameter("fansub", fansubId)
            .build()
            .toString()
        val resp = apiGet(url).parseAs<EpisodeDetailResponse>(jsonInstance)
        val data = resp.episodeData ?: return emptyList()
        val cdnHost = getCdnHost()
        val timestamps = buildTimestamps(data.skiptimes)
        val fname = data.fansub?.name?.takeIf { it.isNotBlank() } ?: hoster.hosterName
        return buildVideos(slug, seasonNum, cdnHost, fname, data.files, timestamps)
    }

    private fun buildVideos(
        slug: String,
        seasonNum: Int,
        cdnHost: String,
        fansubName: String,
        files: List<EpisodeFileDto>,
        timestamps: List<TimeStamp>,
    ): List<Video> {
        val prefRes = preferredQuality.toIntOrNull()
        val videos = files.mapNotNull { dto ->
            val filePath = dto.file?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val isHls = dto.format.equals("hls", ignoreCase = true) || filePath.substringBefore("?").endsWith(".m3u8", ignoreCase = true)
            val streamUrl = if (isHls) {
                "$HLS_BASE$slug/$seasonNum/$filePath"
            } else {
                "$cdnHost/animes/$slug/$seasonNum/$filePath"
            }
            val res = dto.resolution ?: parseResolutionFromFilename(filePath)
            val label = buildString {
                append(fansubName)
                if (res != null) append(" - ${res}p")
                if (isHls) append(" (HLS)")
            }
            Video(
                videoUrl = streamUrl,
                videoTitle = label,
                resolution = res,
                headers = videoHeaders,
                preferred = prefRes != null && res == prefRes,
                timestamps = timestamps,
            )
        }
        return videos.sortVideos()
    }

    override fun List<Video>.sortVideos(): List<Video> {
        val prefRes = preferredQuality.toIntOrNull()
        return sortedWith(
            compareByDescending<Video> { it.preferred || (prefRes != null && it.resolution == prefRes) }
                .thenByDescending { it.resolution ?: 0 },
        )
    }

    override fun List<Hoster>.sortHosters(): List<Hoster> {
        val pref = preferredFansub.trim()
        if (pref.isEmpty()) return this
        return sortedByDescending { it.hosterName.contains(pref, ignoreCase = true) }
    }

    private fun buildTimestamps(skiptimes: SkipTimesDto?): List<TimeStamp> {
        if (skiptimes == null) return emptyList()
        return buildList {
            skiptimes.intro?.let { intro ->
                val start = intro.start
                val end = intro.end
                if (start != null && end != null && end > start) {
                    add(TimeStamp(start = start, end = end, name = "Opening", type = ChapterType.Opening))
                }
            }
            skiptimes.outro?.let { outro ->
                val start = outro.start
                val end = outro.end
                if (start != null && end != null && end > start) {
                    add(TimeStamp(start = start, end = end, name = "Ending", type = ChapterType.Ending))
                }
            }
        }
    }

    // ============================= URL Overrides ===========================

    override fun getAnimeUrl(anime: SAnime): String {
        val seasonMatch = SEASON_URL_REGEX.find(anime.url)
        if (seasonMatch != null) {
            return "$baseUrl/anime/${seasonMatch.groupValues[1]}/${seasonMatch.groupValues[2]}"
        }
        val slug = parseAnimeSlug(anime.url)
        return "$baseUrl/anime/$slug"
    }

    override fun getEpisodeUrl(episode: SEpisode): String {
        val match = EPISODE_URL_REGEX.find(episode.url) ?: return super.getEpisodeUrl(episode)
        return "$baseUrl/anime/${match.groupValues[1]}/${match.groupValues[2]}/${match.groupValues[3]}"
    }

    // ============================= Preferences =============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addListPreference(
            key = PREF_QUALITY_KEY,
            default = PREF_QUALITY_DEFAULT,
            title = "Tercih edilen kalite",
            summary = "%s",
            entries = QUALITY_LIST,
            entryValues = QUALITY_LIST,
        )
        screen.addListPreference(
            key = PREF_TITLE_LANG_KEY,
            default = PREF_TITLE_LANG_DEFAULT,
            title = "Başlık dili",
            summary = "%s",
            entries = listOf("İngilizce", "Türkçe", "Romaji"),
            entryValues = listOf("english", "turkish", "romaji"),
        )
        screen.addEditTextPreference(
            key = PREF_FANSUB_KEY,
            default = "",
            title = "Tercih edilen fansub",
            summary = "Öncelik verilecek fansub adı (boş bırakılabilir)",
            dialogMessage = "Örn: AoiSubs, AniSekai",
        )
    }

    // ============================ Mappers & Helpers ========================

    private fun summaryToSAnime(dto: AnimeSummaryDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = pickTitle(dto.turkish, dto.english, dto.romaji, dto.originalName, dto.japanese, dto.slug)
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        description = dto.summary
        fetch_type = if (dto.type == "movie") FetchType.Episodes else FetchType.Seasons
    }

    private fun latestToSAnime(dto: LatestEpisodeDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = pickTitle(dto.turkish, dto.english, dto.romaji, dto.originalName, dto.japanese, dto.slug)
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        fetch_type = if (dto.type == "movie") FetchType.Episodes else FetchType.Seasons
    }

    private fun detailToSAnime(dto: AnimeDetailDto): SAnime = SAnime.create().apply {
        url = "/anime/${dto.slug}"
        title = pickTitle(dto.turkish, dto.english, dto.romaji, dto.originalName, dto.japanese, dto.slug)
        thumbnail_url = dto.pictures?.avatar
        background_url = dto.pictures?.banner
        description = buildString {
            dto.summary?.takeIf { it.isNotBlank() }?.let { append(it) }
            val extras = buildList {
                dto.tmdbScore?.takeIf { it > 0.0 }?.let { add("TMDB: ${"%.1f".format(Locale.US, it)}/10") }
                dto.ageRating?.takeIf { it.isNotBlank() }?.let { add("Yaş: $it") }
            }
            if (extras.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append(extras.joinToString(" | "))
            }
        }.ifBlank { null }
        genre = (dto.genres.ifEmpty { dto.genresEnglish }).joinToString(", ").ifBlank { null }
        author = dto.productionCompanies.mapNotNull { it.name }.joinToString(", ").ifBlank { null }
        status = if (dto.inProduction == true) SAnime.ONGOING else SAnime.COMPLETED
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
        val candidates = when (preferredTitleLang) {
            "turkish" -> listOf(turkish, english, romaji, original, japanese)
            "romaji" -> listOf(romaji, english, turkish, original, japanese)
            else -> listOf(english, turkish, romaji, original, japanese)
        }
        return candidates.firstOrNull { !it.isNullOrBlank() }?.trim() ?: fallback
    }

    private fun parseAnimeSlug(url: String): String {
        val clean = url.removePrefix(baseUrl).substringBefore("?").substringBefore("#").trim('/')
        val segments = clean.split("/")
        return if (segments.firstOrNull() == "anime" && segments.size >= 2) segments[1] else segments.first()
    }

    private fun extractSlugFromUrl(query: String): String? {
        val httpUrl = query.toHttpUrlOrNull() ?: return null
        if (!httpUrl.host.endsWith("openani.me")) return null
        val segments = httpUrl.pathSegments.filter { it.isNotBlank() }
        return when {
            segments.firstOrNull() == "anime" && segments.size >= 2 -> segments[1]
            segments.size == 1 -> segments[0]
            else -> null
        }
    }

    private fun parseEpisodeUrl(url: String): Triple<String, Int, Int> {
        val match = EPISODE_URL_REGEX.find(url)
            ?: throw IOException("Geçersiz bölüm URL'si: $url")
        return Triple(match.groupValues[1], match.groupValues[2].toInt(), match.groupValues[3].toInt())
    }

    private fun parseResolutionFromFilename(fileName: String): Int? = RESOLUTION_REGEX.find(fileName)?.groupValues?.getOrNull(1)?.toIntOrNull()

    private fun parseDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return try {
            synchronized(DATE_FORMAT) { DATE_FORMAT.parse(raw)?.time ?: 0L }
        } catch (_: Exception) {
            0L
        }
    }

    // ========================== API, Auth & CDN ============================

    private suspend fun getSeasonEpisodesCached(slug: String, seasonNum: Int): SeasonEpisodesResponse {
        val key = "$slug/$seasonNum"
        synchronized(seasonCache) {
            seasonCache[key]?.let { return it }
        }
        return fetchSeasonEpisodes(slug, seasonNum)
    }

    private suspend fun fetchSeasonEpisodes(slug: String, seasonNum: Int): SeasonEpisodesResponse {
        val url = "$API_BASE/anime/$slug/season/$seasonNum/episodes"
        val resp = apiGet(url).parseAs<SeasonEpisodesResponse>(jsonInstance)
        synchronized(seasonCache) {
            seasonCache["$slug/$seasonNum"] = resp
        }
        return resp
    }

    private suspend fun getSession(forceRefresh: Boolean = false): String = sessionMutex.withLock {
        val now = System.currentTimeMillis()
        val current = cachedSessionId
        if (!forceRefresh && current != null && now < sessionExpiresAt) {
            return current
        }
        val body = SessionInitRequest(cr = UUID.randomUUID().toString()).toJsonRequestBody(jsonInstance)
        val request = Request.Builder()
            .url("$API_BASE/session/init")
            .post(body)
            .headers(headers)
            .build()
        val sessionId = client.newCall(request).await().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Oturum başlatılamadı: HTTP ${response.code}")
            }
            response.parseAs<SessionInitResponse>(jsonInstance).sessionId
        }
        cachedSessionId = sessionId
        sessionExpiresAt = now + SESSION_TTL_MS
        sessionId
    }

    private suspend fun apiGet(url: String): String {
        var sessionRefreshed = false
        var needsSessionRefresh = false
        var lastError: IOException? = null
        for (attempt in 0 until 3) {
            try {
                val sid = getSession(forceRefresh = needsSessionRefresh)
                needsSessionRefresh = false
                val token = buildGatewayToken(sid)
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .headers(headers)
                    .header("Gateway-Token", token)
                    .build()
                client.newCall(request).await().use { response ->
                    if (response.isSuccessful) {
                        return response.body.string()
                    }
                    if (response.code in listOf(400, 401, 403) && !sessionRefreshed) {
                        sessionRefreshed = true
                        needsSessionRefresh = true
                        return@use
                    }
                    throw IOException("API hatası (HTTP ${response.code}): $url")
                }
            } catch (e: IOException) {
                lastError = e
                if (attempt < 2) delay(400L * (attempt + 1))
            }
        }
        throw lastError ?: IOException("API isteği başarısız: $url")
    }

    private suspend fun getCdnHost(): String = cdnMutex.withLock {
        val now = System.currentTimeMillis()
        val current = cachedCdnHost
        if (current != null && now < cdnExpiresAt) {
            return current
        }
        val fetched = try {
            val request = Request.Builder()
                .url("$baseUrl/")
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html")
                .build()
            client.newCall(request).await().use { response ->
                if (response.isSuccessful) {
                    CDN_HOST_REGEX.find(response.body.string())?.groupValues?.getOrNull(1)?.trimEnd('/')
                } else {
                    null
                }
            }
        } catch (_: IOException) {
            null
        }
        val host = fetched ?: DEFAULT_CDN_HOST
        cachedCdnHost = host
        cdnExpiresAt = now + CDN_TTL_MS
        host
    }

    private fun buildGatewayToken(sessionId: String): String {
        val timestamp = synchronized(ISO_FORMAT) { ISO_FORMAT.format(Date()) }
        val message = "$sessionId:$timestamp:$TOKEN_HOST"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(TOKEN_KEY_BYTES, "HmacSHA256"))
        val hmacHex = mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val payload = GatewayTokenPayload(
            sessionId = sessionId,
            timestamp = timestamp,
            hostname = TOKEN_HOST,
            hmac = hmacHex,
        ).toJsonString(jsonInstance)
        return Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    companion object {
        private const val API_BASE = "https://api.openani.me"
        private const val HLS_BASE = "https://aq--flora-best.constuser.xyz/animes/"
        private const val DEFAULT_CDN_HOST = "https://de2---vn-t9g4tsan-5qcl.yeshi.eu.org"
        private const val TOKEN_HOST = "openani.me"
        private val TOKEN_KEY_BYTES = "pvxFURPt1O76RX9yoPPE4R2AHgkh".toByteArray(Charsets.UTF_8)
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val SESSION_TTL_MS = TimeUnit.MINUTES.toMillis(5)
        private val CDN_TTL_MS = TimeUnit.MINUTES.toMillis(10)
        private const val MAX_SEASON_CACHE = 10

        private const val PREF_QUALITY_KEY = "pref_quality"
        private const val PREF_QUALITY_DEFAULT = "1080"
        private val QUALITY_LIST = listOf("2160", "1080", "720", "480", "360")

        private const val PREF_TITLE_LANG_KEY = "pref_title_lang"
        private const val PREF_TITLE_LANG_DEFAULT = "english"
        private const val PREF_FANSUB_KEY = "pref_fansub"

        private val SEASON_URL_REGEX = Regex("""^/anime/([^/]+)/season/(\d+)$""")
        private val EPISODE_URL_REGEX = Regex("""^/anime/([^/]+)/season/(\d+)/episode/(\d+)$""")
        private val RESOLUTION_REGEX = Regex("""-(\d{3,4})p\.""")
        private val CDN_HOST_REGEX = Regex("""random_cdn_host\s*:\s*"(https://[^"]+)"""")

        private val ISO_FORMAT = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        private val DATE_FORMAT = SimpleDateFormat("dd.MM.yyyy", Locale.US)
    }
}
