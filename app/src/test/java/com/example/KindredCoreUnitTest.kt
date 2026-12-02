package com.example

import com.example.core.location.DistanceUtils
import com.example.core.verification.FaceVerificationAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KindredCoreUnitTest {

    @Test
    fun haversineAndPrivacyFuzzingWorkAccurately() {
        // Seattle to Portland ~233 km
        val km = DistanceUtils.haversineKm(47.6062, -122.3321, 45.5152, -122.6784)
        assertTrue("Expected ~233 km, got $km", km in 225.0..242.0)

        // Privacy fuzzing rounds exact coordinates onto ~2km grid
        val (fLat, fLng) = DistanceUtils.roundToPrivacyGrid(47.6062, -122.3321, 0.02)
        assertEquals(47.60, fLat, 0.001)
        assertEquals(-122.34, fLng, 0.001)
    }

    @Test
    fun facialGeometryComparisonScoresHighForMatchingRatios() {
        val analyzer = FaceVerificationAnalyzer()
        val profileVec = listOf(0.55f, 1.12f, 0.78f, 0.57f)
        val matchingSelfie = listOf(0.56f, 1.10f, 0.79f, 0.56f)
        val mismatchSelfie = listOf(0.85f, 1.55f, 0.45f, 0.90f)

        val highScore = analyzer.compareGeometry(profileVec, matchingSelfie)
        val lowScore = analyzer.compareGeometry(profileVec, mismatchSelfie)

        assertTrue("Expected high similarity >= 0.90, got $highScore", highScore >= 0.90)
        assertTrue("Expected lower similarity < 0.70, got $lowScore", lowScore < 0.70)
        analyzer.close()
    }
}
