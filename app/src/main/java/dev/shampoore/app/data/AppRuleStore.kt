package dev.shampoore.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

internal const val APP_RULES_DIR = "app_rules"


private const val SELECTION_FILE = "selected.txt"


private const val SELECTION_BLOCK_FILE = "selected.block.txt"


const val CUSTOM_APP_RULE_NAME = "Selected apps"

private val PACKAGE_NAME_REGEX = Regex("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)+")

fun parsePackageList(raw: String): Set<String> {
    val packages = LinkedHashSet<String>()
    raw.removePrefix("\uFEFF").lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        if (trimmed.startsWith("#") || trimmed.startsWith("//")) return@forEach

        val hash = trimmed.indexOf('#')
        val slashes = trimmed.indexOf("//")
        val commentAt = listOf(hash, slashes).filter { it >= 0 }.minOrNull()
        val candidate = (commentAt?.let { trimmed.substring(0, it) } ?: trimmed).trim()
        if (candidate.isNotEmpty() && PACKAGE_NAME_REGEX.matches(candidate)) {
            packages.add(candidate)
        }
    }
    return packages
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean
)

data class AppSelectionResult(
    val packageCount: Int = 0,
    val error: String? = null
) {
    val success: Boolean get() = error == null
}










class AppRuleStore(private val rulesDir: File) {
    constructor(context: Context) : this(File(context.filesDir, APP_RULES_DIR))

    private val lock = Any()

    private val bypassFile: File get() = File(ensureDir(), SELECTION_FILE)

    private val blockFile: File get() = File(ensureDir(), SELECTION_BLOCK_FILE)

    suspend fun bypassPackages(): Set<String> = withContext(Dispatchers.IO) {
        synchronized(lock) { read(bypassFile) }
    }

    suspend fun blockedPackages(): Set<String> = withContext(Dispatchers.IO) {
        synchronized(lock) { read(blockFile) }
    }

    suspend fun saveSelection(
        bypass: Set<String>,
        blocked: Set<String>
    ): AppSelectionResult = withContext(Dispatchers.IO) {
        val validBypass = bypass.filter { PACKAGE_NAME_REGEX.matches(it) }.toSet()
        val validBlocked = blocked.filter { PACKAGE_NAME_REGEX.matches(it) }.toSet() - validBypass
        synchronized(lock) {
            write(bypassFile, validBypass)
            write(blockFile, validBlocked)
        }
        AppSelectionResult(packageCount = validBypass.size + validBlocked.size)
    }

    private fun read(file: File): Set<String> {
        if (!file.exists()) return emptySet()
        return runCatching { parsePackageList(file.readText(Charsets.UTF_8)) }
            .getOrDefault(emptySet())
    }

    private fun write(file: File, packages: Set<String>) {
        val content = if (packages.isEmpty()) {
            ""
        } else {
            packages.sorted().joinToString("\n", postfix = "\n")
        }
        FileOutputStream(file).use { output -> output.write(content.toByteArray(Charsets.UTF_8)) }
    }

    private fun ensureDir(): File = rulesDir.apply { if (!exists()) mkdirs() }
}
