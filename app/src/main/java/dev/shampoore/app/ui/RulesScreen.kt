package dev.shampoore.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shampoore.app.data.InstalledAppInfo
import dev.shampoore.app.data.SettingsStore
import dev.shampoore.app.data.ShrulesCompiler

private const val TAB_RULES = 0
private const val TAB_APPS = 1






@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    rulesText: String,
    savedRulesText: String,
    rulesBusy: Boolean,
    progress: Int?,
    step: String?,
    geositeUrl: String,
    geoipUrl: String,
    catalogIntervalHours: Int,
    installedApps: List<InstalledAppInfo>,
    installedAppsLoading: Boolean,
    selectedBypass: Set<String>,
    selectedBlocked: Set<String>,
    message: String?,
    onBack: () -> Unit,
    onSave: (String) -> Unit,
    onRefreshCatalogs: () -> Unit,
    onSetCatalogUrls: (String, String) -> Unit,
    onSetCatalogInterval: (Int) -> Unit,
    onSaveSelectedApps: (Set<String>, Set<String>) -> Unit,
    onLoadInstalledApps: () -> Unit,
    onMessageShown: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by remember { mutableStateOf(TAB_RULES) }
    var showSources by remember { mutableStateOf(false) }
    val appsTab = selectedTab == TAB_APPS

    LaunchedEffect(appsTab) {
        if (appsTab) onLoadInstalledApps()
    }
    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            onMessageShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (appsTab) "Apps" else "Rules") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TogglePillRow(
                selectedTab = selectedTab,
                onSelect = { selectedTab = it }
            )
            if (appsTab) {
                AppsSelectionList(
                    installedApps = installedApps,
                    loading = installedAppsLoading,
                    selectedBypass = selectedBypass,
                    selectedBlocked = selectedBlocked,
                    onSelectionChange = onSaveSelectedApps
                )
            } else {
                RulesTabContent(
                    rulesText = rulesText,
                    savedRulesText = savedRulesText,
                    busy = rulesBusy,
                    progress = progress,
                    step = step,
                    intervalHours = catalogIntervalHours,
                    onSave = onSave,
                    onRefreshCatalogs = onRefreshCatalogs,
                    onOpenSources = { showSources = true },
                    onSetCatalogInterval = onSetCatalogInterval
                )
            }
        }
    }

    if (showSources) {
        CatalogSourcesDialog(
            geositeUrl = geositeUrl,
            geoipUrl = geoipUrl,
            onDismiss = { showSources = false },
            onSave = { site, ip ->
                onSetCatalogUrls(site, ip)
                showSources = false
            }
        )
    }
}

@Composable
private fun RulesTabContent(
    rulesText: String,
    savedRulesText: String,
    busy: Boolean,
    progress: Int?,
    step: String?,
    intervalHours: Int,
    onSave: (String) -> Unit,
    onRefreshCatalogs: () -> Unit,
    onOpenSources: () -> Unit,
    onSetCatalogInterval: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf(rulesText) }
    LaunchedEffect(rulesText) { text = rulesText }

    
    val hasUnsavedChanges = text != savedRulesText
    val canRefreshCatalogs = ShrulesCompiler.catalogKinds(savedRulesText).isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Rule list",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onOpenSources, enabled = !busy) {
                Icon(Icons.Rounded.Settings, contentDescription = "Rule sources")
            }
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
        ) {
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp),
                enabled = !busy,
                placeholder = {
                    Text(
                        text = "direct domain:example.com\nblock geosite:category-ads-all",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 20.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 20.sp
                ),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                )
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { onSave(text) },
                enabled = hasUnsavedChanges && !busy,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }

            FilledTonalIconButton(
                onClick = onRefreshCatalogs,
                enabled = canRefreshCatalogs && !busy,
                shape = CircleShape,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh rule databases"
                )
            }
        }

        if (progress != null) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "$progress%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val label = step.orEmpty()
            if (label.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = "Auto-update",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsStore.CATALOG_INTERVAL_CHOICES.forEach { hours ->
                FilterChip(
                    selected = hours == intervalHours,
                    onClick = { onSetCatalogInterval(hours) },
                    label = { Text(intervalShortLabel(hours)) }
                )
            }
        }
    }
}

private fun intervalShortLabel(hours: Int): String = when (hours) {
    0 -> "Off"
    24 -> "24h"
    168 -> "7d"
    else -> "${hours}h"
}


@Composable
private fun CatalogSourcesDialog(
    geositeUrl: String,
    geoipUrl: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var geosite by remember(geositeUrl) {
        mutableStateOf(geositeUrl.ifBlank { SettingsStore.DEFAULT_GEOSITE_URL })
    }
    var geoip by remember(geoipUrl) {
        mutableStateOf(geoipUrl.ifBlank { SettingsStore.DEFAULT_GEOIP_URL })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rule sources") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = geosite,
                    onValueChange = { geosite = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Geosite URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    value = geoip,
                    onValueChange = { geoip = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("GeoIP URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(geosite.trim(), geoip.trim()) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    geosite = SettingsStore.DEFAULT_GEOSITE_URL
                    geoip = SettingsStore.DEFAULT_GEOIP_URL
                }
            ) {
                Text("Reset")
            }
        }
    )
}

@Composable
private fun TogglePillRow(
    selectedTab: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TogglePill(
            icon = Icons.Rounded.Shield,
            label = "Rules",
            selected = selectedTab == TAB_RULES,
            onClick = { onSelect(TAB_RULES) },
            modifier = Modifier.weight(1f)
        )
        TogglePill(
            icon = Icons.Rounded.Apps,
            label = "Apps",
            selected = selectedTab == TAB_APPS,
            onClick = { onSelect(TAB_APPS) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TogglePill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        color = container,
        contentColor = content
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

