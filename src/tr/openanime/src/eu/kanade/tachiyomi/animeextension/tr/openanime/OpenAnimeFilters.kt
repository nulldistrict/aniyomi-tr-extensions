package eu.kanade.tachiyomi.animeextension.tr.openanime

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList

object OpenAnimeFilters {

    open class SelectPairFilter(
        displayName: String,
        val options: Array<Pair<String, String>>,
    ) : AnimeFilter.Select<String>(
        displayName,
        options.map { it.first }.toTypedArray(),
    ) {
        fun toQueryValue(): String = options[state].second
    }

    class SortFilter : SelectPairFilter("Sıralama", SORT_OPTIONS)

    class TypeFilter : SelectPairFilter("Tür", TYPE_OPTIONS)

    class FilterModeFilter : SelectPairFilter("Kategori Eşleşmesi", FILTER_MODE_OPTIONS)

    class ScoreFilter : AnimeFilter.Text("Puan (örn. 7 veya 7-9)")

    class YearFilter : AnimeFilter.Text("Yıl (örn. 2024 veya 2020-2026)")

    class StudioFilter : SelectPairFilter("Stüdyo", STUDIO_OPTIONS)

    class GenreCheckBox(name: String, val values: List<String>) : AnimeFilter.CheckBox(name)

    class GenreFilter :
        AnimeFilter.Group<GenreCheckBox>(
            "Kategoriler",
            GENRES.map { (name, values) -> GenreCheckBox(name, values) },
        )

    fun getFilterList(): AnimeFilterList = AnimeFilterList(
        SortFilter(),
        TypeFilter(),
        FilterModeFilter(),
        ScoreFilter(),
        YearFilter(),
        StudioFilter(),
        GenreFilter(),
    )

    data class FilterParams(
        val sort: String = "default",
        val type: String = "all",
        val filterMode: String = "and",
        val score: String = "",
        val date: String = "",
        val studio: String = "",
        val keywords: List<String> = emptyList(),
    )

    fun parse(filters: AnimeFilterList): FilterParams {
        if (filters.isEmpty()) return FilterParams()
        val sort = filters.filterIsInstance<SortFilter>().firstOrNull()?.toQueryValue() ?: "default"
        val type = filters.filterIsInstance<TypeFilter>().firstOrNull()?.toQueryValue() ?: "all"
        val filterMode = filters.filterIsInstance<FilterModeFilter>().firstOrNull()?.toQueryValue() ?: "and"
        val score = filters.filterIsInstance<ScoreFilter>().firstOrNull()?.state?.trim().orEmpty()
        val date = filters.filterIsInstance<YearFilter>().firstOrNull()?.state?.trim().orEmpty()
        val studio = filters.filterIsInstance<StudioFilter>().firstOrNull()?.toQueryValue().orEmpty()
        val keywords = filters.filterIsInstance<GenreFilter>().firstOrNull()
            ?.state
            ?.filter { it.state }
            ?.flatMap { it.values }
            ?.distinct()
            .orEmpty()

        return FilterParams(
            sort = sort,
            type = type,
            filterMode = filterMode,
            score = score,
            date = date,
            studio = studio,
            keywords = keywords,
        )
    }

    private val SORT_OPTIONS = arrayOf(
        "Varsayılan sıralama" to "default",
        "Puan: Yüksekten düşüğe" to "score-desc",
        "Puan: Düşükten yükseğe" to "score-asc",
        "Yıl: Yeniden eskiye" to "year-desc",
        "Yıl: Eskiden yeniye" to "year-asc",
        "Ad: A–Z" to "name-asc",
        "Ad: Z–A" to "name-desc",
    )

    private val TYPE_OPTIONS = arrayOf(
        "Tümü" to "all",
        "Dizi (TV)" to "tv",
        "Film" to "movie",
    )

    private val FILTER_MODE_OPTIONS = arrayOf(
        "VE (AND)" to "and",
        "VEYA (OR)" to "or",
    )

    private val STUDIO_OPTIONS = arrayOf(
        "Tümü" to "",
        "Toei Animation" to "Toei Animation",
        "Aniplex" to "Aniplex",
        "Madhouse" to "Madhouse",
        "Studio Ghibli" to "Studio Ghibli",
        "Bones" to "Bones",
        "MAPPA" to "MAPPA",
        "Ufotable" to "Ufotable",
        "Wit Studio" to "Wit Studio",
        "Sunrise" to "Sunrise",
        "A-1 Pictures" to "A-1 Pictures",
        "Kyoto Animation" to "Kyoto Animation",
    )

    private val GENRES: List<Pair<String, List<String>>> = listOf(
        "Dram" to listOf("drama"),
        "Aksiyon" to listOf("action"),
        "Gerilim" to listOf("thriller"),
        "Komedi" to listOf("comedy"),
        "Romantik" to listOf("romance"),
        "Fantastik" to listOf("fantasy"),
        "Bilim Kurgu" to listOf("sci-fi", "science fiction", "sci-fi - fantasy"),
        "Korku" to listOf("horror"),
        "Gizem" to listOf("mystery"),
        "Tarihi" to listOf("historical", "historical fiction", "historical fantasy", "history"),
        "Büyü" to listOf("magic", "magic school"),
        "Macera" to listOf("adventure", "aksiyon - macera"),
        "Psikolojik" to listOf("psychological", "psychology"),
        "Okul" to listOf("school", "high school"),
        "Yaşamdan Kesitler" to listOf("slice of life", "yaşamdan kesitler"),
        "Isekai" to listOf("isekai", "reincarnation"),
        "Doğaüstü" to listOf("supernatural", "doğaüstü"),
        "Shounen" to listOf("shounen", "shounen ai"),
        "Seinen" to listOf("seinen"),
        "Spor" to listOf("sports", "spor"),
        "Askeri" to listOf("military", "askeri"),
        "Mecha" to listOf("mecha", "robot"),
        "Müzik" to listOf("music", "idol"),
        "Polisiye" to listOf("detective", "polisiye"),
        "Vampir" to listOf("vampire", "vampir"),
        "Dövüş Sanatları" to listOf("martial arts", "dövüş sanatları"),
        "Ecchi" to listOf("ecchi"),
        "Harem" to listOf("harem", "ters harem"),
        "Şeytan" to listOf("demon", "şeytan"),
        "Savaş - Politik" to listOf("war - politics", "savaş - politik"),
        "Uzay" to listOf("space", "uzay"),
        "Oyun" to listOf("game", "oyun"),
        "Shoujo" to listOf("shoujo"),
        "Samuray" to listOf("samurai", "samuray"),
        "Ninja" to listOf("ninja"),
        "İntikam" to listOf("revenge", "intikam"),
        "Zaman Yolculuğu" to listOf("time travel", "zaman yolculuğu"),
        "Vahşet" to listOf("gore", "kan, vahşet"),
        "Süper Güç" to listOf("super power", "special ability"),
        "İş Hayatı" to listOf("work", "iş hayatı"),
        "Zindan" to listOf("dungeon", "dungeon crawling"),
        "Ölüm" to listOf("death", "ölüm"),
        "Gizli Organizasyon" to listOf("secret organization", "gizli organizasyon"),
        "Suç" to listOf("crime", "suç"),
        "Canavar" to listOf("monster", "canavar"),
        "Yuri" to listOf("yuri"),
        "Yaoi" to listOf("yaoi"),
        "Trajedi" to listOf("tragedy", "family tragedy"),
        "Parodi" to listOf("parody", "absurd"),
        "Mitoloji" to listOf("mythology", "norse mythology"),
    )
}
