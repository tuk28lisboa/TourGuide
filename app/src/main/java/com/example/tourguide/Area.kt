package com.example.tourguide

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** One corner of a hand-drawn area. */
data class GeoPoint(val lat: Double, val lon: Double)

/**
 * How far a position is outside an area, in metres; 0 or less means inside.
 * An area is either a circle (centre + radius) or, when [area] has 3 or more corners, a hand-drawn shape.
 */
fun outsideDistance(
    lat: Double, lon: Double,
    centerLat: Double, centerLon: Double, radiusMeters: Float,
    area: List<GeoPoint>,
    distanceToCenter: Float
): Float {
    if (area.size < 3) return distanceToCenter - radiusMeters
    // Flat local map in metres around the position: accurate enough for a few hundred metres.
    val mLat = 110540.0
    val mLon = 111320.0 * cos(Math.toRadians(lat))
    val xs = DoubleArray(area.size) { (area[it].lon - lon) * mLon }
    val ys = DoubleArray(area.size) { (area[it].lat - lat) * mLat }
    // Ray casting: is the origin (our position) inside the polygon?
    var inside = false
    var j = area.size - 1
    for (i in area.indices) {
        if ((ys[i] > 0) != (ys[j] > 0) && 0 < (xs[j] - xs[i]) * (0 - ys[i]) / (ys[j] - ys[i]) + xs[i]) inside = !inside
        j = i
    }
    if (inside) return 0f
    var best = Double.MAX_VALUE
    j = area.size - 1
    for (i in area.indices) {
        best = min(best, segmentDistance(xs[j], ys[j], xs[i], ys[i]))
        j = i
    }
    return max(best, 0.01).toFloat()
}

/** Distance from the origin to the segment (ax,ay)-(bx,by). */
private fun segmentDistance(ax: Double, ay: Double, bx: Double, by: Double): Double {
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0.0) 0.0 else ((-ax) * dx + (-ay) * dy) / len2
    val c = t.coerceIn(0.0, 1.0)
    return hypot(ax + c * dx, ay + c * dy)
}
