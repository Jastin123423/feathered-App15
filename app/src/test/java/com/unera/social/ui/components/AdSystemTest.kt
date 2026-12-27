package com.unera.social.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AdSystemTest {

    @Before
    fun setUp() {
        AdSessionTracker.reset()
    }

    @Test
    fun mixOrganicAndSponsored_usesDeterministicVariableSpacingAndNeverAdjacent() {
        val organic = (1..25).toList()
        val ads = listOf("adA", "adB", "adC")

        val mixed = AdMixer.mixOrganicAndSponsored(
            organic = organic,
            ads = ads,
            minSpacing = 4,
            maxSpacing = 7,
            initialOffset = 2
        )

        // Expected ad insertion after organic counts:
        // initialOffset=2 -> after 2
        // +4 -> after 6
        // +6 -> after 12
        // +5 -> after 17
        // +7 -> after 24
        val adPositionsAfterOrganicCount = mutableListOf<Pair<Int, String>>()
        var organicSeen = 0
        var prevWasAd = false
        for (entry in mixed) {
            when (entry) {
                is AdMixer.MixedItem.Organic -> {
                    organicSeen++
                    prevWasAd = false
                }
                is AdMixer.MixedItem.Sponsored -> {
                    assertFalse("Two ads must never be placed adjacent", prevWasAd)
                    adPositionsAfterOrganicCount.add(organicSeen to entry.ad)
                    prevWasAd = true
                }
            }
        }

        assertEquals(
            listOf(
                2 to "adA",
                6 to "adB",
                12 to "adC",
                17 to "adA",
                24 to "adB"
            ),
            adPositionsAfterOrganicCount
        )
    }

    @Test
    fun mixOrganicAndSponsored_deduplicatesAdsByKeyAndHandlesEmptyInputs() {
        assertTrue(AdMixer.mixOrganicAndSponsored(emptyList<Int>(), listOf("ad1")).isEmpty())

        val organicOnly = AdMixer.mixOrganicAndSponsored(listOf(1, 2, 3), emptyList<String>())
        assertEquals(3, organicOnly.size)
        assertTrue(organicOnly.all { it is AdMixer.MixedItem.Organic })

        val dupAds = listOf(10L to "First", 10L to "Duplicate", 20L to "Second")
        val mixed = AdMixer.mixOrganicAndSponsored(
            organic = (1..10).toList(),
            ads = dupAds,
            adKeySelector = { it.first }
        )
        val insertedAds = mixed.filterIsInstance<AdMixer.MixedItem.Sponsored<Pair<Long, String>>>()
            .map { it.ad.first }
        assertEquals(listOf(10L, 20L), insertedAds)
    }

    @Test
    fun normalizeExternalUrl_prependsHttpsWhenMissing() {
        assertEquals("https://example.com", AdActionUtils.normalizeExternalUrl("example.com"))
        assertEquals("https://example.com/sale", AdActionUtils.normalizeExternalUrl("  example.com/sale  "))
        assertEquals("https://featheredsocial.site", AdActionUtils.normalizeExternalUrl("https://featheredsocial.site"))
        assertEquals("http://legacy.site", AdActionUtils.normalizeExternalUrl("http://legacy.site"))
        assertEquals("tel:+255123456789", AdActionUtils.normalizeExternalUrl("tel:+255123456789"))
        assertEquals("mailto:info@example.com", AdActionUtils.normalizeExternalUrl("mailto:info@example.com"))
        assertEquals("", AdActionUtils.normalizeExternalUrl("   "))
        assertEquals("", AdActionUtils.normalizeExternalUrl(null))
    }

    @Test
    fun resolveContactAction_honorsContactTypeAndBackendPriority() {
        val phoneAction = AdActionUtils.resolveContactAction(
            contactType = "phone",
            destinationUrl = "https://ignored.example.com",
            phoneNumber = "+255712345678",
            emailAddress = "a@b.com"
        )
        assertEquals(AdContactAction.Dial("+255712345678", "tel:+255712345678"), phoneAction)

        val emailAction = AdActionUtils.resolveContactAction(
            contactType = "email",
            destinationUrl = "https://ignored.example.com",
            phoneNumber = "+255712345678",
            emailAddress = "sales@feathered.site"
        )
        assertEquals(AdContactAction.Email("sales@feathered.site", "mailto:sales@feathered.site"), emailAction)

        val linkAction = AdActionUtils.resolveContactAction(
            contactType = "link",
            destinationUrl = "featheredsocial.site/shop",
            phoneNumber = null,
            emailAddress = null
        )
        assertEquals(AdContactAction.OpenUrl("https://featheredsocial.site/shop"), linkAction)

        // Fallback priority when contactType is blank: phone -> email -> link
        val fallbackPhone = AdActionUtils.resolveContactAction(
            contactType = "",
            destinationUrl = "example.com",
            phoneNumber = "+255700000001",
            emailAddress = "x@y.com"
        )
        assertEquals(AdContactAction.Dial("+255700000001", "tel:+255700000001"), fallbackPhone)

        val noneAction = AdActionUtils.resolveContactAction(null, "", null, "")
        assertEquals(AdContactAction.None, noneAction)
    }

    @Test
    fun parseStringifiedList_parsesRawJsonArraysFromAdsFeedsEndpoint() {
        val rawUrls = "[\"https:\\/\\/cdn.feathered.site\\/a.jpg\",\"https://cdn.feathered.site/b.mp4\"]"
        assertEquals(
            listOf("https://cdn.feathered.site/a.jpg", "https://cdn.feathered.site/b.mp4"),
            AdActionUtils.parseStringifiedList(rawUrls)
        )

        val rawTypes = "[\"image\", \"video\"]"
        assertEquals(listOf("image", "video"), AdActionUtils.parseStringifiedList(rawTypes))

        assertEquals(listOf("https://single.jpg"), AdActionUtils.parseStringifiedList("https://single.jpg"))
        assertTrue(AdActionUtils.parseStringifiedList("[]").isEmpty())
        assertTrue(AdActionUtils.parseStringifiedList("null").isEmpty())
        assertTrue(AdActionUtils.parseStringifiedList(null).isEmpty())
    }

    @Test
    fun adSessionTracker_deduplicatesImpressionsAndViewsPerSurface() {
        assertFalse(AdSessionTracker.shouldRecordImpression("feed", 0L))
        assertTrue(AdSessionTracker.shouldRecordImpression("feed", 12L))
        assertFalse(AdSessionTracker.shouldRecordImpression("feed", 12L))
        // Different surface can still record its own mount impression
        assertTrue(AdSessionTracker.shouldRecordImpression("reels", 12L))

        // Deliberate views are tracked independently of impressions
        assertTrue(AdSessionTracker.shouldRecordView("reels_play", 12L))
        assertFalse(AdSessionTracker.shouldRecordView("reels_play", 12L))
    }
}
