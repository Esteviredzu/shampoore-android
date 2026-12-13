package dev.shampoore.app

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.shampoore.app.data.AddConfigInput
import dev.shampoore.app.data.AddConfigInputClassifier
import dev.shampoore.app.data.SettingsStore
import dev.shampoore.app.data.VpnConfig
import dev.shampoore.app.ui.AddConfigChooserScreen
import dev.shampoore.app.ui.ConnectScreen
import dev.shampoore.app.ui.ConfigEditorScreen
import dev.shampoore.app.ui.RulesScreen
import dev.shampoore.app.ui.SettingsScreen
import dev.shampoore.app.ui.StatsScreen
import dev.shampoore.app.ui.theme.ShampooreTheme
import dev.shampoore.app.viewmodel.MainViewModel
import dev.shampoore.app.vpn.ShampooreVpnService
import dev.shampoore.app.vpn.VpnBridge
import dev.shampoore.app.vpn.VpnState
import kotlinx.coroutines.launch

enum class AppScreen {
    MAIN, STATS, RULES, SETTINGS, ADD_CHOOSER, EDITOR_ADD, EDITOR_EDIT
}

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var pendingConfigSource: String? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val src = pendingConfigSource
        pendingConfigSource = null
        if (result.resultCode == Activity.RESULT_OK && src != null) {
            actuallyStartVpn(src)
        } else {
            VpnBridge.set(VpnState.Disconnected)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val stats by viewModel.stats.collectAsStateWithLifecycle()
            val multipipe by viewModel.multipipeStatus.collectAsStateWithLifecycle()
            val transportNames by viewModel.transportNames.collectAsStateWithLifecycle()
            val configs by viewModel.configs.collectAsStateWithLifecycle()

            val settingsStore = remember { SettingsStore(applicationContext) }
            val scope = rememberCoroutineScope()
            val themeMode by settingsStore.themeMode.collectAsStateWithLifecycle(
                initialValue = SettingsStore.THEME_MODE_SYSTEM
            )
            val dynamicColor by settingsStore.dynamicColor.collectAsStateWithLifecycle(
                initialValue = SettingsStore.DEFAULT_DYNAMIC_COLOR
            )

            var currentScreen by remember { mutableStateOf(AppScreen.MAIN) }
            var backTarget by remember { mutableStateOf(AppScreen.MAIN) }
            var editingConfig by remember { mutableStateOf<VpnConfig?>(null) }
            var prefilledSource by remember { mutableStateOf<String?>(null) }

            fun navigateTo(screen: AppScreen) {
                backTarget = currentScreen
                currentScreen = screen
            }

            fun navigateBack() {
                currentScreen = backTarget
                backTarget = AppScreen.MAIN
            }

            BackHandler(enabled = currentScreen != AppScreen.MAIN) {
                when (currentScreen) {
                    AppScreen.ADD_CHOOSER  -> currentScreen = AppScreen.MAIN
                    AppScreen.EDITOR_ADD   -> {
                        prefilledSource = null
                        currentScreen = AppScreen.ADD_CHOOSER
                    }
                    AppScreen.EDITOR_EDIT  -> currentScreen = AppScreen.MAIN
                    else                   -> navigateBack()
                }
            }

            ShampooreTheme(
                darkTheme = when (themeMode) {
                    SettingsStore.THEME_MODE_LIGHT -> false
                    SettingsStore.THEME_MODE_DARK -> true
                    else -> isSystemInDarkTheme()
                },
                dynamicColor = dynamicColor
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                        },
                        label = "screen"
                    ) { screen ->
                        when (screen) {
                            AppScreen.MAIN -> ConnectScreen(
                                viewModel = viewModel,
                                onConnect = ::requestVpnPermissionAndStart,
                                onDisconnect = ::stopVpn,
                                onOpenSettings = { navigateTo(AppScreen.SETTINGS) },
                                onOpenAdd = {
                                    prefilledSource = null
                                    currentScreen = AppScreen.ADD_CHOOSER
                                },
                                onOpenEdit = { cfg ->
                                    editingConfig = cfg
                                    currentScreen = AppScreen.EDITOR_EDIT
                                },
                                onOpenStats = { navigateTo(AppScreen.STATS) }
                            )

                            AppScreen.STATS -> StatsScreen(
                                stats = stats,
                                multipipe = multipipe,
                                transportNames = transportNames,
                                onBack = { navigateBack() }
                            )

                            AppScreen.SETTINGS -> {
                                val shrulesStatus by viewModel.shrulesStatus.collectAsStateWithLifecycle()
                                SettingsScreen(
                                    themeMode = themeMode,
                                    dynamicColor = dynamicColor,
                                    activeRules = shrulesStatus?.rules ?: 0,
                                    onThemeModeChange = { mode ->
                                        scope.launch { settingsStore.setThemeMode(mode) }
                                    },
                                    onDynamicColorChange = { enabled ->
                                        scope.launch { settingsStore.setDynamicColor(enabled) }
                                    },
                                    onOpenRules = { navigateTo(AppScreen.RULES) },
                                    onOpenStats = { navigateTo(AppScreen.STATS) },
                                    onBack = { navigateBack() }
                                )
                            }

                            AppScreen.RULES -> {
                                val shrulesText by viewModel.shrulesText.collectAsStateWithLifecycle()
                                val savedRulesText by viewModel.savedRulesText.collectAsStateWithLifecycle()
                                val shrulesBusy by viewModel.shrulesBusy.collectAsStateWithLifecycle()
                                val rulesProgress by viewModel.rulesProgress.collectAsStateWithLifecycle()
                                val rulesStep by viewModel.rulesStep.collectAsStateWithLifecycle()
                                val geositeUrl by viewModel.geositeCatalogUrl.collectAsStateWithLifecycle()
                                val geoipUrl by viewModel.geoipCatalogUrl.collectAsStateWithLifecycle()
                                val catalogInterval by viewModel.catalogUpdateIntervalHours.collectAsStateWithLifecycle()
                                val rulesMessage by viewModel.rulesMessage.collectAsStateWithLifecycle()
                                val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
                                val installedAppsLoading by viewModel.installedAppsLoading.collectAsStateWithLifecycle()
                                val selectedBypass by viewModel.selectedBypass.collectAsStateWithLifecycle()
                                val selectedBlocked by viewModel.selectedBlocked.collectAsStateWithLifecycle()
                                RulesScreen(
                                    rulesText = shrulesText,
                                    savedRulesText = savedRulesText,
                                    rulesBusy = shrulesBusy,
                                    progress = rulesProgress,
                                    step = rulesStep,
                                    geositeUrl = geositeUrl,
                                    geoipUrl = geoipUrl,
                                    catalogIntervalHours = catalogInterval,
                                    installedApps = installedApps,
                                    installedAppsLoading = installedAppsLoading,
                                    selectedBypass = selectedBypass,
                                    selectedBlocked = selectedBlocked,
                                    message = rulesMessage,
                                    onBack = { navigateBack() },
                                    onSave = { text -> viewModel.saveAndCompile(text) },
                                    onRefreshCatalogs = { viewModel.refreshCatalogData() },
                                    onSetCatalogUrls = { site, ip -> viewModel.setCatalogUrls(site, ip) },
                                    onSetCatalogInterval = { hours -> viewModel.setCatalogInterval(hours) },
                                    onSaveSelectedApps = { bypass, blocked -> viewModel.saveSelection(bypass, blocked) },
                                    onLoadInstalledApps = { viewModel.loadInstalledApps() },
                                    onMessageShown = { viewModel.clearRulesMessage() }
                                )
                            }

                            AppScreen.ADD_CHOOSER -> AddConfigChooserScreen(
                                onBack = { currentScreen = AppScreen.MAIN },
                                onImportInput = { raw ->
                                    when (val input = AddConfigInputClassifier.classify(raw)) {
                                        is AddConfigInput.SubscriptionUrl -> {
                                            viewModel.addSubscription(input.url)
                                            currentScreen = AppScreen.MAIN
                                        }
                                        is AddConfigInput.OfflineBundle -> {
                                            viewModel.importOfflineBundle(input.raw)
                                            currentScreen = AppScreen.MAIN
                                        }
                                        is AddConfigInput.SingleConfig -> {
                                            viewModel.addConfig(input.source)
                                            currentScreen = AppScreen.MAIN
                                        }
                                        is AddConfigInput.Invalid -> Unit
                                    }
                                },
                                onManual = {
                                    prefilledSource = null
                                    currentScreen = AppScreen.EDITOR_ADD
                                }
                            )

                            AppScreen.EDITOR_ADD -> ConfigEditorScreen(
                                isEdit = false,
                                initialSource = prefilledSource,
                                onBack = {
                                    prefilledSource = null
                                    currentScreen = AppScreen.ADD_CHOOSER
                                },
                                onSave = { source ->
                                    viewModel.addConfig(source)
                                    prefilledSource = null
                                    currentScreen = AppScreen.MAIN
                                }
                            )

                            AppScreen.EDITOR_EDIT -> {
                                val cfg = editingConfig
                                if (cfg != null) {
                                    ConfigEditorScreen(
                                        isEdit = true,
                                        initialSource = cfg.source,
                                        onBack = { currentScreen = AppScreen.MAIN },
                                        onSave = { source ->
                                            viewModel.updateConfig(cfg, source)
                                            currentScreen = AppScreen.MAIN
                                        },
                                        onDelete = {
                                            viewModel.deleteConfig(cfg)
                                            currentScreen = AppScreen.MAIN
                                        }
                                    )
                                } else {
                                    currentScreen = AppScreen.MAIN
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun requestVpnPermissionAndStart(source: String) {
        val intent = VpnService.prepare(this)
        if (intent != null) {
            pendingConfigSource = source
            VpnBridge.set(VpnState.Connecting)
            vpnPermissionLauncher.launch(intent)
        } else {
            actuallyStartVpn(source)
        }
    }

    private fun actuallyStartVpn(source: String) {
        VpnBridge.set(VpnState.Connecting)
        val intent = Intent(this, ShampooreVpnService::class.java).apply {
            action = ShampooreVpnService.ACTION_CONNECT
            putExtra(ShampooreVpnService.EXTRA_CONFIG, source)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopVpn() {
        VpnBridge.set(VpnState.Disconnecting)
        val intent = Intent(this, ShampooreVpnService::class.java).apply {
            action = ShampooreVpnService.ACTION_DISCONNECT
        }
        startService(intent)
    }
}