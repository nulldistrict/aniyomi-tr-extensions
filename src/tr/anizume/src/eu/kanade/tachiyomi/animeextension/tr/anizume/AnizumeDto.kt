package eu.kanade.tachiyomi.animeextension.tr.anizume

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AnizumeSearchResponse(
    val query: String = "",
    val animes: List<AnizumeSearchAnime> = emptyList(),
    val mangas: List<AnizumeSearchItem> = emptyList(),
    val films: List<AnizumeSearchItem> = emptyList(),
    val totalCount: Int = 0,
)

@Serializable
data class AnizumeSearchAnime(
    val title: String,
    val subtitle: String? = null,
    val url: String,
    val image: String? = null,
)

@Serializable
data class AnizumeSearchItem(
    val title: String,
    val subtitle: String? = null,
    val url: String,
    val image: String? = null,
)

@Serializable
data class AnizumeEpisodeSource(
    val ID: Int? = null,
    @SerialName("SourceType") val sourceType: Int? = null,
    @SerialName("SourceUrl") val sourceUrl: String? = null,
    val Name: String? = null,
    val Order: Int? = null,
    val Title: String? = null,
    @SerialName("UseAuthenticatedMediaRequests") val useAuthenticatedMediaRequests: Boolean? = null,
)
