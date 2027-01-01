package com.anandu.bikegauge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    @Test fun navLineFormat() {
        val line = Protocol.NavUpdate(
            Protocol.Maneuver.LEFT, 250, "MG Road", 12, 5200,
            Protocol.Maneuver.RIGHT, 900, 1
        ).toLine()
        assertEquals("NAV|LEFT|250|MG Road|12|5200|RIGHT|900|1", line)
    }

    @Test fun sanitizeBreaksNoFraming() {
        assertEquals("a b c", Protocol.sanitize("a|b\nc"))
    }

    @Test fun statusParsing() {
        val s = Protocol.parseStatus("ST|4200|92|105|13.8|1|3")!!
        assertEquals(4200, s.rpm)
        assertEquals(92f, s.coolantC)
        assertEquals(13.8f, s.volt)
        assertTrue(s.obdConnected)
        assertEquals("3", s.gear)
    }

    @Test fun statusUnknownFields() {
        val s = Protocol.parseStatus("ST|--|--|--|--|0|N")!!
        assertNull(s.rpm)
        assertEquals("N", s.gear)
        assertNull(Protocol.parseStatus("NAV|LEFT"))
    }

    @Test fun routeChunking() {
        val points = (0 until 60).map { 11.0 + it * 0.001 to 75.0 + it * 0.001 }
        val lines = Protocol.routeLines(points)
        assertEquals("ROUTE|BEGIN", lines.first())
        assertEquals("ROUTE|END", lines.last())
        assertTrue(lines.all { it.length <= 190 })
        assertTrue(lines.size > 3)
    }

    @Test fun compassCardinal() {
        assertEquals("COMPASS|45|NE", Protocol.compass(45))
        assertEquals("COMPASS|0|N", Protocol.compass(360))
        assertEquals("COMPASS|270|W", Protocol.compass(-90))
    }

    @Test fun qrPayloads() {
        assertEquals("AA:BB:CC:DD:EE:FF",
            QrPairing.parse("AA:BB:CC:DD:EE:FF|123456")?.address)
        assertEquals("123456",
            QrPairing.parse("AA:BB:CC:DD:EE:FF|123456")?.pin)
        assertEquals("AA:BB:CC:DD:EE:FF",
            QrPairing.parse("bikegauge://pair?addr=aa:bb:cc:dd:ee:ff&pin=42")
                ?.address)
        assertNull(QrPairing.parse("not a code"))
    }
}
