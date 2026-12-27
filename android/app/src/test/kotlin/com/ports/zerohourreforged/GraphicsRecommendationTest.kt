package com.ports.zerohourreforged

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The device-to-recommendation mapping in [GraphicsQuality.recommend]: a budget phone with about
 * 6 GB is told Low, a common eight-core 8 GB phone Medium, a strong 12 GB one High, and a value the
 * platform did not report never reaches High.
 */
class GraphicsRecommendationTest {

    private val gib = 1024L * 1024L * 1024L

    @Test
    fun aBudgetProcessorAndSixGigabytesRecommendLow() {
        assertEquals(GraphicsQuality.LOW, GraphicsQuality.recommend(4, 1_600_000L, 6L * gib))
    }

    @Test
    fun aMidProcessorAndEightGigabytesRecommendMedium() {
        assertEquals(GraphicsQuality.MEDIUM, GraphicsQuality.recommend(8, 2_000_000L, 8L * gib))
    }

    @Test
    fun aStrongProcessorAndTwelveGigabytesRecommendHigh() {
        assertEquals(GraphicsQuality.HIGH, GraphicsQuality.recommend(8, 2_800_000L, 12L * gib))
    }

    @Test
    fun theWeakerOfProcessorAndMemoryDecides() {
        // A strong processor cannot lift a phone with 6 GB, and 12 GB cannot lift four slow cores.
        assertEquals(GraphicsQuality.LOW, GraphicsQuality.recommend(8, 2_800_000L, 6L * gib))
        assertEquals(GraphicsQuality.LOW, GraphicsQuality.recommend(4, 1_600_000L, 12L * gib))
    }

    @Test
    fun anUnreportedValueNeverReachesHigh() {
        assertEquals(GraphicsQuality.MEDIUM, GraphicsQuality.recommend(-1, -1L, -1L))
        // The platform reports a little less than the advertised size; it still lands in its tier.
        assertEquals(
            GraphicsQuality.MEDIUM,
            GraphicsQuality.recommend(8, 2_000_000L, (7L * gib) + (700L * 1024 * 1024)),
        )
        assertEquals(
            GraphicsQuality.HIGH,
            GraphicsQuality.recommend(8, 2_800_000L, (11L * gib) + (300L * 1024 * 1024)),
        )
    }

    @Test
    fun theThresholdsSitBetweenTheAdvertisedSizes() {
        assertEquals(GraphicsQuality.LOW, GraphicsQuality.recommend(8, 2_000_000L, (7L * gib) - 1))
        assertEquals(GraphicsQuality.MEDIUM, GraphicsQuality.recommend(8, 2_000_000L, 7L * gib))
        assertEquals(GraphicsQuality.MEDIUM, GraphicsQuality.recommend(8, 2_800_000L, (11L * gib) - 1))
        assertEquals(GraphicsQuality.HIGH, GraphicsQuality.recommend(8, 2_800_000L, 11L * gib))
    }
}
