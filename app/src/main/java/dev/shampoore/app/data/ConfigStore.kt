package dev.shampoore.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

data class VpnConfig(
    val name: String,
    val source: String,
    val subscriptionId: String? = null,
    val subscriptionName: String? = null,
    val subtitleOverride: String? = null
) {
    val subtitle: String
        get() = subtitleOverride ?: describeSource(source)

    val isEncrypted: Boolean
        get() = sourceHasEncryptionPassword(source)

    val isFromSubscription: Boolean
        get() = subscriptionId != null
}

private val Context.dataStore by preferencesDataStore(name = "shampoore_configs")

class ConfigStore(private val context: Context) {
    private val LEGACY_CONFIGS_KEY = stringPreferencesKey("configs")
    private val SELECTED_KEY = stringPreferencesKey("selected_source")

    suspend fun getSelectedSource(): String? = withContext(Dispatchers.IO) {
        context.dataStore.data.first()[SELECTED_KEY]
    }

    suspend fun setSelectedSource(source: String?) = withContext(Dispatchers.IO) {
        context.dataStore.edit { prefs ->
            if (source == null) prefs.remove(SELECTED_KEY)
            else prefs[SELECTED_KEY] = source
        }
    }

    





    suspend fun clearLegacyLocalConfigs() = withContext(Dispatchers.IO) {
        context.dataStore.edit { prefs ->
            prefs.remove(LEGACY_CONFIGS_KEY)
        }
    }
}

internal fun sourceHasEncryptionPassword(source: String): Boolean {
    val trimmed = source.trim()
    if (trimmed.startsWith("{")) {
        return try {
            val obj = JSONObject(trimmed)
            obj.optString("encryption_password").isNotEmpty() ||
                obj.optJSONObject("advanced")
                    ?.optString("encryption_password")
                    ?.isNotEmpty() == true
        } catch (_: Exception) {
            false
        }
    }
    if (trimmed.startsWith("shampoore://")) {
        return try {
            val q = parseQuery(URI(trimmed).rawQuery ?: "")
            !q["pw"].isNullOrEmpty() || !q["encryption_password"].isNullOrEmpty()
        } catch (_: Exception) {
            val query = trimmed.substringAfter('?', "").substringBefore('#')
            val q = parseQuery(query)
            !q["pw"].isNullOrEmpty() || !q["encryption_password"].isNullOrEmpty()
        }
    }
    return false
}

private fun describeSource(source: String): String {
    val trimmed = source.trim()
    var type: String? = null
    var encrypted = false

    if (trimmed.startsWith("{")) {
        try {
            val obj = JSONObject(trimmed)
            type = obj.optString("type").takeIf { it.isNotEmpty() }
                ?: obj.optString("transport_kind").takeIf { it.isNotEmpty() }
            encrypted = obj.optString("encryption_password").isNotEmpty()
        } catch (_: Exception) {
        }
    } else if (trimmed.startsWith("shampoore://")) {
        try {
            val uri = URI(trimmed)
            val q = parseQuery(uri.rawQuery ?: "")
            type = q["type"]?.takeIf { it.isNotEmpty() }
                ?: uri.host?.takeIf { it.isNotEmpty() }
            encrypted = !q["pw"].isNullOrEmpty()
        } catch (_: Exception) {
        }
    }

    val kindLabel = when (type) {
        "yandex" -> "Yandex Board"
        "yandex_telemost_raw" -> "Telemost Raw"
        "yandex_telemost_squares" -> "Telemost Squares"
        null, "" -> "Unknown"
        else -> type
    }

    return if (encrypted) "$kindLabel \u00b7 Encrypted" else kindLabel
}

private fun parseQuery(raw: String): Map<String, String> {
    if (raw.isEmpty()) return emptyMap()
    val out = mutableMapOf<String, String>()
    for (pair in raw.split("&")) {
        val idx = pair.indexOf('=')
        if (idx <= 0) continue
        try {
            val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            out[k] = v
        } catch (_: Exception) {
        }
    }
    return out
}
