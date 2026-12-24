package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.domain.model.VpnProfileMeta

/**
 * File .conf yang sudah dibaca & divalidasi full-tunnel, menunggu metadata
 * profil dari pengguna. Isi .conf hanya hidup di memori sampai disimpan
 * terenkripsi; tidak pernah ditampilkan.
 */
internal data class PendingImport(
    val confText: String,
    val fileName: String,
    val endpoint: String,
    val replaceProfileId: String? = null,
    val suggestedName: String,
    val suggestedCountry: String,
    val suggestedTimeZone: String,
    val suggestedLanguage: String,
)

/**
 * Dialog metadata impor/impor ulang profil VPN. [onConfirm] mengembalikan
 * `true` bila profil tersimpan dan dialog boleh ditutup.
 */
@Composable
internal fun ImportProfileDialog(
    pending: PendingImport,
    onConfirm: (name: String, country: String, timeZone: String, language: String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var importName by remember(pending) { mutableStateOf(pending.suggestedName) }
    var importCountry by remember(pending) { mutableStateOf(pending.suggestedCountry) }
    var importTimeZone by remember(pending) { mutableStateOf(pending.suggestedTimeZone) }
    var importLanguage by remember(pending) { mutableStateOf(pending.suggestedLanguage) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (pending.replaceProfileId == null) {
                    "Impor profil VPN"
                } else {
                    "Impor ulang profil VPN"
                },
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Endpoint: ${pending.endpoint}")
                Text("Isi .conf akan disimpan terenkripsi dan tidak ditampilkan lagi.")
                OutlinedTextField(
                    importName,
                    { importName = it },
                    label = { Text("Nama profil") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    importCountry,
                    { importCountry = it },
                    label = { Text("Negara") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    importTimeZone,
                    { importTimeZone = it },
                    label = { Text("Timezone halaman") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    importLanguage,
                    { importLanguage = it },
                    label = { Text("Bahasa halaman") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (onConfirm(importName, importCountry, importTimeZone, importLanguage)) {
                        onDismiss()
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

@Composable
internal fun EditProfileDialog(
    profile: VpnProfileMeta,
    onConfirm: (name: String, country: String, timeZone: String, language: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    var country by remember(profile.id) { mutableStateOf(profile.country) }
    var timeZone by remember(profile.id) { mutableStateOf(profile.timeZone) }
    var language by remember(profile.id) { mutableStateOf(profile.language) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit profil VPN") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Endpoint: ${profile.endpoint}")
                if (profile.source.name == "DRIVE") {
                    Text(
                        "Profil ini berasal dari Google Drive. Metadata dari file sidecar " +
                            "Drive dapat menimpa perubahan ini pada sinkronisasi berikutnya.",
                    )
                }
                OutlinedTextField(
                    name, { name = it }, label = { Text("Nama profil") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    country, { country = it }, label = { Text("Negara") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    timeZone, { timeZone = it }, label = { Text("Timezone halaman") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    language, { language = it }, label = { Text("Bahasa halaman") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, country, timeZone, language); onDismiss() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

@Composable
internal fun DeleteProfileDialog(
    profile: VpnProfileMeta,
    isActive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Hapus profil VPN?") },
        text = {
            Text(
                "Profil “${profile.name}” dan config terenkripsinya akan dihapus." +
                    if (isActive) {
                        " Profil ini sedang aktif/terpilih: tunnel akan dihentikan dan " +
                            "trafik tetap diblokir (fail-closed) sampai Anda memilih " +
                            "profil lain atau mematikan VPN. Aplikasi tidak akan diam-diam " +
                            "memakai IP langsung."
                    } else {
                        ""
                    },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(); onDismiss() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Hapus") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

/** Hasil tes kebocoran (dialog di root agar tetap tampil saat pindah menu). */
@Composable
internal fun LeakTestDialog(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tes kebocoran") },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        },
    )
}
