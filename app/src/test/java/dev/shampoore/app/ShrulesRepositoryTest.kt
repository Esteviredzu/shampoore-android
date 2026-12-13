package dev.shampoore.app

import dev.shampoore.app.data.RuleAction
import dev.shampoore.app.data.SHRULES_PROFILE_NAME
import dev.shampoore.app.data.ShrulesCompiler
import dev.shampoore.app.data.ShrulesEngine
import dev.shampoore.app.data.ShrulesRepository
import dev.shampoore.app.data.jsonQuote
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The exact rule list from the bug report: seven non-empty lines. */
private val REPORTED_RULES = listOf(
    "block geosite:category-ads-all",
    "direct geoip:private",
    "direct geosite:category-ru",
    "direct domain:ru",
    "direct domain:xn--p1ai",
    "direct domain:su",
    "direct geoip:ru"
).joinToString("\n")

/**
 * Stand-in for the Go core.
 *
 * The rule count mirrors the local-rule semantics (one rule per non-empty line)
 * so the test can assert the number that crosses the JNI boundary. The real
 * engine resolves `geosite:`/`geoip:` tags into many concrete selectors, which is
 * why a device reports more rules than the number of text lines.
 */
private class FakeEngine : ShrulesEngine {
    val calls = mutableListOf<String>()
    var enabled: Boolean? = null
    var compiledText: String? = null
    var compiledDir: String? = null
    var compileCount = 0
    var reloads = 0

    override fun compileRuleText(name: String, text: String, dir: String): String {
        calls += "compileRuleText"
        compileCount++
        compiledText = text
        compiledDir = dir
        val rules = ShrulesCompiler.normalize(text).ruleCount
        val out = File(dir, "$name.shrules")
        out.parentFile?.mkdirs()
        out.writeBytes("shrules".toByteArray())
        return """{"ok":true,"rules":$rules,"bytes":${out.length()},"path":${jsonQuote(out.absolutePath)}}"""
    }

    override fun initRules(dir: String) {
        calls += "initRules"
    }

    override fun setRuleEnabled(name: String, on: Boolean): String {
        calls += "setRuleEnabled"
        if (name != SHRULES_PROFILE_NAME) return "rule \"$name\" not found"
        enabled = on
        return ""
    }

    override fun reloadRules(): String {
        calls += "reloadRules"
        reloads++
        return getRules()
    }

    override fun getRules(): String {
        val rules = compiledText?.let { ShrulesCompiler.normalize(it).ruleCount } ?: return "[]"
        return """[{"name":${jsonQuote(SHRULES_PROFILE_NAME)},"count":$rules,"enabled":${enabled == true}}]"""
    }

    override fun setRuleCatalogs(sites: ByteArray, ips: ByteArray) = Unit
}

class ShrulesRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun repository(engine: FakeEngine = FakeEngine()) =
        ShrulesRepository(tempFolder.root, engine) to engine

    @Test
    fun theReportedRuleListCountsAsSevenRules() {
        val normalized = ShrulesCompiler.normalize(REPORTED_RULES)

        assertTrue(normalized.errors.toString(), normalized.ok)
        assertEquals(7, normalized.ruleCount)
        assertEquals("bypass geoip:private", normalized.text.lineSequence().elementAt(1))
    }

    @Test
    fun compileWritesTheArtifactAndReportsSevenRules() = runBlocking {
        val (repository, engine) = repository()

        val status = repository.compile(REPORTED_RULES)

        assertTrue("compile failed: ${status.error}", status.ok)
        assertEquals(7, status.rules)
        assertEquals(repository.rulesDir.absolutePath, engine.compiledDir)
        assertEquals(1, engine.compileCount)

        val artifact = File(repository.rulesDir, "$SHRULES_PROFILE_NAME.shrules")
        assertTrue("artifact was not written to ${artifact.absolutePath}", artifact.exists())
        assertTrue(artifact.length() > 0L)
        assertEquals(true, engine.enabled)
    }

    @Test
    fun syncProfileAfterSaveReportsSevenInsteadOfZero() = runBlocking {
        val (repository, engine) = repository()
        repository.writeDraft(REPORTED_RULES)

        // The Save button: compile and enable.
        val saved = repository.compile(REPORTED_RULES)
        assertEquals(7, saved.rules)

        // The next sync finds the artifact already on disk and must not claim 0.
        val synced = repository.syncProfile()

        assertNotNull(synced)
        assertEquals(7, synced?.rules)
        assertEquals(1, engine.compileCount)
        assertEquals(true, engine.enabled)
    }

    @Test
    fun syncProfileCompilesTheSameDraftWithTheSameCounter() = runBlocking {
        val (repository, engine) = repository()
        repository.writeDraft(REPORTED_RULES)

        val synced = repository.syncProfile()

        assertEquals(7, synced?.rules)
        assertEquals(1, engine.compileCount)
        // The draft keeps the standard `direct` spelling the user typed, while the
        // engine receives the normalized text with the same rule count.
        val draft = repository.readDraft()
        assertEquals(7, ShrulesCompiler.normalize(draft).ruleCount)
        assertEquals(ShrulesCompiler.normalize(draft).text, engine.compiledText)
        assertTrue(engine.compiledText!!.contains("block geosite:category-ads-all"))
        assertEquals(true, engine.enabled)
        assertTrue(File(tempFolder.root, "shrules/shrules.rules").exists())
    }

    @Test
    fun emptyRulesDisableTheProfile() = runBlocking {
        val (repository, engine) = repository()

        assertNull(repository.syncProfile())

        assertEquals(false, engine.enabled)
        assertEquals(0, engine.compileCount)
    }

    @Test
    fun initRulesRunsBeforeCompileAndEnable() = runBlocking {
        val (repository, engine) = repository()
        repository.writeDraft(REPORTED_RULES)

        // The VPN start sequence: register the directory, then compile and enable.
        repository.initRules()
        repository.syncProfile()

        val order = engine.calls
        assertTrue("initRules must precede compile: $order",
            order.indexOf("initRules") < order.indexOf("compileRuleText"))
        assertTrue("compile must precede setRuleEnabled: $order",
            order.indexOf("compileRuleText") < order.indexOf("setRuleEnabled"))
        assertTrue("setRuleEnabled must precede reloadRules: $order",
            order.indexOf("setRuleEnabled") < order.lastIndexOf("reloadRules"))
    }

    @Test
    fun theEngineReceivesBypassRulesAndNeverProxy() = runBlocking {
        val (repository, engine) = repository()
        repository.writeDraft(REPORTED_RULES)

        repository.syncProfile()

        // What crosses the JNI boundary is the normalized text: every `direct` line
        // is the engine's `bypass` action (geofilter.ActionBypass), never `proxy`.
        val sent = engine.compiledText!!
        val summary = ShrulesCompiler.summarizeActions(sent)
        assertEquals(6, summary.byAction[RuleAction.DIRECT])
        assertEquals(1, summary.byAction[RuleAction.BLOCK])
        assertNull(summary.byAction[RuleAction.PROXY])
        assertEquals(0, summary.inherited)
        assertEquals("bypass=6, block=1", summary.toString())
        assertFalse("the standard token must not reach the engine: $sent", sent.contains("direct "))
        assertFalse("no rule may inherit the proxy default: $sent", sent.contains("proxy"))
    }
}
