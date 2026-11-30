package dev.shampoore.app

import dev.shampoore.app.data.DEFAULT_OFFLINE_BUNDLE_NAME
import dev.shampoore.app.data.SHAMPOORE_LINK_PREFIX
import dev.shampoore.app.data.SubscriptionLinkProvider
import dev.shampoore.app.data.SubscriptionPayloadParser
import dev.shampoore.app.data.routeNameFromLink
import dev.shampoore.app.data.routeTransportLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionPayloadParserTest {

    private val amsterdam =
        "shampoore://?type=yandex&pw=pass-1&user_id=user-1&exit_node_id=node-7#Amsterdam"
    private val berlin = "shampoore://?type=silo&pw=pass-2#Berlin"

    private fun provider(vararg links: String) = SubscriptionLinkProvider { links.toList() }

    private fun providerFromInput() = SubscriptionLinkProvider { raw ->
        raw.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith(SHAMPOORE_LINK_PREFIX) }
            .toList()
    }

    @Test
    fun parsesCanonicalLinksAndDecodesFragmentNames() {
        val result = SubscriptionPayloadParser.parse(
            """[{"type":"yandex"},{"type":"silo"}]""",
            "sub-1",
            provider(amsterdam, berlin)
        )

        assertNull(result.error)
        assertEquals(2, result.routes.size)
        assertEquals("sub-1", result.routes[0].subscriptionId)
        assertEquals("Amsterdam", result.routes[0].name)
        assertEquals(amsterdam, result.routes[0].source)
        assertTrue(result.routes[0].summary.contains("Yandex"))
        assertTrue(result.routes[0].summary.contains("Encrypted"))
        assertEquals("Berlin", result.routes[1].name)
        assertEquals(berlin, result.routes[1].source)
        assertTrue(result.routes[1].summary.startsWith("Silo"))
    }

    @Test
    fun passesRawPayloadToProvider() {
        var received: String? = null
        val result = SubscriptionPayloadParser.parse(
            "\uFEFF  [{\"type\":\"yandex\"}]  ",
            "sub-1",
            SubscriptionLinkProvider { raw ->
                received = raw
                listOf(amsterdam)
            }
        )

        assertNull(result.error)
        assertEquals("""[{"type":"yandex"}]""", received)
    }

    @Test
    fun propagatesProviderError() {
        val result = SubscriptionPayloadParser.parse(
            """[{"type":"raw_ws","user_id":"alice"}]""",
            "sub-1",
            SubscriptionLinkProvider {
                throw IllegalStateException("has user but no encryption_password")
            }
        )

        assertNotNull(result.error)
        assertTrue(result.error.orEmpty().contains("encryption_password"))
        assertTrue(result.routes.isEmpty())
    }

    @Test
    fun rejectsResponseWithoutCanonicalLinks() {
        val result = SubscriptionPayloadParser.parse(
            """[{"type":"yandex"}]""",
            "sub-1",
            SubscriptionLinkProvider { listOf("something else") }
        )

        assertNotNull(result.error)
        assertTrue(result.routes.isEmpty())
    }

    @Test
    fun rejectsEmptyResponseWithoutCallingProvider() {
        var called = false
        val result = SubscriptionPayloadParser.parse(
            "   ",
            "sub-1",
            SubscriptionLinkProvider {
                called = true
                listOf(amsterdam)
            }
        )

        assertNotNull(result.error)
        assertTrue(result.routes.isEmpty())
        assertFalse(called)
    }

    @Test
    fun fallsBackToTypeWhenLinkHasNoName() {
        val result = SubscriptionPayloadParser.parse(
            """[{"type":"yandex"}]""",
            "sub-1",
            SubscriptionLinkProvider { listOf("shampoore://?type=yandex&pw=x") }
        )

        assertNull(result.error)
        assertEquals("yandex", result.routes.single().name)
    }

    @Test
    fun parsesOfflineJsonBundleNameAndLinks() {
        val bundle = """{"name":"Group A","links":["shampoore://?type=yandex&pw=pw#Amsterdam","shampoore://?type=silo#Berlin"]}"""

        val result = SubscriptionPayloadParser.parseOfflineBundle(
            bundle,
            "off-1",
            provider(amsterdam, berlin)
        )

        assertNull(result.error)
        assertEquals("Group A", result.name)
        assertEquals(2, result.routes.size)
        assertEquals("Amsterdam", result.routes[0].name)
        assertEquals("Berlin", result.routes[1].name)
        assertEquals("off-1", result.routes[0].subscriptionId)
        assertTrue(result.routes[0].source.startsWith(SHAMPOORE_LINK_PREFIX))
        assertTrue(result.routes[0].summary.contains("Encrypted"))
        assertTrue(result.routes[1].summary.startsWith("Silo"))
    }

    @Test
    fun parsesMultilineOfflineLinks() {
        val raw = "\n shampoore://?type=livekit_datachannel#First \n" +
            "shampoore://?type=raw_ws#Second\n"

        val result = SubscriptionPayloadParser.parseOfflineBundle(raw, "off-2", providerFromInput())

        assertNull(result.error)
        assertEquals(DEFAULT_OFFLINE_BUNDLE_NAME, result.name)
        assertEquals(listOf("First", "Second"), result.routes.map { it.name })
        assertEquals("LiveKit", routeTransportLabel(result.routes[0].source))
        assertEquals("RawWS", routeTransportLabel(result.routes[1].source))
    }

    @Test
    fun offlineBundlePropagatesProviderError() {
        val result = SubscriptionPayloadParser.parseOfflineBundle(
            "not a link",
            "x",
            SubscriptionLinkProvider {
                throw IllegalArgumentException("app: subscription contains no configurations")
            }
        )

        assertNotNull(result.error)
        assertTrue(result.error.orEmpty().contains("no configurations"))
        assertTrue(result.routes.isEmpty())
    }

    @Test
    fun offlineBundleRejectsEmptyLinkList() {
        val result = SubscriptionPayloadParser.parseOfflineBundle(
            """{"name":"Empty","links":[]}""",
            "x",
            SubscriptionLinkProvider { emptyList() }
        )

        assertNotNull(result.error)
        assertEquals("Empty", result.name)
        assertTrue(result.routes.isEmpty())
    }

    @Test
    fun decodesRouteNameFromFragment() {
        assertEquals(
            "Мой маршрут",
            routeNameFromLink(
                "shampoore://?type=yandex#%D0%9C%D0%BE%D0%B9%20%D0%BC%D0%B0%D1%80%D1%88%D1%80%D1%83%D1%82"
            )
        )
    }

    @Test
    fun keepsPlusInFragmentName() {
        assertEquals("A+B", routeNameFromLink("shampoore://?type=yandex#A+B"))
    }

    @Test
    fun transportLabelsCoverKnownKinds() {
        assertEquals("LiveKit", routeTransportLabel("shampoore://?type=livekit_datachannel"))
        assertEquals("Silo", routeTransportLabel("shampoore://?type=silo"))
        assertEquals("RawWS", routeTransportLabel("shampoore://?type=raw_ws"))
        assertEquals("Yandex", routeTransportLabel("shampoore://?type=yandex"))
    }
}
