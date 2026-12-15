package dev.shampoore.app.data

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.Locale
import java.util.zip.Inflater

internal data class SubscriptionPayloadResult(
    val routes: List<SubscriptionRoute> = emptyList(),
    val error: String? = null
) {
    val success: Boolean get() = error == null
}

internal const val SHAMPOORE_LINK_PREFIX = "shampoore://"
internal const val DEFAULT_OFFLINE_BUNDLE_NAME = "Imported group"

internal data class OfflineBundleResult(
    val name: String = DEFAULT_OFFLINE_BUNDLE_NAME,
    val routes: List<SubscriptionRoute> = emptyList(),
    val error: String? = null
) {
    val success: Boolean get() = error == null
}







internal object SubscriptionPayloadParser {

    fun parse(
        raw: String,
        subscriptionId: String,
        linkProvider: SubscriptionLinkProvider
    ): SubscriptionPayloadResult {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) {
            return SubscriptionPayloadResult(error = "The subscription response is empty")
        }
        val links = try {
            linkProvider.links(trimmed)
        } catch (e: Exception) {
            return SubscriptionPayloadResult(
                error = e.message?.takeIf { it.isNotBlank() } ?: "Invalid subscription response"
            )
        }.map { it.trim() }
            .filter { it.startsWith(SHAMPOORE_LINK_PREFIX) }
        if (links.isEmpty()) {
            return SubscriptionPayloadResult(error = "The subscription contains no configurations")
        }
        return SubscriptionPayloadResult(routes = routesFromLinks(links, subscriptionId))
    }

    fun parseOfflineBundle(
        raw: String,
        subscriptionId: String,
        linkProvider: SubscriptionLinkProvider
    ): OfflineBundleResult {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) {
            return OfflineBundleResult(error = "The bundle is empty")
        }
        val name = offlineBundleName(trimmed)
        val links = try {
            linkProvider.links(trimmed)
        } catch (e: Exception) {
            return OfflineBundleResult(
                name = name,
                error = e.message?.takeIf { it.isNotBlank() } ?: "Invalid offline bundle"
            )
        }.map { it.trim() }
            .filter { it.startsWith(SHAMPOORE_LINK_PREFIX) }
        if (links.isEmpty()) {
            return OfflineBundleResult(name = name, error = "The bundle contains no shampoore:// links")
        }
        return OfflineBundleResult(
            name = name,
            routes = routesFromLinks(links, subscriptionId)
        )
    }

    private fun offlineBundleName(trimmed: String): String {
        if (!trimmed.startsWith("{")) return DEFAULT_OFFLINE_BUNDLE_NAME
        val obj = runCatching { parseJson(trimmed) as? JsonValue.Obj }.getOrNull()
            ?: return DEFAULT_OFFLINE_BUNDLE_NAME
        return obj.string("name")?.trim()?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_OFFLINE_BUNDLE_NAME
    }

    private fun routesFromLinks(
        links: List<String>,
        subscriptionId: String
    ): List<SubscriptionRoute> = links.mapIndexed { index, link ->
        SubscriptionRoute(
            subscriptionId = subscriptionId,
            name = routeNameFromLink(link) ?: "Route ${index + 1}",
            summary = routeSummaryFromLink(link),
            source = link
        )
    }
}


internal fun routeTransportLabel(source: String): String =
    transportLabel(transportTypeFromSource(source))





internal fun routeNameFromLink(link: String): String? {
    val trimmed = link.trim()
    if (trimmed.startsWith(SHAMPOORE_LINK_PREFIX)) {
        val fragment = trimmed.substringAfter('#', "")
        if (fragment.isNotEmpty()) {
            decodeFragment(fragment).takeIf { it.isNotEmpty() }?.let { return it }
        }
        val params = parseQueryParams(trimmed.substringAfter('?', "").substringBefore('#'))
        params["name"]?.takeIf { it.isNotEmpty() }?.let { return it }
        params["type"]?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    decodePackedSourceJson(trimmed)?.let { json -> payloadRouteName(json)?.let { return it } }
    return runCatching { URI(trimmed).host }.getOrNull()?.takeIf { it.isNotEmpty() }
}

private fun routeSummaryFromLink(link: String): String {
    val params = parseQueryParams(link.substringAfter('?', "").substringBefore('#'))
    val encrypted = !params["pw"].isNullOrEmpty() ||
        !params["encryption_password"].isNullOrEmpty()
    val label = routeTransportLabel(link)
    return if (encrypted) "$label · Encrypted" else label
}

private fun transportTypeFromSource(source: String): String? {
    val trimmed = source.trim()
    if (trimmed.startsWith("{")) {
        val obj = runCatching { parseJson(trimmed) as? JsonValue.Obj }.getOrNull() ?: return null
        val direct = obj.string("type") ?: obj.string("transport_kind")
        if (!direct.isNullOrBlank()) return direct.trim()
        val transport = obj.obj("transport") ?: return null
        return (transport.string("type") ?: transport.string("kind"))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
    if (trimmed.startsWith(SHAMPOORE_LINK_PREFIX)) {
        val params = parseQueryParams(trimmed.substringAfter('?', "").substringBefore('#'))
        params["type"]?.takeIf { it.isNotBlank() }?.let { return it }
        
        
        decodePackedSourceJson(trimmed)?.let { json -> return packedTransportType(json) }
        return runCatching { URI(trimmed).host }.getOrNull()?.takeIf { it.isNotBlank() }
    }
    return null
}

internal fun transportLabel(type: String?): String {
    val raw = type?.trim()?.takeIf { it.isNotEmpty() } ?: return "Unknown"
    val normalized = raw.lowercase(Locale.ROOT).replace('-', '_')
    return when {
        normalized.contains("livekit") -> "LiveKit"
        normalized.contains("silo") -> "Silo"
        normalized == "raw_ws" || normalized == "rawws" ||
            normalized == "websocket" || normalized == "ws" -> "RawWS"
        normalized == "yandex" -> "Yandex"
        normalized == "yandex_telemost_raw" -> "Telemost Raw"
        normalized == "yandex_telemost_squares" -> "Telemost Squares"
        normalized == "multi" -> "Multi"
        else -> raw
    }
}

private fun parseQueryParams(raw: String): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    val out = mutableMapOf<String, String>()
    for (pair in raw.split("&")) {
        val idx = pair.indexOf('=')
        if (idx <= 0) continue
        val key = decodeUrlComponent(pair.substring(0, idx))
        if (key.isEmpty()) continue
        out[key] = decodeUrlComponent(pair.substring(idx + 1))
    }
    return out
}

private fun decodeFragment(raw: String): String =
    
    
    decodeUrlComponent(raw.replace("+", "%2B"))

private fun decodeUrlComponent(raw: String): String =
    runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)








internal fun decodePackedSourceJson(source: String): String? {
    val trimmed = source.trim()
    val afterScheme = if (trimmed.startsWith(SHAMPOORE_LINK_PREFIX)) {
        trimmed.substring(SHAMPOORE_LINK_PREFIX.length)
    } else {
        trimmed
    }
    val host = afterScheme
        .substringBefore('#')
        .substringBefore('?')
        .substringBefore('/')
        .trim()
    if (host.length < 8 || !host.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
        return null
    }
    val padded = host + "=".repeat((4 - host.length % 4) % 4)
    val raw = runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull() ?: return null
    val text = inflateZlib(raw)?.toString(Charsets.UTF_8)?.trim() ?: return null
    return text.takeIf { it.startsWith('[') || it.startsWith('{') }
}

private fun inflateZlib(data: ByteArray): ByteArray? {
    val inflater = Inflater()
    try {
        inflater.setInput(data)
        val out = ByteArrayOutputStream(data.size * 4)
        val buffer = ByteArray(8192)
        while (!inflater.finished()) {
            val produced = inflater.inflate(buffer)
            if (produced > 0) {
                out.write(buffer, 0, produced)
            } else if (inflater.needsInput() || inflater.needsDictionary()) {
                break
            }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        return null
    } finally {
        inflater.end()
    }
}

private fun firstPayloadObject(json: String): JsonValue.Obj? {
    val value = runCatching { parseJson(json) }.getOrNull() ?: return null
    return when (value) {
        is JsonValue.Arr -> value.values.firstOrNull() as? JsonValue.Obj
        is JsonValue.Obj -> value
        else -> null
    }
}

private fun payloadRouteName(json: String): String? =
    firstPayloadObject(json)?.string("name")?.trim()?.takeIf { it.isNotEmpty() }

private fun packedTransportType(json: String): String? {
    val obj = firstPayloadObject(json) ?: return null
    obj.string("type")?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val transports = obj.obj("transport")?.array("transports") ?: return null
    return transports.values.firstNotNullOfOrNull { node ->
        (node as? JsonValue.Obj)?.string("type")?.trim()?.takeIf { it.isNotEmpty() }
    }
}
