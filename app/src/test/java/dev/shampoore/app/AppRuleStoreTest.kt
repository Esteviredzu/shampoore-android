package dev.shampoore.app

import dev.shampoore.app.data.AppRuleStore
import dev.shampoore.app.data.parsePackageList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppRuleStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun store() = AppRuleStore(File(tempFolder.root, "app_rules"))

    // ---------------------------------------------------------------- parser

    @Test
    fun parserIgnoresCommentsBlankLinesAndDuplicates() {
        val raw = """
            # banks
            // marketplaces

              com.example.bank
            com.example.shop
            com.example.bank
            not a package
            com..broken
            com.example.app # trailing comment
        """.trimIndent()

        assertEquals(
            linkedSetOf(
                "com.example.bank",
                "com.example.shop",
                "com.example.app"
            ),
            parsePackageList(raw)
        )
    }

    @Test
    fun parserAcceptsUnderscoresDigitsAndSingleLetterSegments() {
        val raw = "a.b\ncom.example_app.app_2\n123.456\ncom.example-app\ncom.example/app\n"

        assertEquals(
            linkedSetOf("a.b", "com.example_app.app_2", "123.456"),
            parsePackageList(raw)
        )
    }

    @Test
    fun parserHandlesBomAndCrlfLineEndings() {
        val raw = "\uFEFFcom.example.one\r\ncom.example.two\r\n\r\n"

        assertEquals(
            linkedSetOf("com.example.one", "com.example.two"),
            parsePackageList(raw)
        )
    }

    @Test
    fun parserSkipsLinesWithoutAValidPackageName() {
        val raw = """
            #
            //
            com
            .com
            com.
            com..example
            com.example.
            com example.app
        """.trimIndent()

        assertTrue(parsePackageList(raw).isEmpty())
    }

    // ------------------------------------------------------------- selection

    @Test
    fun selectionIsSavedAndPersisted() = runBlocking {
        val store = store()

        val result = store.saveSelection(
            bypass = setOf("com.example.bank", "com.example.shop"),
            blocked = setOf("com.example.game")
        )
        assertTrue(result.success)
        assertEquals(3, result.packageCount)

        val reloaded = store()
        assertEquals(
            setOf("com.example.bank", "com.example.shop"),
            reloaded.bypassPackages()
        )
        assertEquals(setOf("com.example.game"), reloaded.blockedPackages())
    }

    @Test
    fun bypassWinsOverBlockedAndInvalidNamesAreDropped() = runBlocking {
        val store = store()

        store.saveSelection(
            bypass = setOf("com.example.bank"),
            blocked = setOf("com.example.bank", "com.example.game", "not a package")
        )

        assertEquals(setOf("com.example.bank"), store.bypassPackages())
        assertEquals(setOf("com.example.game"), store.blockedPackages())
    }

    @Test
    fun selectionCanBeCleared() = runBlocking {
        val store = store()

        store.saveSelection(setOf("com.example.bank"), setOf("com.example.game"))
        store.saveSelection(emptySet(), emptySet())

        assertTrue(store.bypassPackages().isEmpty())
        assertTrue(store.blockedPackages().isEmpty())
    }
}
