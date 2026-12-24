package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.data.local.AppSettings

/** Aksi pengaturan & keamanan yang disediakan root coordinator. */
data class OperationsActions(
    val onVpnNotifications: (Boolean) -> Unit,
    val onUpdateAutoCheck: (Boolean) -> Unit,
    val onUpdateNotifications: (Boolean) -> Unit,
    val onCheckUpdate: () -> Unit,
    val onSkipUpdate: () -> Unit,
    val onUnskipUpdate: () -> Unit,
    val onDiagnostics: () -> Unit,
    val onSetPin: () -> Unit,
    val onDisablePin: () -> Unit,
    val onBiometric: (Boolean) -> Unit,
    val onExportBackup: () -> Unit,
    val onImportBackup: () -> Unit,
)

/**
 * Kartu pengaturan & keamanan: notifikasi VPN, pembaruan (manual/otomatis/
 * notifikasi/lewati build), diagnostik teredaksi, PIN/biometrik, dan
 * backup/restore metadata. Murni tampilan; efek dimiliki root coordinator.
 */
@Composable
internal fun OperationsCard(
    settings: AppSettings,
    appLockEnabled: Boolean,
    biometricEnabled: Boolean,
    actions: OperationsActions,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Pengaturan & keamanan", style = MaterialTheme.typography.titleMedium)
            SettingSwitch("Notifikasi event VPN", settings.vpnNotifications, actions.onVpnNotifications)
            SettingSwitch("Cek pembaruan otomatis", settings.updateAutoCheck, actions.onUpdateAutoCheck)
            SettingSwitch("Notifikasi pembaruan", settings.updateNotifications, actions.onUpdateNotifications)
            if (settings.lastUpdateCheckAt > 0L) {
                Text(
                    "Pembaruan terakhir dicek: ${formatDateTime(settings.lastUpdateCheckAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (settings.skippedUpdateDigest != null) {
                Text(
                    "Satu build dilewati dari notifikasi pembaruan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "APK GitHub build-terbaru bertanda tangan debug berbeda. Jangan instal APK itu atau hapus aplikasi untuk memaksanya; update aman hanya APK stable-signed dari chat.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = actions.onCheckUpdate,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Cek update", maxLines = 1) }
                if (settings.skippedUpdateDigest != null) {
                    OutlinedButton(
                        onClick = actions.onUnskipUpdate,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Batal lewati", maxLines = 1) }
                } else {
                    OutlinedButton(
                        onClick = actions.onSkipUpdate,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Lewati build", maxLines = 1) }
                }
            }
            OutlinedButton(
                onClick = actions.onDiagnostics,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Diagnostik teredaksi") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = actions.onSetPin,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text(if (appLockEnabled) "Ganti PIN" else "Atur PIN")
                }
                if (appLockEnabled) {
                    OutlinedButton(
                        onClick = actions.onDisablePin,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Matikan kunci", maxLines = 1) }
                }
            }
            SettingSwitch("Buka kunci dengan biometrik", biometricEnabled, actions.onBiometric)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = actions.onExportBackup,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Backup", maxLines = 1) }
                OutlinedButton(
                    onClick = actions.onImportBackup,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Pulihkan", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
