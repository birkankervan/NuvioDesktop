package com.nuvio.app.features.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioDropdownChip
import com.nuvio.app.core.ui.NuvioDropdownOption
import com.nuvio.app.core.ui.nuvioDesktopDragScroll
import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.home.components.PosterGridRow
import com.nuvio.app.features.home.components.PosterGridSkeletonRow
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.exploreContent(
    state: ExploreUiState,
    columns: Int,
    watchedKeys: Set<String>,
    fullyWatchedSeriesKeys: Set<String>,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    item(key = "explore_header") {
        Text(
            text = stringResource(Res.string.explore_title),
            modifier = Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
    item(key = "explore_controls") { ExploreControlRow(state.filters, Modifier.padding(horizontal = 16.dp)) }
    item(key = "explore_genres") { ExploreGenreChips(state, Modifier.padding(horizontal = 16.dp)) }

    when {
        state.isLoading && state.items.isEmpty() -> items(2) {
            PosterGridSkeletonRow(columns = columns, modifier = Modifier.padding(horizontal = 16.dp))
        }

        state.items.isEmpty() -> item(key = "explore_empty") {
            HomeEmptyStateCard(
                title = stringResource(if (state.failed) Res.string.explore_failed_title else Res.string.explore_empty_title),
                message = stringResource(if (state.failed) Res.string.explore_failed_message else Res.string.explore_empty_message),
                actionLabel = if (state.failed) stringResource(Res.string.action_retry) else null,
                onActionClick = if (state.failed) ExploreRepository::shuffle else null,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        else -> items(count = (state.items.size + columns - 1) / columns) { rowIndex ->
            val first = rowIndex * columns
            PosterGridRow(
                items = state.items.subList(first, minOf(first + columns, state.items.size)),
                columns = columns,
                modifier = Modifier.padding(horizontal = 16.dp),
                watchedKeys = watchedKeys,
                fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                onPosterClick = onPosterClick,
                onPosterLongClick = onPosterLongClick,
            )
        }
    }
}

@Composable
private fun ExploreControlRow(filters: ExploreFilters, modifier: Modifier = Modifier) {
    val scrollState = rememberScrollState()
    val any = stringResource(Res.string.explore_any)
    val minTitle = stringResource(Res.string.explore_min_rating)
    val maxTitle = stringResource(Res.string.explore_max_rating)
    val modeLabels = mapOf(
        ExploreMode.BROWSE to stringResource(Res.string.explore_mode_browse),
        ExploreMode.TOP to stringResource(Res.string.explore_mode_top),
        ExploreMode.RANDOM to stringResource(Res.string.explore_mode_random),
    )
    fun ratingOptions(values: List<Int>) =
        listOf(NuvioDropdownOption(key = "", label = any)) + values.map { NuvioDropdownOption(key = "$it", label = "★ $it") }

    Row(
        modifier = modifier.nuvioDesktopDragScroll(scrollState).horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(
            label = stringResource(Res.string.media_movies),
            selected = filters.mediaType == TmdbCollectionMediaType.MOVIE,
            onClick = { ExploreRepository.setMediaType(TmdbCollectionMediaType.MOVIE) },
        )
        Chip(
            label = stringResource(Res.string.media_series),
            selected = filters.mediaType == TmdbCollectionMediaType.TV,
            onClick = { ExploreRepository.setMediaType(TmdbCollectionMediaType.TV) },
        )
        NuvioDropdownChip(
            title = minTitle,
            label = "$minTitle: ${filters.ratingMin?.let { "★ $it" } ?: any}",
            selectedKey = filters.ratingMin?.toString() ?: "",
            options = ratingOptions(EXPLORE_MIN_RATINGS),
            onSelected = { ExploreRepository.setRatingMin(it.key.toIntOrNull()) },
        )
        NuvioDropdownChip(
            title = maxTitle,
            label = "$maxTitle: ${filters.ratingMax?.let { "★ $it" } ?: any}",
            selectedKey = filters.ratingMax?.toString() ?: "",
            options = ratingOptions(EXPLORE_MAX_RATINGS),
            onSelected = { ExploreRepository.setRatingMax(it.key.toIntOrNull()) },
        )
        NuvioDropdownChip(
            title = stringResource(Res.string.explore_mode),
            label = modeLabels.getValue(filters.mode),
            selectedKey = filters.mode.name,
            options = modeLabels.map { (mode, label) -> NuvioDropdownOption(key = mode.name, label = label) },
            onSelected = { ExploreRepository.setMode(ExploreMode.valueOf(it.key)) },
        )
        if (filters.mode == ExploreMode.RANDOM) {
            Chip(
                label = stringResource(Res.string.explore_shuffle),
                selected = false,
                onClick = ExploreRepository::shuffle,
            )
        }
    }
}

private sealed interface ExploreChip {
    val label: String
    data class Genre(val id: Int, override val label: String) : ExploreChip
    data class Special(val special: ExploreSpecial, override val label: String) : ExploreChip
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreGenreChips(state: ExploreUiState, modifier: Modifier = Modifier) {
    val filters = state.filters
    val chips = buildList<ExploreChip> {
        exploreGenreChoices(state.genres, filters.mediaType).forEach { (id, name) -> add(ExploreChip.Genre(id, name)) }
        add(ExploreChip.Special(ExploreSpecial.EROTIC, stringResource(Res.string.explore_erotic)))
        add(ExploreChip.Special(ExploreSpecial.KIDS, stringResource(Res.string.explore_kids)))
    }.sortedBy { exploreSortKey(it.label) }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chips.forEach { chip ->
            when (chip) {
                is ExploreChip.Genre -> Chip(
                    label = chip.label,
                    selected = chip.id in filters.genreIds,
                    onClick = { ExploreRepository.toggleGenre(chip.id) },
                )
                is ExploreChip.Special -> Chip(
                    label = chip.label,
                    selected = filters.special == chip.special,
                    onClick = { ExploreRepository.toggleSpecial(chip.special) },
                )
            }
        }
    }
}

/** Alphabetical order that also places Turkish letters (ç, ğ, ı, ö, ş, ü) correctly. */
internal fun exploreSortKey(label: String): String = buildString {
    for (char in label.lowercase()) {
        append(
            when (char) {
                'c' -> "c0"; 'ç' -> "c1"
                'g' -> "g0"; 'ğ' -> "g1"
                'ı' -> "i0"; 'i' -> "i1"
                'o' -> "o0"; 'ö' -> "o1"
                's' -> "s0"; 'ş' -> "s1"
                'u' -> "u0"; 'ü' -> "u1"
                else -> char.toString()
            },
        )
    }
}
