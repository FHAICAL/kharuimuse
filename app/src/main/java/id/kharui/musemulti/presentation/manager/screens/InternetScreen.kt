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
import id.kharui.musemulti.data.route.IpRiskTestResult
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.manager.components.DriveSyncActions
import id.kharui.musemulti.presentation.manager.components.DriveSyncCard
import id.kharui.musemulti.presentation.manager.components.DriveSyncUiState
import id.kharui.musemulti.presentation.manager.components.RouteActions
import id.kharui.musemulti.presentation.manager.components.RouteCard

/**
 * Menu Internet: VPN WireGuard global fail-closed, profil, tes kebocoran,
 * tes IP Risk (RouteCard), sinkronisasi Google Drive, plus jalan pintas ke
 * subhalaman Privasi.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InternetScreen(
    routeStatus: RouteStatus,
    routeMessage: String,
    profileName: String?,
    ipBefore: String?,
    ipNow: String?,
    profiles: List<VpnProfileMeta>,
    selectedProfileId: String?,
    ipRiskLoading: Boolean,
    ipRiskResult: IpRiskTestResult?,
    actions: RouteActions,
    driveSyncState: DriveSyncUiState,
    driveSyncActions: DriveSyncActions,
    onOpenPrivacy: () -> Unit,
) {
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            RouteCard(
                routeStatus = routeStatus,
                routeMessage = routeMessage,
                profileName = profileName,
                ipBefore = ipBefore,
                ipNow = ipNow,
                profiles = profiles,
                selectedProfileId = selectedProfileId,
                ipRiskLoading = ipRiskLoading,
                ipRiskResult = ipRiskResult,
                actions = actions,
            )
        }
        item {
            DriveSyncCard(state = driveSyncState, actions = driveSyncActions)
        }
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
                            "Timezone, bahasa, GPS, dan WebRTC halaman sesi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Filled.ChevronRight, contentDescription = "Buka privasi halaman")
                }
            }
        }
    }
}
