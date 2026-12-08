package com.nuvio.app.features.search

import com.nuvio.app.features.collection.TmdbCollectionMediaType
import com.nuvio.app.features.collection.TmdbCollectionSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ExploreRepositoryTest {
    @Test
    fun `genres and rating range become discover filters`() {
        val source = exploreSource(ExploreFilters(genreIds = setOf(35, 27), ratingMin = 6, ratingMax = 8))
        val filters = source.filters!!
        assertEquals("tmdb", source.provider)
        assertEquals("movie", source.mediaType)
        assertEquals("27,35", filters.withGenres)
        assertEquals(6.0, filters.voteAverageGte)
        assertEquals(8.0, filters.voteAverageLte)
        assertEquals(100, filters.voteCountGte)
        assertEquals(TmdbCollectionSort.POPULAR_DESC.value, source.sortBy)
    }

    @Test
    fun `erotic uses keywords, fewer votes and no animation`() {
        val filters = exploreSource(ExploreFilters(special = ExploreSpecial.EROTIC, mode = ExploreMode.TOP)).let {
            assertEquals(TmdbCollectionSort.VOTE_COUNT_DESC.value, it.sortBy)
            it.filters!!
        }
        assertEquals(true, filters.withKeywords?.contains("9838"))
        assertEquals("16", filters.withoutGenres)
        assertEquals(20, filters.voteCountGte)
    }

    @Test
    fun `kids picks the family genre per media type`() {
        assertEquals("10751", exploreSource(ExploreFilters(special = ExploreSpecial.KIDS)).filters!!.withGenres)
        val tv = ExploreFilters(mediaType = TmdbCollectionMediaType.TV, special = ExploreSpecial.KIDS)
        assertEquals("10762", exploreSource(tv).filters!!.withGenres)
        assertEquals(setOf(18), exploreGenreChoices(mapOf(18 to "Drama", 10762 to "Kids"), TmdbCollectionMediaType.TV).keys)
    }

    @Test
    fun `crossing rating bounds clears the other bound`() {
        val start = ExploreFilters(ratingMin = 7, ratingMax = 8)
        assertNull(start.withRating(8, 8, changedMin = true).ratingMax)
        assertNull(start.withRating(7, 6, changedMin = false).ratingMin)
        assertEquals(6, start.withRating(6, 8, changedMin = true).ratingMin)
    }

    @Test
    fun `turkish letters sort alphabetically`() {
        val sorted = listOf("Suç", "Çocuk", "Dram", "Şov", "Bilim Kurgu", "İnsan", "Ilık").sortedBy(::exploreSortKey)
        assertEquals(listOf("Bilim Kurgu", "Çocuk", "Dram", "Ilık", "İnsan", "Suç", "Şov"), sorted)
    }
}
