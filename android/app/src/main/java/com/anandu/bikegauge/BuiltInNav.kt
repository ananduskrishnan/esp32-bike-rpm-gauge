package com.anandu.bikegauge

import android.location.Location
import kotlin.math.roundToInt

/**
 * Tracks progress along an OSRM route from GPS fixes and produces the
 * NAV| updates for the gauge. Pure logic (no Android services) so it can be
 * reasoned about and unit-tested; GaugeService feeds it locations.
 *
 * Step model: OSRM steps start at their maneuver point. The "next maneuver"
 * is the first step whose point is still ahead; when the rider gets within
 * [ARRIVE_STEP_M] of it, that maneuver is considered done and the following
 * step becomes current. Distance-to-maneuver is straight-line to the step
 * point, which is close enough at turn scale; remaining distance/ETA are
 * summed from step lengths, scaled by progress into the current step.
 */
class BuiltInNav(private val route: OsrmClient.Route) {

    private var stepIndex = 0
    private var offRouteCount = 0
    var finished = false
        private set
    /** Set true (once) when the rider is clearly off the route. */
    var needsReroute = false
        private set

    fun onLocation(loc: Location): Protocol.NavUpdate? {
        if (finished || route.steps.isEmpty()) return null
        val lat = loc.latitude; val lon = loc.longitude

        // Advance past maneuvers we have reached (skip the depart step).
        while (stepIndex < route.steps.size - 1) {
            val next = route.steps[stepIndex + 1]
            val d = OsrmClient.haversineM(lat, lon, next.lat, next.lon)
            if (d <= ARRIVE_STEP_M) stepIndex++ else break
        }

        val dest = route.steps.last()
        val distToDest = OsrmClient.haversineM(lat, lon, dest.lat, dest.lon)
        if (stepIndex >= route.steps.size - 1 && distToDest <= ARRIVE_DEST_M) {
            finished = true
            return Protocol.NavUpdate(
                maneuver = Protocol.Maneuver.ARRIVE, distM = distToDest.roundToInt(),
                road = dest.road, etaMin = 0, remainingM = distToDest.roundToInt()
            )
        }

        // Off-route detection against the simplified geometry.
        val nearestGeom = route.geometry.minOfOrNull {
            OsrmClient.haversineM(lat, lon, it.first, it.second)
        } ?: 0.0
        if (nearestGeom > OFF_ROUTE_M) {
            if (++offRouteCount >= 3) needsReroute = true
        } else {
            offRouteCount = 0
        }

        val currentIdx = (stepIndex + 1).coerceAtMost(route.steps.size - 1)
        val current = route.steps[currentIdx]
        val distToManeuver =
            OsrmClient.haversineM(lat, lon, current.lat, current.lon).roundToInt()
        val after = route.steps.getOrNull(currentIdx + 1)

        // Remaining: distance to current maneuver + all later step lengths.
        var remaining = distToManeuver.toDouble()
        var etaS = 0.0
        for (i in currentIdx until route.steps.size) {
            remaining += route.steps[i].distanceM
            etaS += route.steps[i].durationS
        }
        // The current step's own length is counted from its maneuver point,
        // which we have not reached yet, so remaining slightly over-counts;
        // acceptable for a gauge, and ETA is rounded to whole minutes.
        return Protocol.NavUpdate(
            maneuver = current.maneuver,
            distM = distToManeuver,
            road = current.road,
            etaMin = (etaS / 60.0).roundToInt(),
            remainingM = remaining.roundToInt(),
            nextManeuver = after?.maneuver ?: Protocol.Maneuver.UNKNOWN,
            nextDistM = after?.let { (distToManeuver + current.distanceM).roundToInt() }
                ?: -1,
            lane = -1  // OSRM demo data has no lane guidance
        )
    }

    companion object {
        const val ARRIVE_STEP_M = 25.0
        const val ARRIVE_DEST_M = 40.0
        const val OFF_ROUTE_M = 80.0
    }
}
