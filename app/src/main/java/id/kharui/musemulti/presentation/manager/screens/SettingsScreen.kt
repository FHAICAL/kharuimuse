package id.kharui.musemulti.presentation.manager.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.BuildConfig
import id.kharui.musemulti.data.local.AppSettings
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.manager.components.OperationsActions
import id.kharui.musemulti.presentation.manager.components.OperationsCard
import id.kharui.musemulti.presentation.session.PrivacyIsolation

/**
 * Menu Pengaturan: jalan masuk subhalaman Privasi, kartu pengaturan &
 * keamanan (notifikasi, pembaruan, diagnostik, PIN/biometrik, backup),
 * dan info versi aplikasi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScreen(
    settings: AppSettings,
    selectedProfile: VpnProfileMeta?,
    appLockEnabled: Boolean,
    biometricEnabled: Boolean,
    operationsActions: OperationsActions,
    updateStatus: String? = null,
    updateDownloadProgress: Float? = null,
    updateAvailable: Boolean = false,
    onOpenPrivacy: () -> Unit,
) {
    val effective = PrivacyIsolation.effective(
        settings.isolation,
        selectedProfile?.timeZone,
        selectedProfile?.language,
    )
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(onClick = onOpenPrivacy, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(16.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Privasi halaman", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Timezone ${effective.timeZone ?: "sistem"} • " +
                                "bahasa ${effective.language ?: "sistem"} • GPS/WebRTC diblokir",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Buka privasi halaman")
                }
            }
        }
        item {
            OperationsCard(
                settings = settings,
                appLockEnabled = appLockEnabled,
                biometricEnabled = biometricEnabled,
                actions = operationsActions,
                updateStatus = updateStatus,
                updateDownloadProgress = updateDownloadProgress,
                updateAvailable = updateAvailable,
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Tentang KharuiMuse", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Versi ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • " +
                                "pengelola multi-akun Muse dengan sesi terisolasi per slot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
