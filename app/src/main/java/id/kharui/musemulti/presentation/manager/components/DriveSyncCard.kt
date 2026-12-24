package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.data.drive.DriveFolderMeta
import id.kharui.musemulti.data.drive.DriveSyncConfig
import id.kharui.musemulti.presentation.theme.Warning

/** State tampilan sinkronisasi Google Drive (dari settings + state root). */
data class DriveSyncUiState(
    val accountEmail: String?,
    val folderId: String?,
    val lastSyncAt: Long,
    val lastSummary: String?,
    val autoSyncEnabled: Boolean,
    val needsReconnect: Boolean,
    val syncing: Boolean,
    val error: String?,
    val warnings: List<String>,
    val folderNotFound: Boolean,
    val folderChoices: List<DriveFolderMeta>,
)

data class DriveSyncActions(
    val onConnect: () -> Unit,
    val onSyncNow: () -> Unit,
    val onSwitchAccount: () -> Unit,
    val onDisconnect: () -> Unit,
    val onAutoSyncToggle: (Boolean) -> Unit,
    val onChooseFolder: (DriveFolderMeta) -> Unit,
    val onDismissFolderChoice: () -> Unit,
)

/**
 * Bagian "Sinkronisasi Google Drive" di menu Internet: status akun/folder,
 * hubungkan/sinkronkan/ganti akun/putuskan, toggle otomatis, hasil dan
 * error. Setiap pengguna memakai akun Google dan folder
 * "KharuiMuse VPN" miliknya sendiri.
 */
@Composable
internal fun DriveSyncCard(
    state: DriveSyncUiState,
    actions: DriveSyncActions,
) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CloudSync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Sinkronisasi Google Drive",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (state.syncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
            Text(
                "Profil VPN disinkronkan dari folder “${DriveSyncConfig.FOLDER_NAME}” " +
                    "di Google Drive akunmu sendiri. Satu file .conf per server; " +
                    "sidecar JSON opsional dengan nama sama untuk nama/negara/" +
                    "timezone/bahasa. Tambah/hapus server cukup dengan mengubah isi folder.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Jangan bagikan folder ini ke siapa pun: file .conf berisi private key VPN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Text(
                "Akun: ${state.accountEmail ?: "belum terhubung"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Folder: " + when {
                    state.folderId != null ->
                        "“${DriveSyncConfig.FOLDER_NAME}” (${state.folderId.take(8)}…)"
                    state.accountEmail != null -> "belum ditemukan/dipilih"
                    else -> "-"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Terakhir sinkron: " +
                    if (state.lastSyncAt > 0L) formatDateTime(state.lastSyncAt) else "belum pernah",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.lastSummary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            if (state.needsReconnect) {
                Text(
                    "Perlu hubungkan ulang: akses Google Drive tidak tersedia di " +
                        "background. Tekan Hubungkan untuk menyetujui lagi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.folderNotFound) {
                Text(
                    "Folder “${DriveSyncConfig.FOLDER_NAME}” belum ada di Drive akun ini. " +
                        "Buat folder dengan nama persis itu di Google Drive, isi file .conf " +
                        "servermu, lalu tekan Sinkronkan sekarang.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            state.warnings.forEach { warning ->
                Text(
                    warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = Warning,
                )
            }
            state.error?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Sinkron otomatis", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Saat aplikasi/menu Internet dibuka dan berkala 6 jam.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.autoSyncEnabled,
                    onCheckedChange = actions.onAutoSyncToggle,
                )
            }

            if (state.accountEmail == null) {
                Button(
                    onClick = actions.onConnect,
                    enabled = !state.syncing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Hubungkan Google Drive") }
            } else {
                Button(
                    onClick = actions.onSyncNow,
                    enabled = !state.syncing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(if (state.syncing) "Menyinkronkan…" else "Sinkronkan sekarang")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = actions.onSwitchAccount,
                        enabled = !state.syncing,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Ganti akun", maxLines = 1) }
                    OutlinedButton(
                        onClick = actions.onDisconnect,
                        enabled = !state.syncing,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Putuskan", maxLines = 1) }
                }
                Text(
                    "Putuskan hanya melepas akses di aplikasi ini dan mematikan sinkron " +
                        "otomatis; profil yang sudah tersinkron tetap ada. Cabut izin penuh " +
                        "di pengaturan akun Google bila perlu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (state.folderChoices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = actions.onDismissFolderChoice,
            title = { Text("Pilih folder ${DriveSyncConfig.FOLDER_NAME}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Ada ${state.folderChoices.size} folder bernama sama di Drive " +
                            "akun ini. Pilih folder yang berisi file .conf servermu.",
                    )
                    state.folderChoices.forEach { folder ->
                        OutlinedButton(
                            onClick = { actions.onChooseFolder(folder) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(
                                buildString {
                                    append("Folder ${folder.id.take(8)}…")
                                    folder.ownerEmails.firstOrNull()?.let { append(" • $it") }
                                    if (folder.shared) append(" • dibagikan")
                                    folder.modifiedTime?.let { append(" • diubah $it") }
                                },
                                maxLines = 2,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = actions.onDismissFolderChoice,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Batal") }
            },
        )
    }
}
