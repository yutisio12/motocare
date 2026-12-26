package com.motocare.app.core.common

import com.motocare.app.domain.model.TripPoint
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private fun Double.toRadians(): Double = this * PI / 180.0

object Haversine {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1).toRadians()
        val dLng = (lng2 - lng1).toRadians()
        val rLat1 = lat1.toRadians()
        val rLat2 = lat2.toRadians()
        val a = sin(dLat / 2).pow(2) + cos(rLat1) * cos(rLat2) * sin(dLng / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

data class TripFilterDecision(
    val accepted: Boolean,
    val addedMeters: Double,
    val lastAccepted: TripPoint?,
)

/**
 * GPS acceptance rules:
 *  - accuracy worse than 20 m is discarded (accuracy == 20 m is accepted)
 *  - after the first accepted point, displacement below 5 m is discarded
 *    (displacement == 5 m is accepted)
 *  - distance accumulates with Haversine over accepted points only
 */
class TripPointFilter(
    private val maxAccuracyMeters: Double = 20.0,
    private val minDisplacementMeters: Double = 5.0,
) {
    fun process(fix: TripPoint, lastAccepted: TripPoint?): TripFilterDecision {
        val accuracy = fix.accuracyMeters.toDouble()
        if (!fix.lat.isFinite() || !fix.lng.isFinite() || !accuracy.isFinite()) {
            return TripFilterDecision(false, 0.0, lastAccepted)
        }
        if (accuracy < 0.0 || accuracy > maxAccuracyMeters) {
            return TripFilterDecision(false, 0.0, lastAccepted)
        }
        if (lastAccepted == null) {
            return TripFilterDecision(true, 0.0, fix)
        }
        val displacement = Haversine.distanceMeters(
            lastAccepted.lat,
            lastAccepted.lng,
            fix.lat,
            fix.lng,
        )
        if (displacement < minDisplacementMeters) {
            return TripFilterDecision(false, 0.0, lastAccepted)
        }
        return TripFilterDecision(true, displacement, fix)
    }
}

enum class GpsStrength { SEARCHING, WEAK, MEDIUM, STRONG }

fun gpsStrengthForAccuracy(accuracyMeters: Float?): GpsStrength = when {
    accuracyMeters == null -> GpsStrength.SEARCHING
    accuracyMeters <= 10f -> GpsStrength.STRONG
    accuracyMeters <= 20f -> GpsStrength.MEDIUM
    else -> GpsStrength.WEAK
}
