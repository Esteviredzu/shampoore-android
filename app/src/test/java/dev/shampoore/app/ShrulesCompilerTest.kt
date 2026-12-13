package dev.shampoore.app

import dev.shampoore.app.data.CatalogKind
import dev.shampoore.app.data.ENGINE_DIRECT_TOKEN
import dev.shampoore.app.data.RuleAction
import dev.shampoore.app.data.SelectorKind
import dev.shampoore.app.data.ShrulesCompiler
import dev.shampoore.app.data.usesCatalogs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShrulesCompilerTest {

    @Test
    fun directIsTheStandardActionAndMapsOntoTheEngineToken() {
        val result = ShrulesCompiler.normalize("direct geoip:private")

        assertTrue(result.ok)
        assertEquals(1, result.ruleCount)
        assertEquals("bypass geoip:private", result.text)
        assertEquals(ENGINE_DIRECT_TOKEN, RuleAction.DIRECT.engineToken)
        assertEquals("direct", RuleAction.DIRECT.token)
    }

    @Test
    fun everySelectorKindCompilesWithDirect() {
        val cases = listOf(
            "direct geosite:category-ru" to SelectorKind.GEOSITE,
            "direct geoip:private" to SelectorKind.GEOIP,
            "direct domain:ru" to SelectorKind.DOMAIN,
            "direct full:example.com" to SelectorKind.FULL,
            "direct keyword:google" to SelectorKind.KEYWORD,
            "direct regexp:^ads[0-9]+\\.example" to SelectorKind.REGEXP,
            "direct 10.0.0.0/8" to SelectorKind.IP,
            "direct 1.2.3.4" to SelectorKind.IP,
            "direct .ru" to SelectorKind.BARE_DOMAIN,
            "direct example.com" to SelectorKind.BARE_DOMAIN
        )

        cases.forEach { (line, kind) ->
            val result = ShrulesCompiler.normalize(line)
            val selector = line.substringAfter(' ')

            assertTrue("$line -> ${result.errors}", result.ok)
            assertEquals("$line rule count", 1, result.ruleCount)
            assertEquals("$line text", "bypass $selector", result.text)
            assertEquals("$line kind", kind, ShrulesCompiler.classifySelector(selector))
        }
    }

    @Test
    fun directAndBypassCompileToTheSameEngineAction() {
        val selectors = listOf(
            "geosite:category-ru",
            "geoip:private",
            "domain:ru",
            "full:example.com",
            "keyword:ads",
            "regexp:^ads[0-9]+\\.",
            "10.0.0.0/8",
            "1.2.3.4",
            ".ru",
            "example.com"
        )

        selectors.forEach { selector ->
            val direct = ShrulesCompiler.normalize("direct $selector")
            val bypass = ShrulesCompiler.normalize("bypass $selector")

            assertTrue("direct $selector -> ${direct.errors}", direct.ok)
            assertEquals("direct $selector", "bypass $selector", direct.text)
            assertEquals("direct $selector", bypass.text, direct.text)
        }
    }

    @Test
    fun directTokenCarriesTheEngineBypassAction() {
        val direct = RuleAction.parse("direct")
        val bypass = RuleAction.parse("bypass")

        assertEquals(RuleAction.DIRECT, direct)
        assertEquals(RuleAction.DIRECT, bypass)
        assertEquals("bypass", direct?.engineToken)
        assertEquals(ENGINE_DIRECT_TOKEN, direct?.engineToken)
        assertEquals(direct?.engineToken, bypass?.engineToken)
    }

    @Test
    fun aRuleListUsingDirectCountsAsNonEmpty() {
        // The VPN service enables the profile whenever the compiled rule count is
        // non-zero, so `direct` rules must never normalize into "no rules".
        val result = ShrulesCompiler.normalize("direct 194.67.72.31\ndirect .reg.ru")

        assertTrue(result.ok)
        assertEquals(2, result.ruleCount)
        assertEquals("bypass 194.67.72.31\nbypass .reg.ru", result.text)
    }

    @Test
    fun blockAndProxyArePassedThroughUnchanged() {
        val result = ShrulesCompiler.normalize(
            "block geosite:category-ads-all\nproxy domain:internal.example"
        )

        assertTrue(result.ok)
        assertEquals(2, result.ruleCount)
        assertEquals(
            "block geosite:category-ads-all\nproxy domain:internal.example",
            result.text
        )
    }

    @Test
    fun legacyBypassIsStillAcceptedAsCompatSpelling() {
        val result = ShrulesCompiler.normalize("bypass geosite:category-ru")

        assertTrue(result.ok)
        assertEquals(1, result.ruleCount)
        assertEquals("bypass geosite:category-ru", result.text)
        assertEquals(RuleAction.DIRECT, RuleAction.parse("bypass"))
    }

    @Test
    fun actionMatchingIsCaseInsensitiveAndSelectorsAreUntouched() {
        val result = ShrulesCompiler.normalize("Direct GeoIP:Private")

        assertTrue(result.ok)
        // Only the action word is rewritten; the selector keeps its own casing.
        assertEquals("bypass GeoIP:Private", result.text)
    }

    @Test
    fun commentsAndBlankLinesArePreserved() {
        val text = "# geosite:category-ads-all is header docs\ndirect .ru\n\n// another comment\nblock .example\n; semicolon comment"

        val result = ShrulesCompiler.normalize(text)

        assertTrue(result.ok)
        assertEquals(2, result.ruleCount)
        assertEquals(text.replace("direct .ru", "bypass .ru"), result.text)
    }

    @Test
    fun trailingHashCommentIsStrippedFromTheRule() {
        val result = ShrulesCompiler.normalize("block domain:example.com   # trailing comment")

        assertTrue(result.ok)
        assertEquals(1, result.ruleCount)
        assertEquals("block domain:example.com", result.text)
    }

    @Test
    fun actionWithoutSelectorIsReportedWithItsLineNumber() {
        val result = ShrulesCompiler.normalize("direct\nblock domain:ads.example")

        assertFalse(result.ok)
        assertEquals(1, result.ruleCount)
        assertEquals(listOf("Line 1: \"direct\" is missing a selector"), result.errors)
    }

    @Test
    fun ruleWithoutAnActionKeepsTheProfileDefault() {
        val result = ShrulesCompiler.normalize("domain:example.com")

        assertTrue(result.ok)
        assertEquals(1, result.ruleCount)
        assertEquals("domain:example.com", result.text)
    }

    @Test
    fun catalogKindsOnlyCountsRealSelectors() {
        val text = """
            # geosite:fake-tag inside a comment must not trigger a 20 MB download
            keyword:geosite:fake-tag
            direct geosite:category-ru
            block geoip:private
        """.trimIndent()

        val kinds = ShrulesCompiler.catalogKinds(text)

        assertEquals(setOf(CatalogKind.GEOSITE, CatalogKind.GEOIP), kinds)
        assertTrue(usesCatalogs(text))
    }

    @Test
    fun commentsAndKeywordSelectorsDoNotRequireCatalogs() {
        val text = "# only comments\n// geosite:still-a-comment\nkeyword:geoip:fake\ndirect .ru"

        assertFalse(usesCatalogs(text))
        assertTrue(ShrulesCompiler.catalogKinds(text).isEmpty())
    }

    @Test
    fun theReportedListResolvesToBypassAndBlockOnly() {
        val text = listOf(
            "block geosite:category-ads-all",
            "direct geoip:private",
            "direct geosite:category-ru",
            "direct domain:ru",
            "direct domain:xn--p1ai",
            "direct domain:su",
            "direct geoip:ru"
        ).joinToString("\n")

        val summary = ShrulesCompiler.summarizeActions(ShrulesCompiler.normalize(text).text)

        assertEquals(6, summary.byAction[RuleAction.DIRECT])
        assertEquals(1, summary.byAction[RuleAction.BLOCK])
        assertNull(summary.byAction[RuleAction.PROXY])
        assertEquals(0, summary.inherited)
        assertEquals(7, summary.total)
        // `direct` means the engine's bypass action, which is what leaves the tunnel.
        assertEquals("bypass=6, block=1", summary.toString())
    }

    @Test
    fun rulesWithoutAnActionPrefixInheritTheProfileDefault() {
        // No prefix means the profile default, which for a client is proxy: such a
        // line keeps traffic inside the tunnel, so it must be visible in the log.
        val summary = ShrulesCompiler.summarizeActions("domain:ru\ndirect .su\n# comment")

        assertEquals(1, summary.byAction[RuleAction.DIRECT])
        assertEquals(1, summary.inherited)
        assertEquals(2, summary.total)
        assertEquals("bypass=1, inherited=1", summary.toString())
    }
}
