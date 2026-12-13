package dev.shampoore.app.stats

import dev.shampoore.app.data.JsonValue
import dev.shampoore.app.data.array
import dev.shampoore.app.data.long
import dev.shampoore.app.data.parseJson
import dev.shampoore.app.data.string

enum class MultipipeMode { BOND, FLOWMUX, SINGLE, STOPPED, UNKNOWN }

enum class PipeState { PENDING, CONNECTING, READY, DEGRADED, DEAD, UNKNOWN }

data class PipeInfo(
    val name: String,
    val state: PipeState,
    val rttMs: Long,
    val txBps: Double,
    val rxBps: Double,
    val txBytes: Long,
    val rxBytes: Long,
    val lastError: String
) {
    val displayName: String
        get() = friendlyName(name)
}

data class MultipipeStatus(
    val mode: MultipipeMode,
    val subflows: List<PipeInfo>
) {
    
    val isActiveMulti: Boolean
        get() = (mode == MultipipeMode.BOND || mode == MultipipeMode.FLOWMUX) && subflows.size > 1

    
    val isActive: Boolean
        get() = mode != MultipipeMode.STOPPED && subflows.isNotEmpty()

    companion object {
        fun fromJson(raw: String?): MultipipeStatus? {
            if (raw.isNullOrBlank()) return null
            return try {
                val root = parseJson(raw) as? JsonValue.Obj ?: return null
                val mode = parseMode(root.string("mode") ?: "")
                val subflows = mutableListOf<PipeInfo>()
                root.array("subflows")?.values?.forEach { node ->
                    val s = node as? JsonValue.Obj ?: return@forEach
                    subflows.add(parsePipe(s))
                }
                MultipipeStatus(mode, subflows)
            } catch (_: Throwable) {
                null
            }
        }

        private fun parseMode(raw: String): MultipipeMode =
            when (raw.trim().lowercase()) {
                "bond" -> MultipipeMode.BOND
                "flowmux" -> MultipipeMode.FLOWMUX
                "single" -> MultipipeMode.SINGLE
                "stopped" -> MultipipeMode.STOPPED
                else -> MultipipeMode.UNKNOWN
            }

        private fun parseState(raw: String): PipeState =
            when (raw.trim().lowercase()) {
                "pending" -> PipeState.PENDING
                "connecting" -> PipeState.CONNECTING
                "ready" -> PipeState.READY
                "degraded" -> PipeState.DEGRADED
                "dead" -> PipeState.DEAD
                else -> PipeState.UNKNOWN
            }

        private fun parsePipe(obj: JsonValue.Obj): PipeInfo = PipeInfo(
            name = obj.string("name") ?: "",
            state = parseState(obj.string("state") ?: ""),
            rttMs = obj.long("rtt_ms") ?: 0L,
            txBps = obj.double("tx_bps"),
            rxBps = obj.double("rx_bps"),
            txBytes = obj.long("tx_bytes") ?: 0L,
            rxBytes = obj.long("rx_bytes") ?: 0L,
            lastError = obj.string("last_error") ?: ""
        )
    }
}

private fun JsonValue.Obj.double(key: String): Double =
    (values[key] as? JsonValue.Num)?.value ?: 0.0

