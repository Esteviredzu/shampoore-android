package dev.shampoore.app.data

import java.net.URI
import java.util.Locale

private const val GITHUB_HOST = "github.com"
private const val RAW_GITHUB_HOST = "raw.githubusercontent.com"


internal fun normalizeRuleUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed

    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return trimmed
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return trimmed
    if (scheme != "http" && scheme != "https") return trimmed

    val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return trimmed
    if (host == RAW_GITHUB_HOST) return trimmed
    if (host != GITHUB_HOST) return trimmed

    val segments = uri.rawPath
        ?.trim('/')
        ?.split('/')
        ?.filter { it.isNotEmpty() }
        ?: return trimmed
    if (segments.size < 5) return trimmed

    val marker = segments[2].lowercase(Locale.ROOT)
    if (marker != "blob" && marker != "raw") return trimmed

    val user = segments[0]
    val repo = segments[1]
    val rest = segments.drop(3).joinToString("/")
    return "https://$RAW_GITHUB_HOST/$user/$repo/$rest"
}


internal fun isSupportedRuleUrl(raw: String): Boolean {
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
    if (scheme != "http" && scheme != "https") return false
    return !uri.host.isNullOrBlank()
}
