package dev.shampoore.app

import dev.shampoore.app.stats.ProfileTransport
import dev.shampoore.app.stats.TransportNames
import dev.shampoore.app.stats.TransportNaming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportNamingTest {

    private val multiSource = """
        {"name":"My Multi","type":"multi","transport":{"strategy":"bond","transports":[
          {"type":"jellyfin","transport":{"server_url":"http://x"}},
          {"type":"raw_ws","transport":{"server_url":"ws://y"}},
          {"type":"silo","transport":{"user_id":"alice"}}
        ]}}
    """.trimIndent()

    @Test
    fun parsesProfileTransportsInOrder() {
        val profile = TransportNaming.profileTransports(multiSource)
        assertEquals(listOf("jellyfin", "raw_ws", "silo"), profile.map { it.kind })
    }

    @Test
    fun nonMultiSourceHasNoTransports() {
        assertTrue(TransportNaming.profileTransports("""{"type":"silo"}""").isEmpty())
        assertTrue(TransportNaming.profileTransports("shampoore://?type=silo").isEmpty())
        assertTrue(TransportNaming.profileTransports(null).isEmpty())
    }

    @Test
    fun schemaDisplayNameIsUsedByType() {
        val profile = TransportNaming.profileTransports(multiSource)
        val names = TransportNaming.resolve(
            profile,
            mapOf(
                "jellyfin" to "Jellyfin Stream",
                "raw_ws" to "Raw WS",
                "silo" to "Silo"
            )
        )
        assertEquals("Jellyfin Stream", names.label("jellyfin", 0))
        assertEquals("Raw WS", names.label("raw_ws", 1))
        assertEquals("Silo", names.label("silo", 2))
    }

    @Test
    fun userDefinedNameWinsOverSchema() {
        val profile = listOf(
            ProfileTransport(kind = "silo", name = "Frankfurt"),
            ProfileTransport(kind = "raw_ws", name = null)
        )
        val names = TransportNaming.resolve(
            profile,
            mapOf("silo" to "Silo", "raw_ws" to "Raw WS")
        )
        assertEquals("Frankfurt", names.label("silo", 0))
        assertEquals("Raw WS", names.label("raw_ws", 1))
    }

    @Test
    fun indexFallbackUsedWhenTypeIsUnknown() {
        val profile = listOf(
            ProfileTransport(kind = "jellyfin", name = "Media One"),
            ProfileTransport(kind = "silo", name = "Media Two")
        )
        val names = TransportNaming.resolve(profile, emptyMap())
        assertEquals("Media One", names.label("unknown", 0))
        assertEquals("Media Two", names.label("unknown", 1))
    }

    @Test
    fun transportLabelFallbackWhenProfileEmpty() {
        val names = TransportNames.EMPTY
        assertEquals("RawWS", names.label("raw_ws", 0))
        assertEquals("LiveKit", names.label("livekit_datachannel", 0))
    }
}
