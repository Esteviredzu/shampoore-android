 package dev.shampoore.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mobile.Mobile
import java.io.File


const val SHRULES_PROFILE_NAME = "local"

private const val RULES_DIR = "rules"
private const val CATALOGS_DIR = "catalogs"
private const val DRAFT_FILE = "shrules/shrules.rules"
private const val GEOSITE_FILE = "geosite.dat"
private const val GEOIP_FILE = "geoip.dat"
private const val TAG = "ShrulesRepository"

enum class CatalogKind(val file: String, val label: String) {
    GEOSITE(GEOSITE_FILE, "geosite.dat"),
    GEOIP(GEOIP_FILE, "geoip.dat")
}


data class ShrulesCompileStatus(
    val ok: Boolean,
    val rules: Int = 0,
    val bytes: Long = 0L,
    val digest: String? = null,
    val path: String? = null,
    val needsDat: Boolean = false,
    val error: String? = null,
    val updatedAt: Long = 0L
)

data class CatalogDownloadResult(
    val bytes: Long = 0L,
    val updatedAt: Long = 0L,
    val error: String? = null
) {
    val success: Boolean get() = error == null
}








interface ShrulesEngine {
    fun compileRuleText(name: String, text: String, dir: String): String

    fun initRules(dir: String)

    fun setRuleEnabled(name: String, on: Boolean): String

    fun reloadRules(): String

    fun getRules(): String

    fun setRuleCatalogs(sites: ByteArray, ips: ByteArray)
}


object MobileShrulesEngine : ShrulesEngine {
    override fun compileRuleText(name: String, text: String, dir: String): String =
        Mobile.compileRuleText(name, text, dir)

    override fun initRules(dir: String) {
        Mobile.initRules(dir)
    }

    override fun setRuleEnabled(name: String, on: Boolean): String =
        Mobile.setRuleEnabled(name, on)

    override fun reloadRules(): String = Mobile.reloadRules()

    override fun getRules(): String = Mobile.getRules()

    override fun setRuleCatalogs(sites: ByteArray, ips: ByteArray) {
        Mobile.setRuleCatalogs(sites, ips)
    }
}











class ShrulesRepository(
    private val rootDir: File,
    private val engine: ShrulesEngine = MobileShrulesEngine
) {
    constructor(context: Context) : this(context.filesDir)

    val rulesDir: File
        get() = File(rootDir, RULES_DIR).apply { if (!exists()) mkdirs() }

    val catalogsDir: File
        get() = File(rootDir, CATALOGS_DIR).apply { if (!exists()) mkdirs() }

    private val draftFile: File
        get() = File(rootDir, DRAFT_FILE)

    fun geositeFile(): File = File(catalogsDir, GEOSITE_FILE)

    fun geoipFile(): File = File(catalogsDir, GEOIP_FILE)

    fun profileFile(name: String = SHRULES_PROFILE_NAME): File = File(rulesDir, "$name.shrules")

    fun catalogFile(kind: CatalogKind): File =
        if (kind == CatalogKind.GEOSITE) geositeFile() else geoipFile()

    



    suspend fun readDraft(): String = withContext(Dispatchers.IO) {
        runCatching { draftFile.takeIf { it.exists() }?.readText(Charsets.UTF_8) }
            .getOrNull()
            .orEmpty()
    }

    suspend fun writeDraft(text: String) = withContext(Dispatchers.IO) {
        val dest = draftFile
        dest.parentFile?.mkdirs()
        writeAtomic(dest, text.toByteArray(Charsets.UTF_8))
    }

    
    suspend fun installCachedCatalogs() = withContext(Dispatchers.IO) {
        val sites = readCached(geositeFile())
        val ips = readCached(geoipFile())
        if (sites == null && ips == null) return@withContext
        runCatching {
            engine.setRuleCatalogs(sites ?: ByteArray(0), ips ?: ByteArray(0))
        }
    }

    







    suspend fun compile(
        text: String,
        name: String = SHRULES_PROFILE_NAME,
        apply: Boolean = true
    ): ShrulesCompileStatus = withContext(Dispatchers.IO) {
        if (text.isBlank()) {
            profileFile(name).takeIf { it.exists() }?.delete()
            if (apply) activate(false, name)
            return@withContext ShrulesCompileStatus(ok = true, rules = 0)
        }
        if (usesCatalogs(text)) installCachedCatalogs()
        val normalized = ShrulesCompiler.normalize(text)
        if (!normalized.ok) {
            return@withContext ShrulesCompileStatus(
                ok = false,
                error = normalized.errors.joinToString("; ")
            )
        }
        val raw = runCatching {
            engine.compileRuleText(name, normalized.text, rulesDir.absolutePath)
        }
            .getOrElse {
                return@withContext ShrulesCompileStatus(
                    ok = false,
                    error = it.message ?: "Rule compilation failed"
                )
            }
        val status = parseCompileResult(raw)
        if (status.ok) {
            val outFile = profileFile(name)
            val actions = ShrulesCompiler.summarizeActions(normalized.text)
            Log.i(
                TAG,
                "compiled ${status.rules} rule(s) into ${outFile.absolutePath} " +
                    "(${outFile.length()} bytes); actions=$actions"
            )
            if (actions.inherited > 0) {
                Log.w(
                    TAG,
                    "${actions.inherited} rule(s) have no action prefix and inherit the profile " +
                        "default (proxy, i.e. tunnelled); write direct/block/proxy explicitly"
                )
            }
            val reported = status.path
            if (reported != null && reported != outFile.absolutePath) {
                Log.w(TAG, "the engine wrote $reported but the app expects ${outFile.absolutePath}")
            }
        } else {
            Log.w(TAG, "rule compilation failed: ${status.error} (needs_dat=${status.needsDat})")
        }
        if (status.ok && apply) activate(true, name)
        status
    }

    









    suspend fun activate(enabled: Boolean, name: String = SHRULES_PROFILE_NAME) =
        withContext(Dispatchers.IO) {
            runCatching { engine.initRules(rulesDir.absolutePath) }
                .onFailure { Log.w(TAG, "initRules failed", it) }

            val enableError = runCatching { engine.setRuleEnabled(name, enabled) }
                .onFailure { Log.w(TAG, "setRuleEnabled failed", it) }
                .getOrNull()
            if (!enableError.isNullOrBlank()) {
                Log.w(TAG, "setRuleEnabled($name, $enabled) rejected: $enableError")
            }

            
            val reloadResult = runCatching { engine.reloadRules() }
                .onFailure { Log.w(TAG, "reloadRules failed", it) }
                .getOrNull()
            if (reloadResult != null && !reloadResult.startsWith("[")) {
                Log.w(TAG, "reloadRules reported: $reloadResult")
            }

            Log.i(TAG, "rule profile \"$name\" enabled=$enabled")
        }

    






    suspend fun initRules(): List<String> = withContext(Dispatchers.IO) {
        runCatching { engine.initRules(rulesDir.absolutePath) }
            .onFailure { Log.w(TAG, "initRules(${rulesDir.absolutePath}) failed", it) }
        val loaded = coreProfileNames()
        Log.i(TAG, "initRules: dir=${rulesDir.absolutePath} profiles=$loaded")
        loaded
    }

    










    suspend fun syncProfile(): ShrulesCompileStatus? = withContext(Dispatchers.IO) {
        val text = readDraft()
        val draftRules = ShrulesCompiler.normalize(text).ruleCount
        Log.i(
            TAG,
            "syncProfile: draft=${draftFile.absolutePath} steps=$draftRules " +
                "chars=${text.length} artifact=${profileFile(SHRULES_PROFILE_NAME).exists()}"
        )
        if (text.isBlank()) {
            Log.i(TAG, "syncProfile: the rule list is empty, disabling the profile")
            profileFile(SHRULES_PROFILE_NAME).takeIf { it.exists() }?.delete()
            activate(false)
            return@withContext null
        }
        if (usesCatalogs(text)) installCachedCatalogs()
        var compiled: ShrulesCompileStatus? = null
        if (!profileFile(SHRULES_PROFILE_NAME).exists()) {
            Log.i(TAG, "syncProfile: no compiled artifact, compiling the saved rules")
            compiled = compile(text, apply = false)
            if (!compiled.ok) {
                Log.w(TAG, "syncProfile: compilation failed, rules stay off: ${compiled.error}")
                activate(false)
                return@withContext compiled
            }
        }
        activate(true)
        
        
        val effective = compiled ?: installedStatus()
        val loaded = effective?.rules ?: 0
        if (loaded == 0) {
            Log.w(
                TAG,
                "syncProfile: the core reports 0 rules for \"$SHRULES_PROFILE_NAME\"; " +
                    "loaded profiles=${coreProfileNames()}"
            )
        }
        Log.i(TAG, "syncProfile: enabling the profile for $loaded compiled rule(s)")
        effective
    }

    
    suspend fun downloadCatalog(
        url: String,
        kind: CatalogKind,
        onProgress: ((read: Long, total: Long) -> Unit)? = null
    ): CatalogDownloadResult = withContext(Dispatchers.IO) {
        val normalized = normalizeRuleUrl(url)
        if (!isSupportedRuleUrl(normalized)) {
            return@withContext CatalogDownloadResult(
                error = "Enter a valid http:// or https:// link"
            )
        }
        val download = RuleDownloader.downloadBytes(
            normalized,
            onProgress = { read, total -> onProgress?.invoke(read, total) }
        )
        if (!download.success) {
            return@withContext CatalogDownloadResult(error = download.error ?: "Download failed")
        }
        val bytes = download.bytes
        if (bytes == null || bytes.isEmpty()) {
            return@withContext CatalogDownloadResult(error = "The downloaded catalog is empty")
        }
        val dest = catalogFile(kind)
        writeAtomic(dest, bytes)
        installCachedCatalogs()
        CatalogDownloadResult(bytes = bytes.size.toLong(), updatedAt = dest.lastModified())
    }

    
    suspend fun hasCatalog(kind: CatalogKind): Boolean = withContext(Dispatchers.IO) {
        val file = catalogFile(kind)
        file.exists() && file.length() > 0L
    }

    



    suspend fun installedStatus(name: String = SHRULES_PROFILE_NAME): ShrulesCompileStatus? =
        withContext(Dispatchers.IO) {
            val file = profileFile(name)
            if (!file.exists()) return@withContext null
            ShrulesCompileStatus(
                ok = true,
                rules = coreRuleCount(name),
                bytes = file.length(),
                path = file.absolutePath,
                updatedAt = file.lastModified()
            )
        }

    
    private fun coreRuleSets(): List<Pair<String, Int>> = runCatching {
        val doc = parseJson(engine.getRules()) as? JsonValue.Arr ?: return@runCatching emptyList()
        doc.values.mapNotNull { item ->
            val set = item as? JsonValue.Obj ?: return@mapNotNull null
            val name = set.string("name") ?: return@mapNotNull null
            name to (set.long("count")?.toInt() ?: 0)
        }
    }.getOrDefault(emptyList())

    
    private fun coreRuleCount(name: String): Int =
        coreRuleSets().firstOrNull { it.first == name }?.second ?: 0

    
    private fun coreProfileNames(): List<String> = coreRuleSets().map { it.first }

    private fun readCached(file: File): ByteArray? =
        file.takeIf { it.exists() && it.length() > 0L }
            ?.let { runCatching { it.readBytes() }.getOrNull() }

    private fun writeAtomic(dest: File, bytes: ByteArray) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, ".${dest.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun parseCompileResult(raw: String?): ShrulesCompileStatus {
        val text = raw?.trim().orEmpty()
        if (!text.startsWith("{")) {
            return ShrulesCompileStatus(
                ok = false,
                error = text.ifBlank { "The rule engine returned an empty response" }
            )
        }
        val obj = parseJson(text) as? JsonValue.Obj
            ?: return ShrulesCompileStatus(ok = false, error = text)
        val ok = obj.boolean("ok") ?: false
        return ShrulesCompileStatus(
            ok = ok,
            rules = obj.long("rules")?.toInt() ?: 0,
            bytes = obj.long("bytes") ?: 0L,
            digest = obj.string("digest")?.takeIf { it.isNotBlank() },
            path = obj.string("path")?.takeIf { it.isNotBlank() },
            needsDat = obj.boolean("needs_dat") ?: false,
            error = obj.string("error")?.takeIf { it.isNotBlank() },
            updatedAt = if (ok) System.currentTimeMillis() else 0L
        )
    }
}


internal fun usesCatalogs(text: String): Boolean = ShrulesCompiler.catalogKinds(text).isNotEmpty()


