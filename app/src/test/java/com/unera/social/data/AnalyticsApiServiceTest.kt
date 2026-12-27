package com.unera.social.data

import com.unera.social.model.GlobalAnalytics
import com.unera.social.ui.screens.computeNiceYAxisMax
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsApiServiceTest {

    @Test
    fun eligibilityThresholdsMatchRequirements() {
        assertEquals(2_000L, GlobalAnalytics.ELIGIBILITY_REQUIRED_VIEWS)
        assertEquals(1_000, GlobalAnalytics.ELIGIBILITY_REQUIRED_FOLLOWERS)
    }

    @Test
    fun defaultGlobalAnalytics_containsNoFabricatedViewsEarningsOrAudienceData() {
        val analytics = GlobalAnalytics()

        // Views & Earnings default cleanly to live zeroes/false
        assertEquals(0L, analytics.totalViews)
        assertFalse(analytics.hasPreviousPeriodViewsComparison)
        assertFalse(analytics.hasFormatBreakdown)
        assertEquals(0L, analytics.videoViews)
        assertEquals(0L, analytics.photoViews)
        assertEquals(0L, analytics.storyViews)
        assertEquals(0, analytics.liveFollowersCount)
        assertEquals(0.0, analytics.estimatedEarningsUsd, 0.0001)

        // Audience must NOT default to fake follower/non-follower split, countries, gender, or age
        assertFalse(analytics.hasAudienceFollowerSplit)
        assertNull(analytics.audienceFollowersPercentage)
        assertNull(analytics.audienceNonFollowersPercentage)
        assertTrue(analytics.topCountries.isEmpty())
        assertTrue(analytics.genderBreakdown.isEmpty())
        assertTrue(analytics.ageBreakdown.isEmpty())
    }

    @Test
    fun computeNiceYAxisMax_scalesCleanlyAcrossViewRanges() {
        assertEquals(10L, computeNiceYAxisMax(0L, 10L))
        assertEquals(10L, computeNiceYAxisMax(7L, 10L))
        assertEquals(20L, computeNiceYAxisMax(15L, 10L))
        assertEquals(200L, computeNiceYAxisMax(180L, 10L))
        assertEquals(2000L, computeNiceYAxisMax(1850L, 10L))
        assertEquals(3000L, computeNiceYAxisMax(2450L, 10L))
        assertEquals(20000L, computeNiceYAxisMax(12500L, 10L))
    }
}
