package dev.shampoore.app.viewmodel

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.shampoore.app.data.AppRuleStore
import dev.shampoore.app.data.ConfigStore
import dev.shampoore.app.data.InstalledAppInfo
import dev.shampoore.app.data.CatalogKind
import dev.shampoore.app.data.CatalogUpdateScheduler
import dev.shampoore.app.data.SettingsStore
import dev.shampoore.app.data.ShrulesCompileStatus
import dev.shampoore.app.data.ShrulesCompiler
import dev.shampoore.app.data.ShrulesRepository
import dev.shampoore.app.data.SubscriptionRecord
import dev.shampoore.app.data.SubscriptionRepository
import dev.shampoore.app.data.TransportSchema
import dev.shampoore.app.data.VpnConfig
import dev.shampoore.app.data.toVpnConfigs
import dev.shampoore.app.stats.MultipipeStatus
import dev.shampoore.app.stats.StatsData
import dev.shampoore.app.stats.TransportNames
import dev.shampoore.app.stats.TransportNaming
import dev.shampoore.app.vpn.VpnBridge
import dev.shampoore.app.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mobile.Mobile
import java.util.Locale

private const val MULTIPIPE_POLL_MS = 1000L

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val configStore = ConfigStore(application)
    private val shrulesRepository = ShrulesRepository(application)
    private val settingsStore = SettingsStore(application)
    private val appRuleStore = AppRuleStore(application)
    private val subscriptionRepository = SubscriptionRepository(application)

    val configs: StateFlow<List<VpnConfig>> = configStore.configs
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val subscriptions: StateFlow<List<SubscriptionRecord>> = subscriptionRepository.subscriptions
    val subscriptionRefreshing: StateFlow<Set<String>> = subscriptionRepository.refreshing

    private val _subscriptionBusy = MutableStateFlow(false)
    val subscriptionBusy: StateFlow<Boolean> = _subscriptionBusy

    private val _subscriptionMessage = MutableStateFlow<String?>(null)
    val subscriptionMessage: StateFlow<String?> = _subscriptionMessage

    val vpnState: StateFlow<VpnState> = VpnBridge.state

    private val _selectedConfig = MutableStateFlow<VpnConfig?>(null)
    val selectedConfig: StateFlow<VpnConfig?> = _selectedConfig

    private val transportSchemaNames: Map<String, String> by lazy {
        runCatching {
            TransportSchema.parseList(Mobile.getTransportSchemas())
                .filter { it.kind.isNotBlank() }
                .associate { it.kind to it.displayName }
        }.getOrDefault(emptyMap())
    }

    
    val transportNames: StateFlow<TransportNames> = _selectedConfig
        .map { cfg ->
            TransportNaming.resolve(
                profile = TransportNaming.profileTransports(cfg?.source),
                schemaNames = transportSchemaNames
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, TransportNames.EMPTY)

    private val _stats = MutableStateFlow<StatsData?>(null)
    val stats: StateFlow<StatsData?> = _stats

    private val _shrulesText = MutableStateFlow("")
    val shrulesText: StateFlow<String> = _shrulesText

    
    private val _savedRulesText = MutableStateFlow("")
    val savedRulesText: StateFlow<String> = _savedRulesText

    private val _shrulesStatus = MutableStateFlow<ShrulesCompileStatus?>(null)
    val shrulesStatus: StateFlow<ShrulesCompileStatus?> = _shrulesStatus

    private val _shrulesBusy = MutableStateFlow(false)
    val shrulesBusy: StateFlow<Boolean> = _shrulesBusy

    private val _rulesProgress = MutableStateFlow<Int?>(null)
    val rulesProgress: StateFlow<Int?> = _rulesProgress

    private val _rulesStep = MutableStateFlow<String?>(null)
    val rulesStep: StateFlow<String?> = _rulesStep

    val geositeCatalogUrl: StateFlow<String> = settingsStore.geositeCatalogUrl
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsStore.DEFAULT_GEOSITE_URL)
    val geoipCatalogUrl: StateFlow<String> = settingsStore.geoipCatalogUrl
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsStore.DEFAULT_GEOIP_URL)
    val catalogUpdateIntervalHours: StateFlow<Int> = settingsStore.catalogUpdateIntervalHours
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            SettingsStore.DEFAULT_CATALOG_UPDATE_INTERVAL_HOURS
        )

    private val _rulesMessage = MutableStateFlow<String?>(null)
    val rulesMessage: StateFlow<String?> = _rulesMessage

    private val _selectedBypass = MutableStateFlow<Set<String>>(emptySet())
    val selectedBypass: StateFlow<Set<String>> = _selectedBypass

    private val _selectedBlocked = MutableStateFlow<Set<String>>(emptySet())
    val selectedBlocked: StateFlow<Set<String>> = _selectedBlocked

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps

    private val _installedAppsLoading = MutableStateFlow(false)
    val installedAppsLoading: StateFlow<Boolean> = _installedAppsLoading

    init {
        viewModelScope.launch {
            subscriptionRepository.reload()
            restoreSelectedConfig()
        }
        viewModelScope.launch {
            configStore.configs.collect { validateSelection() }
        }
        viewModelScope.launch {
            subscriptionRepository.subscriptions.collect { validateSelection() }
        }
        loadShrules()
        observeCatalogSchedule()
        loadAppSelection()
        startStatsPolling()
    }

    private suspend fun restoreSelectedConfig() {
        val last = configStore.getSelectedSource() ?: return
        val available = allConfigs()
        _selectedConfig.value = available.firstOrNull { it.source == last }
        if (_selectedConfig.value == null) configStore.setSelectedSource(null)
    }

    private suspend fun validateSelection() {
        val current = _selectedConfig.value ?: return
        val stillExists = allConfigs().any {
            it.source == current.source && it.subscriptionId == current.subscriptionId
        }
        if (!stillExists) {
            _selectedConfig.value = null
            configStore.setSelectedSource(null)
        }
    }

    private suspend fun allConfigs(): List<VpnConfig> =
        configStore.configs.first() +
            subscriptionRepository.subscriptions.value.flatMap { it.toVpnConfigs() }

    fun loadShrules() {
        viewModelScope.launch {
            val draft = shrulesRepository.readDraft()
            _shrulesText.value = draft
            _savedRulesText.value = draft
            
            
            val status = shrulesRepository.syncProfile() ?: shrulesRepository.installedStatus()
            status?.let { _shrulesStatus.value = it }
        }
    }

    private fun observeCatalogSchedule() {
        viewModelScope.launch {
            settingsStore.catalogUpdateIntervalHours.collect { hours ->
                CatalogUpdateScheduler.sync(getApplication<Application>(), hours)
            }
        }
    }

    fun updateShrulesText(text: String) {
        _shrulesText.value = text
    }

    fun saveAndCompile(text: String) {
        if (_shrulesBusy.value) return
        if (text == _savedRulesText.value) return
        viewModelScope.launch { applyRules(text, forceDownload = false) }
    }

    



    fun refreshCatalogData() {
        val saved = _savedRulesText.value
        if (_shrulesBusy.value) return
        if (ShrulesCompiler.catalogKinds(saved).isEmpty()) return
        viewModelScope.launch { applyRules(saved, forceDownload = true) }
    }

    private suspend fun applyRules(text: String, forceDownload: Boolean) {
        _shrulesBusy.value = true
        _rulesProgress.value = 0
        try {
            _shrulesText.value = text
            shrulesRepository.writeDraft(text)

            if (text.isBlank()) {
                _rulesStep.value = "Clearing rules"
                _rulesProgress.value = 50
                val status = shrulesRepository.compile("")
                _shrulesStatus.value = status
                _rulesProgress.value = 100
                _rulesMessage.value = "Rules cleared; all traffic goes through the tunnel"
                if (status.ok) _savedRulesText.value = text
                return
            }

            val needed = ShrulesCompiler.catalogKinds(text)
            val jobs = listOf(CatalogKind.GEOSITE, CatalogKind.GEOIP)
                .filter { it in needed }
                .mapNotNull { kind ->
                    val url = if (kind == CatalogKind.GEOSITE) {
                        geositeCatalogUrl.value
                    } else {
                        geoipCatalogUrl.value
                    }
                    if (url.isBlank()) null else kind to url
                }

            val errors = mutableListOf<String>()
            jobs.forEachIndexed { index, job ->
                val kind = job.first
                val url = job.second
                if (!forceDownload && shrulesRepository.hasCatalog(kind)) return@forEachIndexed
                val verb = if (forceDownload) "Updating" else "Downloading"
                _rulesStep.value = "$verb ${kind.name.lowercase(Locale.ROOT)}"
                val start = 5 + index * 80 / jobs.size
                val end = 5 + (index + 1) * 80 / jobs.size
                _rulesProgress.value = start
                val result = shrulesRepository.downloadCatalog(url, kind) { read, total ->
                    _rulesProgress.value = mapProgress(read, total, start, end)
                }
                result.error?.let { errors += "${kind.label}: $it" }
            }

            _rulesStep.value = "Compiling"
            _rulesProgress.value = 90
            val status = shrulesRepository.compile(text)
            _shrulesStatus.value = status
            _rulesProgress.value = 100
            _rulesMessage.value = if (errors.isNotEmpty()) {
                errors.joinToString("; ")
            } else {
                compileStatusMessage(status)
            }
            if (errors.isEmpty() && status.ok) {
                
                
                shrulesRepository.activate(true)
                _savedRulesText.value = text
            }
        } finally {
            delay(400)
            _rulesStep.value = null
            _rulesProgress.value = null
            _shrulesBusy.value = false
        }
    }

    fun setCatalogUrls(geositeUrl: String, geoipUrl: String) {
        viewModelScope.launch {
            settingsStore.setGeositeCatalogUrl(geositeUrl)
            settingsStore.setGeoipCatalogUrl(geoipUrl)
        }
    }

    fun setCatalogInterval(hours: Int) {
        viewModelScope.launch { settingsStore.setCatalogUpdateIntervalHours(hours) }
    }

    private fun compileStatusMessage(status: ShrulesCompileStatus): String = when {
        status.ok -> when {
            status.rules == 0 -> "No rules; all traffic goes through the tunnel"
            else -> {
                val count = if (status.rules == 1) "1 rule" else "${status.rules} rules"
                val size = if (status.bytes > 0L) " (${formatBytes(status.bytes)})" else ""
                "Compiled $count$size"
            }
        }
        status.needsDat -> status.error ?: "Catalog data is required for these rules"
        else -> status.error ?: "Rule compilation failed"
    }

    private fun mapProgress(read: Long, total: Long, start: Int, end: Int): Int {
        if (total <= 0L) return start
        val span = (end - start).coerceAtLeast(0)
        val value = start + (span * read / total).toInt()
        return value.coerceIn(start, end)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.ROOT, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.ROOT, "%.1f MB", mb)
    }

    fun loadAppSelection() {
        viewModelScope.launch { loadAppSelectionNow() }
    }

    private suspend fun loadAppSelectionNow() {
        _selectedBypass.value = appRuleStore.bypassPackages()
        _selectedBlocked.value = appRuleStore.blockedPackages()
    }

    




    fun loadInstalledApps(force: Boolean = false) {
        if (_installedAppsLoading.value) return
        if (!force && _installedApps.value.isNotEmpty()) return
        _installedAppsLoading.value = true
        viewModelScope.launch {
            try {
                _installedApps.value = withContext(Dispatchers.IO) { queryInstalledApps() }
            } finally {
                _installedAppsLoading.value = false
            }
        }
    }

    private fun queryInstalledApps(): List<InstalledAppInfo> {
        val app = getApplication<Application>()
        val packageManager = app.packageManager
        val self = app.packageName
        @Suppress("DEPRECATION")
        val infos = runCatching {
            packageManager.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrDefault(emptyList())
        return infos.asSequence()
            .filter { it.packageName != self }
            .map { info ->
                val label = runCatching {
                    packageManager.getApplicationLabel(info).toString()
                }.getOrNull()
                InstalledAppInfo(
                    packageName = info.packageName,
                    label = label?.takeIf { it.isNotBlank() } ?: info.packageName,
                    isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                )
            }
            .sortedWith(
                compareBy<InstalledAppInfo> { it.label.lowercase(Locale.ROOT) }
                    .thenBy { it.packageName }
            )
            .toList()
    }

    fun saveSelection(bypass: Set<String>, blocked: Set<String>) {
        _selectedBypass.value = bypass
        _selectedBlocked.value = blocked
        viewModelScope.launch { appRuleStore.saveSelection(bypass, blocked) }
    }

    fun clearRulesMessage() {
        _rulesMessage.value = null
    }

    private fun startStatsPolling() {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                val connected = VpnBridge.state.value is VpnState.Connected
                if (connected) {
                    try {
                        val raw = Mobile.getStats()
                        _stats.value = StatsData.fromJson(raw)
                    } catch (_: Throwable) {
                        _stats.value = null
                    }
                } else {
                    _stats.value = null
                }
                delay(1000L)
            }
        }
    }

    private val multipipePolling = flow {
        while (currentCoroutineContext().isActive) {
            val connected = VpnBridge.state.value is VpnState.Connected
            val raw = if (connected) {
                runCatching { Mobile.getMultipipeStatus() }.getOrNull()
            } else {
                null
            }
            emit(MultipipeStatus.fromJson(raw))
            delay(MULTIPIPE_POLL_MS)
        }
    }.flowOn(Dispatchers.IO)

    val multipipeStatus: StateFlow<MultipipeStatus?> = multipipePolling.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(2_000L),
        null
    )

    fun selectConfig(config: VpnConfig) {
        _selectedConfig.value = config
        viewModelScope.launch { configStore.setSelectedSource(config.source) }
    }

    fun addConfig(source: String) {
        viewModelScope.launch {
            val cfg = configStore.addConfigFromSource(source)
            _selectedConfig.value = cfg
            _subscriptionMessage.value = "Added \"${cfg.name}\""
        }
    }

    fun deleteConfig(config: VpnConfig) {
        viewModelScope.launch {
            configStore.deleteConfig(config.source)
            if (_selectedConfig.value?.source == config.source) {
                _selectedConfig.value = null
            }
        }
    }

    fun updateConfig(oldConfig: VpnConfig, newSource: String) {
        viewModelScope.launch {
            val cfg = configStore.updateConfig(oldConfig.source, newSource)
            if (_selectedConfig.value?.source == oldConfig.source) {
                _selectedConfig.value = cfg
            }
        }
    }

    fun addSubscription(url: String) {
        if (_subscriptionBusy.value) return
        _subscriptionBusy.value = true
        viewModelScope.launch {
            try {
                val result = subscriptionRepository.importSubscription(url)
                _subscriptionMessage.value = result.error
                    ?: "Subscription added: ${result.subscription?.name ?: "subscription"} " +
                    "(${routeCount(result.updated)})"
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    
    fun importOfflineBundle(raw: String) {
        if (_subscriptionBusy.value) return
        _subscriptionBusy.value = true
        viewModelScope.launch {
            try {
                val result = subscriptionRepository.importOfflineBundle(raw)
                _subscriptionMessage.value = result.error
                    ?: "Imported \"${result.subscription?.name ?: "group"}\" " +
                    "(${routeCount(result.updated)})"
            } finally {
                _subscriptionBusy.value = false
            }
        }
    }

    fun refreshSubscription(id: String) {
        if (id in subscriptionRefreshing.value) return
        viewModelScope.launch {
            val result = subscriptionRepository.refreshSubscription(id)
            val name = result.subscription?.name
            _subscriptionMessage.value = if (result.error != null) {
                if (name != null) "\"$name\": ${result.error}" else result.error
            } else {
                "Updated ${name ?: "subscription"} (${routeCount(result.updated)})"
            }
        }
    }

    fun refreshAllSubscriptions() {
        viewModelScope.launch {
            val results = subscriptionRepository.refreshAll()
            if (results.isEmpty()) {
                _subscriptionMessage.value = "No network subscriptions to refresh"
                return@launch
            }
            val failed = results.count { it.error != null }
            _subscriptionMessage.value = if (failed == 0) {
                "Updated ${results.size} subscription(s)"
            } else {
                val firstError = results.firstOrNull { it.error != null }?.error
                "Updated ${results.size - failed} of ${results.size} subscription(s)" +
                    (firstError?.let { ": $it" } ?: "")
            }
        }
    }

    
    fun deleteSubscription(id: String) {
        viewModelScope.launch {
            val removed = subscriptionRepository.deleteSubscription(id)
            if (removed) {
                if (_selectedConfig.value?.subscriptionId == id) {
                    _selectedConfig.value = null
                    configStore.setSelectedSource(null)
                }
                _subscriptionMessage.value = "Subscription deleted"
            } else {
                _subscriptionMessage.value = "Subscription not found"
            }
        }
    }

    fun clearSubscriptionMessage() {
        _subscriptionMessage.value = null
    }

    private fun routeCount(count: Int): String =
        if (count == 1) "1 route" else "$count routes"
}
