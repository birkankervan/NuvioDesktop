package com.nuvio.app.features.search

import com.nuvio.app.features.collection.CollectionSource
import com.nuvio.app.features.collection.TmdbCollectionFilters
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSort
import com.nuvio.app.features.collection.TmdbCollectionSourceResolver
import com.nuvio.app.features.collection.TmdbCollectionSourceType
import com.nuvio.app.features.home.MetaPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class ExploreMode { BROWSE, TOP, RANDOM }

enum class ExploreSpecial { EROTIC, KIDS }

data class ExploreFilters(
    val mediaType: TmdbCollectionMediaType = TmdbCollectionMediaType.MOVIE,
    val genreIds: Set<Int> = emptySet(),
    val special: ExploreSpecial? = null,
    val ratingMin: Int? = null,
    val ratingMax: Int? = null,
    val mode: ExploreMode = ExploreMode.BROWSE,
)

data class ExploreUiState(
    val filters: ExploreFilters = ExploreFilters(),
    val genres: Map<Int, String> = emptyMap(),
    val items: List<MetaPreview> = emptyList(),
    val isLoading: Boolean = false,
    val nextPage: Int? = null,
    val failed: Boolean = false,
)

internal val EXPLORE_MIN_RATINGS = listOf(5, 6, 7, 8)
internal val EXPLORE_MAX_RATINGS = listOf(6, 7, 8, 9)

// Same TMDB keyword set as the webOS Keşfet+ "Erotik" chip: erotic, softcore,
// erotic movie, erotic thriller, sensuality, eroticism, nymphomaniac, bdsm,
// unsimulated sex. The generic "sex" keyword is left out as noise.
private const val EROTIC_KEYWORDS = "256466|190370|155477|302868|298666|1664|9838|158713|282903"
private const val EROTIC_MIN_VOTES = 20
private const val DEFAULT_MIN_VOTES = 100
private const val ANIMATION_GENRE = 16
private const val KIDS_MOVIE_GENRE = 10751
private const val KIDS_TV_GENRE = 10762
private const val RANDOM_PAGE_CAP = 20

/** Genre ids the chip row offers: TV hides "Kids" because the Çocuk chip covers it. */
internal fun exploreGenreChoices(genres: Map<Int, String>, mediaType: TmdbCollectionMediaType): Map<Int, String> =
    if (mediaType == TmdbCollectionMediaType.TV) genres - KIDS_TV_GENRE else genres

internal fun exploreSource(filters: ExploreFilters): CollectionSource {
    val genreIds = buildList {
        addAll(filters.genreIds.sorted())
        if (filters.special == ExploreSpecial.KIDS) {
            add(if (filters.mediaType == TmdbCollectionMediaType.TV) KIDS_TV_GENRE else KIDS_MOVIE_GENRE)
        }
    }
    val erotic = filters.special == ExploreSpecial.EROTIC
    return CollectionSource(
        provider = "tmdb",
        tmdbSourceType = TmdbCollectionSourceType.DISCOVER.name,
        mediaType = filters.mediaType.value,
        sortBy = if (filters.mode == ExploreMode.TOP) {
            TmdbCollectionSort.VOTE_COUNT_DESC.value
        } else {
            TmdbCollectionSort.POPULAR_DESC.value
        },
        filters = TmdbCollectionFilters(
            withGenres = genreIds.distinct().joinToString(",").ifBlank { null },
            // Series tagged erotic are mostly adult anime; keep live action.
            withoutGenres = if (erotic) ANIMATION_GENRE.toString() else null,
            withKeywords = if (erotic) EROTIC_KEYWORDS else null,
            voteAverageGte = filters.ratingMin?.toDouble(),
            voteAverageLte = filters.ratingMax?.toDouble(),
            voteCountGte = if (erotic) EROTIC_MIN_VOTES else DEFAULT_MIN_VOTES,
        ),
    )
}

/** Keeps the range possible: a new bound that crosses the other one clears it. */
internal fun ExploreFilters.withRating(min: Int?, max: Int?, changedMin: Boolean): ExploreFilters =
    if (min != null && max != null && min >= max) {
        if (changedMin) copy(ratingMin = min, ratingMax = null) else copy(ratingMin = null, ratingMax = max)
    } else {
        copy(ratingMin = min, ratingMax = max)
    }

object ExploreRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(ExploreUiState())
    val uiState: StateFlow<ExploreUiState> = _uiState.asStateFlow()
    private var loadJob: Job? = null
    private var genresFor: TmdbCollectionMediaType? = null

    fun ensureLoaded() {
        if (_uiState.value.items.isEmpty() && !_uiState.value.isLoading) reload()
    }

    fun setMediaType(mediaType: TmdbCollectionMediaType) = applyFilters {
        // Genre ids differ between movie and TV lists.
        copy(mediaType = mediaType, genreIds = emptySet())
    }

    fun toggleGenre(id: Int) = applyFilters {
        copy(genreIds = if (id in genreIds) genreIds - id else genreIds + id)
    }

    fun toggleSpecial(special: ExploreSpecial) = applyFilters {
        copy(special = if (this.special == special) null else special)
    }

    fun setRatingMin(value: Int?) = applyFilters { withRating(value, ratingMax, changedMin = true) }

    fun setRatingMax(value: Int?) = applyFilters { withRating(ratingMin, value, changedMin = false) }

    fun setMode(mode: ExploreMode) = applyFilters { copy(mode = mode) }

    fun shuffle() = reload()

    fun loadMore() {
        val state = _uiState.value
        val page = state.nextPage ?: return
        if (state.isLoading || state.filters.mode == ExploreMode.RANDOM) return
        load(state.filters, page, append = true)
    }

    private fun applyFilters(change: ExploreFilters.() -> ExploreFilters) {
        val next = _uiState.value.filters.change()
        if (next == _uiState.value.filters) return
        _uiState.update { it.copy(filters = next) }
        reload()
    }

    private fun reload() {
        val filters = _uiState.value.filters
        if (genresFor != filters.mediaType) {
            genresFor = filters.mediaType
            scope.launch {
                val genres = runCatching { TmdbCollectionSourceResolver.genres(filters.mediaType) }.getOrDefault(emptyMap())
                if (genres.isEmpty()) genresFor = null
                if (_uiState.value.filters.mediaType == filters.mediaType) {
                    _uiState.update { it.copy(genres = genres) }
                }
            }
        }
        load(filters, page = 1, append = false)
    }

    private fun load(filters: ExploreFilters, page: Int, append: Boolean) {
        loadJob?.cancel()
        _uiState.update {
            it.copy(isLoading = true, failed = false, items = if (append) it.items else emptyList())
        }
        loadJob = scope.launch {
            val source = exploreSource(filters)
            val result = runCatching {
                if (filters.mode == ExploreMode.RANDOM) {
                    // ponytail: random page in the first 20; narrow filters fall back to page 1.
                    val randomPage = TmdbCollectionSourceResolver.resolve(source, Random.nextInt(1, RANDOM_PAGE_CAP + 1))
                    val picked = randomPage.takeIf { it.items.isNotEmpty() } ?: TmdbCollectionSourceResolver.resolve(source, 1)
                    picked.copy(items = picked.items.shuffled(), nextSkip = null)
                } else {
                    TmdbCollectionSourceResolver.resolve(source, page)
                }
            }
            // A cancelled load (new filters or shuffle) must not touch the state.
            if (!isActive || _uiState.value.filters != filters) return@launch
            result.onSuccess { catalog ->
                _uiState.update {
                    it.copy(
                        items = if (append) (it.items + catalog.items).distinctBy { item -> item.id } else catalog.items,
                        nextPage = catalog.nextSkip,
                        isLoading = false,
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoading = false, failed = true, nextPage = null) }
            }
        }
    }
}
