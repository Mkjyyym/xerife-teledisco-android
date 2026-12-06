package tech.xerife.teledisco.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import tech.xerife.teledisco.BuildConfig
import tech.xerife.teledisco.R
import tech.xerife.teledisco.data.prefs.SyncInterval
import tech.xerife.teledisco.data.prefs.ThemeMode
import tech.xerife.teledisco.ui.components.ConfirmDialog
import tech.xerife.teledisco.ui.nav.Routes
import tech.xerife.teledisco.util.Formatters

/**
 * الإعدادات — encrypted credentials management, cache policy, background sync
 * rhythm, theme and about. Every change persists instantly through DataStore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigate: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val cacheUsage by viewModel.cacheUsageBytes.collectAsState()
    val maskedPreview by viewModel.maskedPreview.collectAsState()
    val revealed by viewModel.revealedCredentials.collectAsState()
    val snackbarMessage by viewModel.snackbarMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(context.getString(message))
            viewModel.consumeSnackbar()
        }
    }

    var showRevealConfirm by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var showEditConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 96.dp),
    ) {
        TopAppBar(title = { Text(stringResource(R.string.settings_title)) })

        // ---------------------------------------------- credentials (encrypted)
        SectionCard(icon = Icons.Filled.Key, title = stringResource(R.string.settings_section_credentials)) {
            Text(
                text = stringResource(R.string.settings_credentials_stored),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = maskedPreview ?: stringResource(R.string.settings_credentials_masked),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
            if (revealed != null) {
                Spacer(modifier = Modifier.height(10.dp))
                CredentialRow(label = "API ID", value = revealed!!.apiId.toString())
                CredentialRow(label = "API Hash", value = revealed!!.apiHash)
                CredentialRow(
                    label = stringResource(R.string.auth_phone_label),
                    value = "+${revealed!!.phone}",
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (revealed == null) {
                    TextButton(onClick = { showRevealConfirm = true }) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_reveal))
                    }
                } else {
                    TextButton(onClick = { viewModel.hideCredentials() }) {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_hide))
                    }
                }
                if (maskedPreview != null) {
                    TextButton(onClick = { showEditConfirm = true }) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_edit_credentials))
                    }
                }
            }
        }

        // -------------------------------------------------------------- cache
        SectionCard(icon = Icons.Filled.Storage, title = stringResource(R.string.settings_section_cache)) {
            val limitGb = ((settings?.cacheLimitBytes ?: 0L) / 1024L / 1024L / 1024L).toInt()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_cache_limit),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${limitGb.coerceAtLeast(1)} " + stringResource(R.string.unit_gb),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = limitGb.coerceAtLeast(1).toFloat(),
                onValueChange = { viewModel.setCacheLimitGb(it.toInt()) },
                valueRange = 1f..10f,
                steps = 8,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.settings_cache_in_use, Formatters.bytes(cacheUsage)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(10.dp))
            TextButton(onClick = { viewModel.clearCache() }) {
                Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.settings_clear_cache))
            }
        }

        // ---------------------------------------------------------- sync wifi
        SectionCard(icon = Icons.Filled.Schedule, title = stringResource(R.string.settings_section_sync)) {
            Text(
                text = stringResource(R.string.settings_sync_interval),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IntervalChip(
                    selected = settings?.syncInterval == SyncInterval.EVERY_15_MINUTES,
                    label = stringResource(R.string.settings_sync_15m),
                ) { viewModel.setSyncInterval(SyncInterval.EVERY_15_MINUTES) }
                IntervalChip(
                    selected = settings?.syncInterval == SyncInterval.EVERY_HOUR,
                    label = stringResource(R.string.settings_sync_1h),
                ) { viewModel.setSyncInterval(SyncInterval.EVERY_HOUR) }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IntervalChip(
                    selected = settings?.syncInterval == SyncInterval.EVERY_6_HOURS,
                    label = stringResource(R.string.settings_sync_6h),
                ) { viewModel.setSyncInterval(SyncInterval.EVERY_6_HOURS) }
                IntervalChip(
                    selected = settings?.syncInterval == SyncInterval.MANUAL,
                    label = stringResource(R.string.settings_sync_manual),
                ) { viewModel.setSyncInterval(SyncInterval.MANUAL) }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Wifi,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.settings_wifi_only), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = stringResource(R.string.settings_wifi_only_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings?.wifiOnly ?: true,
                    onCheckedChange = { viewModel.setWifiOnly(it) },
                )
            }
        }

        // --------------------------------------------------------- appearance
        SectionCard(icon = Icons.Filled.Palette, title = stringResource(R.string.settings_section_appearance)) {
            Text(text = stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IntervalChip(
                    selected = settings?.themeMode == ThemeMode.SYSTEM,
                    label = stringResource(R.string.settings_theme_system),
                ) { viewModel.setThemeMode(ThemeMode.SYSTEM) }
                IntervalChip(
                    selected = settings?.themeMode == ThemeMode.LIGHT,
                    label = stringResource(R.string.settings_theme_light),
                ) { viewModel.setThemeMode(ThemeMode.LIGHT) }
                IntervalChip(
                    selected = settings?.themeMode == ThemeMode.DARK,
                    label = stringResource(R.string.settings_theme_dark),
                ) { viewModel.setThemeMode(ThemeMode.DARK) }
            }
        }

        // -------------------------------------------------------------- about
        SectionCard(icon = Icons.Filled.Info, title = stringResource(R.string.settings_section_about)) {
            Text(
                text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.settings_about_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(12.dp))
            TextButton(
                onClick = { showWipeConfirm = true },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
            ) {
                Icon(
                    Icons.Filled.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.settings_wipe_logout),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    // Dialogs
    if (showRevealConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.settings_reveal_confirm_title),
            body = stringResource(R.string.settings_reveal_confirm_body),
            confirmLabel = stringResource(R.string.settings_reveal),
            onConfirm = { viewModel.revealCredentials() },
            onDismiss = { showRevealConfirm = false },
        )
    }
    if (showWipeConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.settings_wipe_confirm_title),
            body = stringResource(R.string.settings_wipe_confirm_body),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = { viewModel.wipeSession { onNavigate(Routes.AUTH) } },
            onDismiss = { showWipeConfirm = false },
        )
    }
    if (showEditConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.settings_wipe_confirm_title),
            body = stringResource(R.string.settings_wipe_confirm_body),
            confirmLabel = stringResource(R.string.settings_edit_credentials),
            onConfirm = { viewModel.wipeSession { onNavigate(Routes.AUTH) } },
            onDismiss = { showEditConfirm = false },
        )
    }

    SnackbarHost(hostState = snackbarHostState)
}

@Composable
private fun SectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            HeaderRow(icon = icon, title = title)
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun HeaderRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun IntervalChip(selected: Boolean, label: String, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

@Composable
private fun CredentialRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(modifier = Modifier.height(6.dp))
    }
}
