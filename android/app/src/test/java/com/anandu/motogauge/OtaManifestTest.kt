package com.anandu.motogauge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaManifestTest {

    @Test fun manifestParsing() {
        val m = Ota.parseManifest(
            """{"firmware":{"version":"v0.1.5","url":"https://x/bin",""" +
            """"size":1149632,"sha256":"abc"},""" +
            """"app":{"version":"0.1.6","url":"https://x/apk"}}""")!!
        assertEquals("v0.1.5", m.fwVersion)
        assertEquals(1149632L, m.fwSize)
        assertEquals("abc", m.fwSha256)
        assertEquals("0.1.6", m.appVersion)
    }

    @Test fun manifestRejectsGarbage() {
        assertNull(Ota.parseManifest("not json"))
        assertNull(Ota.parseManifest("""{"app":{}}"""))
    }

    @Test fun newerCheck() {
        assertTrue(Ota.isNewer("v0.1.5", "v0.1.4"))
        assertFalse(Ota.isNewer("v0.1.5", "v0.1.5"))
        assertFalse(Ota.isNewer("v0.1.5", "v0.2.0"))
        assertTrue(Ota.isNewer("v0.1.5", null))
    }
}
