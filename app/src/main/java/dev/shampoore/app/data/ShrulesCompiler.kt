package dev.shampoore.app.data

import java.util.Locale












const val ENGINE_DIRECT_TOKEN = "bypass"


enum class RuleAction(val token: String, val engineToken: String) {
    
    DIRECT("direct", ENGINE_DIRECT_TOKEN),

    
    BLOCK("block", "block"),

    
    PROXY("proxy", "proxy");

    companion object {
        
        const val LEGACY_DIRECT_TOKEN = "bypass"

        
        fun parse(word: String): RuleAction? {
            val lower = word.lowercase(Locale.ROOT)
            if (lower == LEGACY_DIRECT_TOKEN) return DIRECT
            return entries.firstOrNull { it.token == lower }
        }
    }
}


enum class SelectorKind(val prefix: String?) {
    GEOSITE("geosite:"),
    GEOIP("geoip:"),
    DOMAIN("domain:"),
    FULL("full:"),
    KEYWORD("keyword:"),
    REGEXP("regexp:"),

    
    IP(null),

    
    BARE_DOMAIN(null)
}


data class ShrulesNormalizeResult(
    val text: String,
    val ruleCount: Int,
    val errors: List<String>
) {
    val ok: Boolean get() = errors.isEmpty()
}








data class RuleActionSummary(
    val byAction: Map<RuleAction, Int>,
    val inherited: Int
) {
    val total: Int get() = byAction.values.sum() + inherited

    override fun toString(): String {
        val body = byAction.entries
            .sortedBy { it.key.ordinal }
            .joinToString(", ") { "${it.key.engineToken}=${it.value}" }
        return if (inherited > 0) "$body, inherited=$inherited" else body
    }
}


















object ShrulesCompiler {

    






    fun normalize(text: String): ShrulesNormalizeResult {
        val errors = mutableListOf<String>()
        val out = StringBuilder(text.length)
        var count = 0

        text.split('\n').forEachIndexed { index, raw ->
            val lineNo = index + 1
            if (index > 0) out.append('\n')

            val body = stripComment(raw)
            if (body.isEmpty()) {
                
                out.append(raw)
                return@forEachIndexed
            }

            val split = splitAction(body)
            val action = split?.first
            val selector = split?.second ?: body

            if (selector.isEmpty()) {
                errors += if (action != null) {
                    "Line $lineNo: \"${action.token}\" is missing a selector"
                } else {
                    "Line $lineNo: empty rule"
                }
                out.append(raw)
                return@forEachIndexed
            }

            count++
            if (action != null) {
                out.append(action.engineToken).append(' ').append(selector)
            } else {
                out.append(selector)
            }
        }

        return ShrulesNormalizeResult(
            text = out.toString(),
            ruleCount = count,
            errors = errors
        )
    }

    






    fun summarizeActions(text: String): RuleActionSummary {
        val counts = mutableMapOf<RuleAction, Int>()
        var inherited = 0
        text.split('\n').forEach { raw ->
            val body = stripComment(raw)
            if (body.isEmpty()) return@forEach
            val action = splitAction(body)?.first
            if (action == null) {
                inherited++
            } else {
                counts[action] = (counts[action] ?: 0) + 1
            }
        }
        return RuleActionSummary(counts, inherited)
    }

    
    fun catalogKinds(text: String): Set<CatalogKind> {
        val kinds = mutableSetOf<CatalogKind>()
        text.split('\n').forEach { raw ->
            val body = stripComment(raw)
            if (body.isEmpty()) return@forEach
            val selector = splitAction(body)?.second ?: body
            when (classifySelector(selector)) {
                SelectorKind.GEOSITE -> kinds += CatalogKind.GEOSITE
                SelectorKind.GEOIP -> kinds += CatalogKind.GEOIP
                else -> Unit
            }
        }
        return kinds
    }

    
    fun classifySelector(selector: String): SelectorKind {
        val lower = selector.lowercase(Locale.ROOT)
        SelectorKind.entries.forEach { kind ->
            val prefix = kind.prefix
            if (prefix != null && lower.startsWith(prefix)) return kind
        }
        return if (isIpLike(selector)) SelectorKind.IP else SelectorKind.BARE_DOMAIN
    }

    




    private fun splitAction(body: String): Pair<RuleAction, String>? {
        val cut = body.indexOfFirst { it == ' ' || it == '\t' }
        val word = if (cut < 0) body else body.substring(0, cut)
        val action = RuleAction.parse(word) ?: return null
        val rest = if (cut < 0) "" else body.substring(cut + 1).trim()
        return action to rest
    }

    
    private fun stripComment(line: String): String {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("#") || trimmed.startsWith("//") || trimmed.startsWith(";")) {
            return ""
        }
        val hash = trimmed.indexOf('#')
        return if (hash < 0) trimmed else trimmed.substring(0, hash).trim()
    }

    
    private fun isIpLike(value: String): Boolean {
        val body = value.substringBefore('/')
        if (body.isEmpty()) return false
        val octets = body.split('.')
        if (octets.size == 4 && octets.all { part -> part.isNotEmpty() && part.all(Char::isDigit) }) {
            return true
        }
        if (!body.contains(':')) return false
        return body.all { it.isDigit() || it in "abcdefABCDEF:." }
    }
}

