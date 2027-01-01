package com.anandu.bikegauge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavTextParserTest {

    @Test fun mapsStyleTitle() {
        val p = NavTextParser.parse(
            "250 m · Turn left onto MG Road", "12 min · 5.2 km · 14:30 ETA")
        val nav = p.nav!!
        assertEquals(Protocol.Maneuver.LEFT, nav.maneuver)
        assertEquals(250, nav.distM)
        assertEquals("MG Road", nav.road)
        assertEquals(12, nav.etaMin)
        assertEquals(5200, nav.remainingM)
    }

    @Test fun wazeStyleTitle() {
        val p = NavTextParser.parse("In 300 m, turn right on Beach Rd",
            "5.2 km · 12 min")
        assertEquals(Protocol.Maneuver.RIGHT, p.nav!!.maneuver)
        assertEquals(300, p.nav.distM)
    }

    @Test fun slightAndKeepLane() {
        val p = NavTextParser.parse("1.2 km · Keep left onto NH 66", "")
        assertEquals(Protocol.Maneuver.SLIGHT_LEFT, p.nav!!.maneuver)
        assertEquals(1200, p.nav.distM)
        assertEquals(1, p.nav.lane)
    }

    @Test fun alertOnly() {
        val p = NavTextParser.parse("Police reported ahead", "800 m")
        assertNull(p.nav)
        assertEquals("POLICE", p.alertType)
        assertEquals(800, p.alertDistM)
    }

    @Test fun cameraAlert() {
        val p = NavTextParser.parse("Speed camera in 500 m", "")
        assertEquals("CAMERA", p.alertType)
        assertEquals(500, p.alertDistM)
    }

    @Test fun osrmManeuvers() {
        assertEquals(Protocol.Maneuver.ROUNDABOUT,
            OsrmClient.osrmManeuver("roundabout", "slight right"))
        assertEquals(Protocol.Maneuver.RAMP_LEFT,
            OsrmClient.osrmManeuver("off ramp", "slight left"))
        assertEquals(Protocol.Maneuver.UTURN,
            OsrmClient.osrmManeuver("turn", "uturn"))
        assertEquals(Protocol.Maneuver.ARRIVE,
            OsrmClient.osrmManeuver("arrive", ""))
    }
}
