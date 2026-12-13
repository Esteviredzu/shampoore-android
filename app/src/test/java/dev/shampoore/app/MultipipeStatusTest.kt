package dev.shampoore.app

import dev.shampoore.app.stats.MultipipeMode
import dev.shampoore.app.stats.MultipipeStatus
import dev.shampoore.app.stats.PipeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultipipeStatusTest {

    @Test
    fun parsesBondMultiModeWithSubflows() {
        val raw = """
            {"mode":"bond","subflows":[
              {"name":"yandex","state":"ready","rtt_ms":120,"tx_bps":1500,"rx_bps":9000,"tx_bytes":10,"rx_bytes":20,"last_error":""},
              {"name":"livekit","state":"degraded","rtt_ms":340,"tx_bps":0,"rx_bps":0,"tx_bytes":30,"rx_bytes":40,"last_error":"high loss"}
            ]}
        """.trimIndent()

        val status = MultipipeStatus.fromJson(raw)!!
        assertEquals(MultipipeMode.BOND, status.mode)
        assertTrue(status.isActiveMulti)
        assertTrue(status.isActive)
        assertEquals(2, status.subflows.size)
        assertEquals("Yandex Board", status.subflows[0].displayName)
        assertEquals(PipeState.READY, status.subflows[0].state)
        assertEquals(120L, status.subflows[0].rttMs)
        assertEquals(9000.0, status.subflows[0].rxBps, 0.0)
        assertEquals(20L, status.subflows[0].rxBytes)
        assertEquals(PipeState.DEGRADED, status.subflows[1].state)
        assertEquals("high loss", status.subflows[1].lastError)
    }

    @Test
    fun singleModeIsActiveButNotMulti() {
        val raw = """{"mode":"single","subflows":[{"name":"silo","state":"ready"}]}"""
        val status = MultipipeStatus.fromJson(raw)!!
        assertFalse(status.isActiveMulti)
        assertTrue(status.isActive)
    }

    @Test
    fun fsingleModeWithOneSubflowHidesMainBlock() {
        val raw = """{"mode":"flowmux","subflows":[{"name":"raw_ws","state":"ready"}]}"""
        val status = MultipipeStatus.fromJson(raw)!!
        assertFalse(status.isActiveMulti)
        assertTrue(status.isActive)
    }

    @Test
    fun stoppedModeIsNotActive() {
        val status = MultipipeStatus.fromJson("""{"mode":"stopped","subflows":[]}""")!!
        assertFalse(status.isActiveMulti)
        assertFalse(status.isActive)
    }

    @Test
    fun unknownModeAndStateFallBackToUnknown() {
        val status = MultipipeStatus.fromJson(
            """{"mode":"warp","subflows":[{"name":"x","state":"wat"}]}"""
        )!!
        assertEquals(MultipipeMode.UNKNOWN, status.mode)
        assertEquals(PipeState.UNKNOWN, status.subflows.single().state)
    }

    @Test
    fun nullAndMalformedReturnNull() {
        assertNull(MultipipeStatus.fromJson(null))
        assertNull(MultipipeStatus.fromJson(""))
        assertNull(MultipipeStatus.fromJson("not json"))
    }
}
