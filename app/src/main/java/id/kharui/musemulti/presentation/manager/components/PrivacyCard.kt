package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.data.local.AppSettings
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.IsolationSettings
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.session.PrivacyIsolation

/**
 * Kartu privasi halaman: mode timezone/bahasa AUTO/CUSTOM/SYSTEM.
 * Draft memakai rememberSaveable agar perubahan yang belum disimpan tidak
 * hilang saat pengguna pindah menu lalu kembali (state navigasi disimpan).
 */
@Composable
internal fun PrivacyCard(
    settings: AppSettings,
    selectedProfile: VpnProfileMeta?,
    onSave: (IsolationSettings) -> Unit,
) {
    var timeZoneMode by rememberSaveable(settings.isolation) {
        mutableStateOf(settings.isolation.timeZoneMode)
    }
    var languageMode by rememberSaveable(settings.isolation) {
        mutableStateOf(settings.isolation.languageMode)
    }
    var customTimeZone by rememberSaveable(settings.isolation) {
        mutableStateOf(settings.isolation.customTimeZone)
    }
    var customLanguage by rememberSaveable(settings.isolation) {
        mutableStateOf(settings.isolation.customLanguage)
    }
    val effective = PrivacyIsolation.effective(
        settings.isolation,
        selectedProfile?.timeZone,
        selectedProfile?.language,
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Privasi halaman", style = MaterialTheme.typography.titleMedium)
            Text(
                "Efektif: timezone ${effective.timeZone ?: "sistem"} • " +
                    "bahasa ${effective.language ?: "sistem"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "GPS dan WebRTC selalu diblokir di halaman sesi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ModeRow("Timezone", timeZoneMode) { timeZoneMode = it }
            if (timeZoneMode == IsolationMode.CUSTOM) {
                OutlinedTextField(
                    customTimeZone,
                    { customTimeZone = it },
                    label = { Text("Timezone custom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ModeRow("Bahasa", languageMode) { languageMode = it }
            if (languageMode == IsolationMode.CUSTOM) {
                OutlinedTextField(
                    customLanguage,
                    { customLanguage = it },
                    label = { Text("Bahasa custom") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Otomatis mengikuti profil VPN terpilih. Sistem memakai nilai " +
                    "perangkat apa adanya, jadi timezone/bahasa asli bisa terlihat halaman.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    onSave(
                        settings.isolation.copy(
                            timeZoneMode = timeZoneMode,
                            customTimeZone = PrivacyIsolation.sanitizeTimeZone(
                                customTimeZone,
                                "Asia/Singapore",
                            ),
                            languageMode = languageMode,
                            customLanguage = PrivacyIsolation.sanitizeLanguage(
                                customLanguage,
                                "en-SG",
                            ),
                        ),
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Simpan privasi") }
        }
    }
}

@Composable
private fun ModeRow(label: String, mode: IsolationMode, onChange: (IsolationMode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IsolationMode.values().forEach { entry ->
                val buttonModifier = Modifier.weight(1f).height(48.dp)
                val entryLabel = when (entry) {
                    IsolationMode.AUTO -> "Otomatis"
                    IsolationMode.CUSTOM -> "Kustom"
                    IsolationMode.SYSTEM -> "Sistem"
                }
                if (entry == mode) {
                    Button(
                        onClick = { onChange(entry) },
                        modifier = buttonModifier,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { Text(entryLabel, maxLines = 1) }
                } else {
                    OutlinedButton(
                        onClick = { onChange(entry) },
                        modifier = buttonModifier,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { Text(entryLabel, maxLines = 1) }
                }
            }
        }
    }
}
