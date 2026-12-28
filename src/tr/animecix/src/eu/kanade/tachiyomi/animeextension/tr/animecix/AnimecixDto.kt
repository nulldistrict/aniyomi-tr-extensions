package eu.kanade.tachiyomi.animeextension.tr.animecix

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AnimecixHomepageResponse(
    val lists: List<AnimecixListDto> = emptyList(),
)

@Serializable
data class AnimecixListDto(
    val name: String = "",
    val items: List<AnimecixTitleDto> = emptyList(),
)

@Serializable
data class AnimecixSearchResponse(
    val results: List<AnimecixTitleDto> = emptyList(),
)

@Serializable
data class AnimecixLastEpisodesResponse(
    @SerialName("current_page") val currentPage: Int = 1,
    @SerialName("last_page") val lastPage: Int = 1,
    val data: List<AnimecixLastEpisodeDto> = emptyList(),
)

@Serializable
data class AnimecixLastEpisodeDto(
    @SerialName("title_id") val titleId: Int,
    @SerialName("title_name") val titleName: String = "",
    @SerialName("title_poster") val titlePoster: String? = null,
    @SerialName("title_type") val titleType: String? = null,
)

@Serializable
data class AnimecixTitleDetailResponse(
    val title: AnimecixTitleDto,
)

@Serializable
data class AnimecixTitleDto(
    val id: Int,
    val name: String = "",
    @SerialName("name_english") val nameEnglish: String? = null,
    @SerialName("name_romanji") val nameRomanji: String? = null,
    @SerialName("title_type") val titleType: String? = null,
    val description: String? = null,
    val poster: String? = null,
    val year: Int? = null,
    @SerialName("season_count") val seasonCount: Int = 0,
    val genres: List<AnimecixGenreDto> = emptyList(),
    val seasons: List<AnimecixSeasonDto> = emptyList(),
)

@Serializable
data class AnimecixGenreDto(
    val name: String = "",
    @SerialName("display_name") val displayName: String? = null,
)

@Serializable
data class AnimecixSeasonDto(
    val number: Int = 1,
    @SerialName("episode_count") val episodeCount: Int = 0,
)

@Serializable
data class AnimecixEpisodeVideoDto(
    val id: Int = 0,
    val name: String = "",
    val extra: String? = null,
    val url: String = "",
    val quality: String? = null,
    val language: String? = null,
    val category: String? = null,
    val approved: Boolean = true,
)

@Serializable
data class TauVideoResponse(
    val urls: List<TauVideoUrlDto> = emptyList(),
)

@Serializable
data class TauVideoUrlDto(
    val label: String = "",
    val url: String = "",
)
