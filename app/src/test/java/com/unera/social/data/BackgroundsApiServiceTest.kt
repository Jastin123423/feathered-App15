package com.unera.social.data

import com.unera.social.ui.components.AnimatedBgCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundsApiServiceTest {

    private fun sampleBackgrounds(count: Int): List<RemotePostBackground> =
        (1..count).map { idx ->
            RemotePostBackground(
                id = idx.toString(),
                name = "bg_$idx.webp",
                url = "https://cdn.example.com/full_$idx.webp",
                thumbnailUrl = "https://cdn.example.com/thumb_$idx.webp"
            )
        }

    @Test
    fun realityCategoryLabel_isRenamedToAiBackgrounds() {
        assertEquals("AI Backgrounds", AnimatedBgCategory.REALITY.label)
    }

    @Test
    fun buildRotatedOrder_prioritizesUnseenBackgroundsBeforeSeen() {
        val all = sampleBackgrounds(10)
        val seen = setOf("1", "2", "3", "4", "5")
        val ordered = BackgroundsApiService.buildRotatedOrder(
            items = all,
            seenIds = seen,
            rotationStep = 0
        )
        // First 5 must all be unseen IDs (6..10)
        assertEquals(listOf("6", "7", "8", "9", "10"), ordered.take(5).map { it.id })
        assertEquals(listOf("1", "2", "3", "4", "5"), ordered.drop(5).map { it.id })
    }

    @Test
    fun buildRotatedOrder_rotatesSeenItemsAcrossSessionsSoUsersSeeFreshFirst() {
        val all = sampleBackgrounds(10)
        val allSeen = all.map { it.id }.toSet()
        val session1 = BackgroundsApiService.buildRotatedOrder(all, allSeen, rotationStep = 0)
        val session2 = BackgroundsApiService.buildRotatedOrder(all, allSeen, rotationStep = 5)
        assertEquals(listOf("1", "2", "3", "4", "5"), session1.take(5).map { it.id })
        assertEquals(listOf("6", "7", "8", "9", "10"), session2.take(5).map { it.id })
    }

    @Test
    fun sliceInfiniteBatch_returnsExactFiveAndWrapsInfinitelyWithUniqueKeys() {
        val pool = sampleBackgrounds(7)
        val first5 = BackgroundsApiService.sliceInfiniteBatch(pool, startIndex = 0, batchSize = 5)
        val first15 = BackgroundsApiService.sliceInfiniteBatch(pool, startIndex = 0, batchSize = 15)

        assertEquals(5, first5.size)
        assertEquals(15, first15.size)
        // All slotKeys must be unique across infinite wrap cycles so LazyRow never crashes
        assertEquals(15, first15.map { it.slotKey }.toSet().size)
        // First 5 strictly match the initial 5 items
        assertEquals(listOf("1", "2", "3", "4", "5"), first5.map { it.background.id })
    }

    @Test
    fun diskCacheKey_separatesDistinctThumbAndFullUrlsAndReusesIdenticalUrl() {
        val distinctBg = RemotePostBackground(
            id = "42",
            name = "forest.webp",
            url = "https://cdn.example.com/full_42.webp",
            thumbnailUrl = "https://cdn.example.com/thumb_42.webp"
        )
        val thumbKey = BackgroundImageLoader.diskCacheKeyFor(distinctBg, distinctBg.effectiveThumbnailUrl)
        val fullKey = BackgroundImageLoader.diskCacheKeyFor(distinctBg, distinctBg.url)
        assertNotEquals(thumbKey, fullKey)

        val sameUrlBg = RemotePostBackground(
            id = "99",
            name = "sunset.webp",
            url = "https://cdn.example.com/sunset.webp",
            thumbnailUrl = ""
        )
        assertEquals(
            BackgroundImageLoader.diskCacheKeyFor(sameUrlBg, sameUrlBg.effectiveThumbnailUrl),
            BackgroundImageLoader.diskCacheKeyFor(sameUrlBg, sameUrlBg.url)
        )
        assertTrue(
            BackgroundImageLoader.memoryCacheKeyFor(sameUrlBg, sameUrlBg.url, isThumbnail = true) !=
                BackgroundImageLoader.memoryCacheKeyFor(sameUrlBg, sameUrlBg.url, isThumbnail = false)
        )
    }
}
