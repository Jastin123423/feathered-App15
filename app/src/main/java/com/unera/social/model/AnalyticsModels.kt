package com.unera.social.model

data class DailyViewsPoint(
    val date: String,             // "2026-10-14"
    val label: String,            // "Oct 14"
    val views: Long
)

data class CountryAnalytics(
    val code: String,             // "TZ"
    val name: String,             // "Tanzania"
    val flag: String,             // "🇹🇿"
    val views: Long,
    val percentage: Float         // e.g. 70.0
)

data class GenderAnalytics(
    val gender: String,           // "Male", "Female", "Other", "Unknown"
    val views: Long,
    val percentage: Float         // e.g. 60.0
)

data class AgeDemographicAnalytics(
    val ageGroup: String,         // "18-24", "25-34", etc.
    val percentage: Float         // e.g. 45.0
)

data class EngagementItem(
    val title: String,            // "Photo", "Multi photo", "Story", "Other"
    val percentage: Float,        // 70.0f
    val followersPercentage: Float = 37.0f,
    val nonFollowersPercentage: Float = 63.0f
)

data class GlobalAnalytics(
    // Live Views Metrics
    val totalViews: Long = 0L,
    val previousPeriodViews: Long = 0L,
    val growthPercentage: Float = 0f,
    val hasPreviousPeriodViewsComparison: Boolean = false,
    val periodLabel: String = "",
    val dailyViews: List<DailyViewsPoint> = emptyList(),
    val videoViews: Long = 0L,
    val photoViews: Long = 0L,
    val storyViews: Long = 0L,
    val otherPostViews: Long = 0L,
    val hasFormatBreakdown: Boolean = false,

    // Live Earnings & Eligibility Metrics
    val liveFollowersCount: Int = 0,
    val estimatedEarningsUsd: Double = 0.0,

    // Engagement Metrics (preserved as requested)
    val totalEngagements: Long = 33L,
    val previousPeriodEngagements: Long = 14L,
    val engagementGrowthPercentage: Float = 136f,
    val dailyEngagements: List<DailyViewsPoint> = emptyList(),
    val mediaTypeBreakdown: List<EngagementItem> = emptyList(),
    val interactionTypeBreakdown: List<EngagementItem> = emptyList(),
    val followingTypeBreakdown: List<EngagementItem> = emptyList(),
    val followersPercentage: Float = 37.0f,
    val nonFollowersPercentage: Float = 63.0f,

    // Live Audience Metrics (strictly real API data, null/empty when unavailable)
    val topCountries: List<CountryAnalytics> = emptyList(),
    val genderBreakdown: List<GenderAnalytics> = emptyList(),
    val ageBreakdown: List<AgeDemographicAnalytics> = emptyList(),
    val hasAudienceFollowerSplit: Boolean = false,
    val audienceFollowersPercentage: Float? = null,
    val audienceNonFollowersPercentage: Float? = null,
    val totalPostsTracked: Int = 0
) {
    companion object {
        const val ELIGIBILITY_REQUIRED_VIEWS = 2_000L
        const val ELIGIBILITY_REQUIRED_FOLLOWERS = 1_000
    }
}

enum class AnalyticsTab(val title: String) {
    VIEWS("Views"),
    EARNINGS("Earnings"),
    ENGAGEMENT("Engagement"),
    AUDIENCE("Audience")
}

enum class EngagementSubTab(val title: String) {
    MEDIA_TYPE("Media type"),
    INTERACTION_TYPE("Interaction type"),
    FOLLOWING_TYPE("Following type")
}

enum class AnalyticsTimePeriod(val id: String, val label: String, val days: Int) {
    LAST_7_DAYS("7d", "Last 7 days", 7),
    LAST_28_DAYS("28d", "Last 28 days", 28),
    LAST_90_DAYS("90d", "Last 90 days", 90),
    ALL_TIME("all", "All time", 365)
}
