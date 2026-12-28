package eu.kanade.tachiyomi.animeextension.tr.seicode

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SeicodeAnimeListResponse(
    val animes: List<SeicodeAnimeDto> = emptyList(),
)

@Serializable
data class SeicodeAnimeDto(
    val type: String? = null,
    val slug: String,
    val english: String? = null,
    val turkish: String? = null,
    val romaji: String? = null,
    val originalName: String? = null,
    val japanese: String? = null,
    val pictures: SeicodePicturesDto? = null,
    val summary: String? = null,
    val tmdbScore: Double? = null,
    val episodeRuntime: Int? = null,
    val numberOfEpisodes: Int? = null,
    val numberOfSeasons: Int? = null,
    val firstAirDate: String? = null,
    val lastAirDate: String? = null,
    val genres: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val productionCompanies: List<SeicodeProductionCompanyDto> = emptyList(),
    val seasons: List<SeicodeSeasonDto> = emptyList(),
)

@Serializable
data class SeicodePicturesDto(
    val avatar: String? = null,
    val banner: String? = null,
)

@Serializable
data class SeicodeProductionCompanyDto(
    val id: Int? = null,
    val name: String? = null,
    val origin_country: String? = null,
    val logo_path: String? = null,
)

@Serializable
data class SeicodeSeasonDto(
    @SerialName("season_number") val seasonNumber: Int? = null,
    val episodes: List<SeicodeEpisodeDto> = emptyList(),
)

@Serializable
data class SeicodeEpisodeDto(
    val episodeNumber: Int? = null,
    val videoLinks: Map<String, String>? = null,
)

@Serializable
data class SeicodeLatestEpisodesResponse(
    val episodes: List<SeicodeLatestEpisodeDto> = emptyList(),
    val page: Int = 1,
    val totalPages: Int = 1,
    val totalCount: Int = 0,
)

@Serializable
data class SeicodeLatestEpisodeDto(
    val type: String? = null,
    val slug: String,
    val english: String? = null,
    val pictures: SeicodePicturesDto? = null,
    val id: String? = null,
    val episode: Int? = null,
    val season: Int? = null,
    val createdAt: Long? = null,
    val episodeRuntime: Int? = null,
)
