package id.kharui.musemulti.presentation.manager.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.data.local.AppSettings
import id.kharui.musemulti.domain.model.IsolationSettings
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.manager.components.PrivacyCard

/**
 * Subhalaman Privasi (di bawah Pengaturan, dengan tombol back): mode
 * timezone/bahasa AUTO/CUSTOM/SYSTEM dan penjelasan GPS/WebRTC terblokir.
 */
@Composable
internal fun PrivacyScreen(
    settings: AppSettings,
    selectedProfile: VpnProfileMeta?,
    onSave: (IsolationSettings) -> Unit,
) {
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            PrivacyCard(
                settings = settings,
                selectedProfile = selectedProfile,
                onSave = onSave,
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Cara kerja", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "• Otomatis: timezone dan bahasa mengikuti profil VPN terpilih " +
                            "(atau nilai netral bila belum ada profil), tidak pernah " +
                            "membocorkan nilai sistem perangkat.\n" +
                            "• Kustom: nilai yang kamu isi sendiri, setelah disanitasi.\n" +
                            "• Sistem: halaman melihat timezone dan bahasa perangkat apa adanya.\n" +
                            "• GPS dan WebRTC selalu diblokir di halaman sesi, apa pun modenya.\n" +
                            "Perubahan berlaku penuh setelah sesi dibuka ulang.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
