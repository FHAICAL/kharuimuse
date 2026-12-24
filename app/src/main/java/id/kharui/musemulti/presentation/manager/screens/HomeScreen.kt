package id.kharui.musemulti.presentation.manager.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.presentation.manager.HomeSummary
import id.kharui.musemulti.presentation.manager.HomeWarning
import id.kharui.musemulti.presentation.manager.ManagerUiState
import id.kharui.musemulti.presentation.manager.routeStatusLabel
import id.kharui.musemulti.presentation.theme.OnWarningContainer
import id.kharui.musemulti.presentation.theme.WarningContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Beranda: ringkasan status VPN/akun dari state yang sudah ada (tanpa
 * request jaringan baru) plus shortcut ke Akun, Internet, dan kedua tes.
 * Shortcut tes menjalankan tes lalu membuka Internet agar hasilnya terlihat;
 * state tes hidup di root coordinator sehingga tidak hilang saat pindah menu.
 */
@Composable
internal fun HomeScreen(
    summary: HomeSummary,
    listState: ManagerUiState,
    onOpenAccounts: () -> Unit,
    onOpenInternet: () -> Unit,
    onLeakTest: () -> Unit,
    onIpRiskTest: () -> Unit,
    onOpenAccount: (Account) -> Unit,
    onRetryLoad: () -> Unit,
) {
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.VpnLock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                routeStatusLabel(summary.routeStatus),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                summary.routeMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Text(
                        buildString {
                            append("Profil: ${summary.profileName ?: "belum ada"}")
                            summary.profileCountry?.let { append(" • $it") }
                            append(" • IP publik: ${summary.publicIp ?: "belum diketahui"}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        if (summary.warning != HomeWarning.NONE) {
            item {
                val failClosed = summary.warning != HomeWarning.DIRECT_IP_ASLI
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (failClosed) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            WarningContainer
                        },
                    ),
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (failClosed) Icons.Filled.Shield else Icons.Filled.Warning,
                            contentDescription = null,
                            tint = if (failClosed) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                OnWarningContainer
                            },
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            when (summary.warning) {
                                HomeWarning.DIRECT_IP_ASLI ->
                                    "VPN mati. Semua akun memakai IP asli perangkat. " +
                                        "Nyalakan VPN di menu Internet bila ingin menyembunyikannya."
                                HomeWarning.CONNECTING_BLOCKED ->
                                    "VPN sedang menyambung. Trafik ditahan (fail-closed) " +
                                        "agar IP asli tidak bocor."
                                HomeWarning.FAILED_BLOCKED ->
                                    "VPN gagal terhubung dan trafik ditahan (fail-closed). " +
                                        "IP asli tidak dipakai diam-diam; periksa menu Internet."
                                HomeWarning.NONE -> ""
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (failClosed) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                OnWarningContainer
                            },
                        )
                    }
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Akun", style = MaterialTheme.typography.titleMedium)
                    when (listState) {
                        ManagerUiState.Loading -> Box(
                            Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                        ManagerUiState.Empty -> Text(
                            "Belum ada akun. Tambahkan akun pertamamu di menu Akun.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        is ManagerUiState.Error -> Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(listState.message, Modifier.weight(1f))
                            }
                            Button(
                                onClick = onRetryLoad,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Coba Lagi") }
                        }
                        is ManagerUiState.Content -> {
                            Text(
                                "${summary.accountCount}/${SlotConstraints.MAX_ACCOUNTS} akun • " +
                                    "${summary.signedInCount} sudah login • " +
                                    "${summary.sleepingCount} tidur",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            val last = summary.lastActiveAccount
                            if (last != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Terakhir aktif: ${last.alias} (slot ${last.slot})",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Text(
                                            SimpleDateFormat(
                                                "d MMM yyyy HH:mm",
                                                Locale("id", "ID"),
                                            ).format(Date(last.lastActiveAt)),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onOpenAccount(last) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) { Text("Buka") }
                                }
                            } else {
                                Text(
                                    "Belum ada akun yang pernah dibuka.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Shortcut", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShortcutButton(
                    label = "Akun",
                    icon = Icons.Filled.Group,
                    onClick = onOpenAccounts,
                    modifier = Modifier.weight(1f),
                )
                ShortcutButton(
                    label = "Internet",
                    icon = Icons.Filled.VpnLock,
                    onClick = onOpenInternet,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShortcutButton(
                    label = "Tes kebocoran",
                    icon = Icons.Filled.WaterDrop,
                    onClick = onLeakTest,
                    modifier = Modifier.weight(1f),
                )
                ShortcutButton(
                    label = "Tes IP Risk",
                    icon = Icons.Filled.Speed,
                    onClick = onIpRiskTest,
                    modifier = Modifier.weight(1f),
                )
            }
            }
        }
    }
}

@Composable
private fun ShortcutButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1)
    }
}
