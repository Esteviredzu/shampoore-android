package dev.shampoore.app.stats

import dev.shampoore.app.data.JsonValue
import dev.shampoore.app.data.array
import dev.shampoore.app.data.obj
import dev.shampoore.app.data.parseJson
import dev.shampoore.app.data.string
import dev.shampoore.app.data.transportLabel


data class ProfileTransport(
    val kind: String,
    val name: String?
)





data class TransportNames(
    val byType: Map<String, String> = emptyMap(),
    val ordered: List<String> = emptyList()
) {
    




    fun label(technicalType: String, index: Int): String {
        byType[technicalType]?.takeIf { it.isNotBlank() }?.let { return it }
        ordered.getOrNull(index)?.takeIf { it.isNotBlank() }?.let { return it }
        val fallback = transportLabel(technicalType)
        return fallback.takeIf {
            it.isNotBlank() && !it.equals(technicalType, ignoreCase = true)
        } ?: ""
    }

    val isEmpty: Boolean get() = byType.isEmpty() && ordered.isEmpty()

    companion object {
        val EMPTY = TransportNames()
    }
}

object TransportNaming {
    
    fun profileTransports(source: String?): List<ProfileTransport> {
        val trimmed = source?.trim().orEmpty()
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) return emptyList()
        val root = runCatching { parseJson(trimmed) as? JsonValue.Obj }.getOrNull()
            ?: return emptyList()
        val transports = root.obj("transport")?.array("transports") ?: return emptyList()
        return transports.values.mapNotNull { node ->
            val obj = node as? JsonValue.Obj ?: return@mapNotNull null
            val kind = obj.string("type")?.trim().orEmpty()
            if (kind.isEmpty()) return@mapNotNull null
            ProfileTransport(kind = kind, name = obj.string("name")?.trim())
        }
    }

    




    fun resolve(
        profile: List<ProfileTransport>,
        schemaNames: Map<String, String>
    ): TransportNames {
        if (profile.isEmpty()) return TransportNames.EMPTY
        val byType = LinkedHashMap<String, String>()
        val ordered = ArrayList<String>(profile.size)
        profile.forEach { transport ->
            val label = transport.name?.takeIf { it.isNotBlank() }
                ?: schemaNames[transport.kind]?.takeIf { it.isNotBlank() }
                ?: transportLabel(transport.kind).takeIf {
                    it.isNotBlank() && !it.equals(transport.kind, ignoreCase = true)
                }
                ?: transport.kind
            ordered.add(label)
            if (!byType.containsKey(transport.kind)) byType[transport.kind] = label
        }
        return TransportNames(byType = byType, ordered = ordered)
    }
}
