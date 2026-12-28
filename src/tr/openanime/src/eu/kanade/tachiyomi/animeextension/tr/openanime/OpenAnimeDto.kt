package eu.kanade.tachiyomi.animeextension.tr.openanime

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SessionInitRequest(
    val cr: String,
)

@Serializable
data class SessionInitResponse(
    val sessionId: String,
)

@Serializable
data class GatewayTokenPayload(
    @SerialName("session_id") val sessionId: String,
    val timestamp: String,
    val hostname: String,
    val hmac: String,
)

@Serializable
data class AnimeListResponse(
    val animes: List<AnimeSummaryDto> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
)

@Serializable
data class LatestEpisodesResponse(
    val episodes: List<LatestEpisodeDto> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
)

@Serializable
data class PicturesDto(
    val avatar: String? = null,
    val banner: String? = null,
)

@Serializable
data class AnimeSummaryDto(
    val id: String? = null,
    val type: String? = null,
    val slug: String,
    val english: String? = null,
    val turkish: String? = null,
    val romaji: String? = null,
    val originalName: String? = null,
    val japanese: String? = null,
    val pictures: PicturesDto? = null,
    val summary: String? = null,
    val tmdbScore: Double? = null,
)

@Serializable
data class LatestEpisodeDto(
    val type: String? = null,
    val slug: String,
    val english: String? = null,
    val turkish: String? = null,
    val romaji: String? = null,
    val originalName: String? = null,
    val japanese: String? = null,
    val pictures: PicturesDto? = null,
    val episode: Int? = null,
    val season: Int? = null,
    val createdAt: Long? = null,
)

@Serializable
data class ProductionCompanyDto(
    val name: String? = null,
)

@Serializable
data class SeasonSummaryDto(
    val name: String? = null,
    @SerialName("season_number") val seasonNumber: Int? = null,
    val poster: String? = null,
    val overview: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("episode_count") val episodeCount: Int? = null,
    val hasEpisode: Boolean? = null,
)

@Serializable
data class AnimeDetailDto(
    val id: String? = null,
    val type: String? = null,
    val slug: String,
    val english: String? = null,
    val turkish: String? = null,
    val romaji: String? = null,
    val originalName: String? = null,
    val japanese: String? = null,
    val pictures: PicturesDto? = null,
    val summary: String? = null,
    val genres: List<String> = emptyList(),
    val genresEnglish: List<String> = emptyList(),
    val productionCompanies: List<ProductionCompanyDto> = emptyList(),
    val inProduction: Boolean? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    val tmdbScore: Double? = null,
    val ageRating: String? = null,
    val seasons: List<SeasonSummaryDto> = emptyList(),
)

@Serializable
data class SeasonEpisodesResponse(
    val animeMeta: AnimeSummaryDto? = null,
    val seasonData: SeasonDataDto? = null,
    val fansubs: List<FansubDto> = emptyList(),
)

@Serializable
data class SeasonDataDto(
    val type: String? = null,
    val name: String? = null,
    @SerialName("season_number") val seasonNumber: Int? = null,
    val overview: String? = null,
    val poster: String? = null,
    @SerialName("air_date") val airDate: String? = null,
    @SerialName("episode_count") val episodeCount: Int? = null,
    val episodes: List<EpisodeUploadDto> = emptyList(),
    val static: List<EpisodeStaticDto> = emptyList(),
)

@Serializable
data class EpisodeStaticDto(
    val episodeNumber: Int? = null,
    val name: String? = null,
    val summary: String? = null,
    val avatar: String? = null,
    val airDate: String? = null,
    val skiptimes: SkipTimesDto? = null,
)

@Serializable
data class EpisodeUploadDto(
    val episodeNumber: Int? = null,
    val fansub: FansubDto? = null,
    val processing: Boolean = false,
    val resolutions: List<Int> = emptyList(),
    val files: List<EpisodeFileDto> = emptyList(),
    val createdAt: Long? = null,
)

@Serializable
data class FansubDto(
    val id: String? = null,
    val name: String? = null,
    val secureName: String? = null,
    val is4K: Boolean = false,
)

@Serializable
data class EpisodeFileDto(
    val resolution: Int? = null,
    val file: String? = null,
    val format: String? = null,
    val size: Long? = null,
)

@Serializable
data class EpisodeDetailResponse(
    val episodeData: EpisodeDetailDataDto? = null,
    val fansubs: List<FansubDto> = emptyList(),
)

@Serializable
data class EpisodeDetailDataDto(
    val episodeNumber: Int? = null,
    val fansub: FansubDto? = null,
    val processing: Boolean = false,
    val files: List<EpisodeFileDto> = emptyList(),
    val skiptimes: SkipTimesDto? = null,
)

@Serializable
data class SkipTimesDto(
    val intro: SkipTimeRangeDto? = null,
    val outro: SkipTimeRangeDto? = null,
)

@Serializable
data class SkipTimeRangeDto(
    val start: Double? = null,
    val end: Double? = null,
)
