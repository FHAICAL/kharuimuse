package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.presentation.manager.ManagerDialog
import id.kharui.musemulti.presentation.manager.MediaDecisionEntry
import id.kharui.musemulti.presentation.session.MediaKind
import id.kharui.musemulti.presentation.session.StoredMediaDecision

/**
 * Dialog tambah/ganti nama/hapus akun. State form hidup di ViewModel
 * (ManagerDialog) sehingga selamat dari rotasi dan pindah menu.
 */
@Composable
internal fun AccountManagerDialog(
    dialog: ManagerDialog?,
    onInputChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    when (dialog) {
        is ManagerDialog.Add -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Tambah Akun — Slot ${dialog.targetSlot}") },
            text = {
                OutlinedTextField(
                    value = dialog.input,
                    onValueChange = onInputChange,
                    label = { Text("Nama akun") },
                    placeholder = { Text("mis. Utama / Kerja / Cadangan") },
                    supportingText = {
                        Text("Kosongkan untuk nama default “Akun ${dialog.targetSlot}”")
                    },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Tambah")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
        is ManagerDialog.Rename -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Ganti Nama") },
            text = {
                OutlinedTextField(
                    value = dialog.input,
                    onValueChange = onInputChange,
                    label = { Text("Nama akun") },
                    singleLine = true,
                    isError = dialog.error != null,
                    supportingText = { dialog.error?.let { Text(it) } },
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
        is ManagerDialog.Delete -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Hapus Akun?") },
            text = {
                Text(
                    "“${dialog.account.alias}” (slot ${dialog.account.slot}) akan dihapus dari daftar " +
                        "dan data sesinya dibersihkan saat slot dipakai lagi. Lanjut?",
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            },
        )
        null -> Unit
    }
}

/**
 * Dialog email autofill satu akun. [onConfirm] mengembalikan `true` bila
 * dialog boleh ditutup (input valid dan tersimpan).
 */
@Composable
internal fun EmailAutofillDialog(
    account: Account,
    initialEmail: String,
    initialEnabled: Boolean,
    onConfirm: (email: String, enabled: Boolean) -> Boolean,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var emailInput by remember(account.slot) { mutableStateOf(initialEmail) }
    var emailEnabled by remember(account.slot) { mutableStateOf(initialEnabled) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Email autofill — ${account.alias}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Hanya email yang disimpan terenkripsi. Password tidak pernah disimpan.")
                OutlinedTextField(
                    emailInput,
                    { emailInput = it },
                    label = { Text("Email login") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Aktifkan autofill", Modifier.weight(1f))
                    Switch(emailEnabled, { emailEnabled = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (onConfirm(emailInput, emailEnabled)) onDismiss() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Simpan") }
        },
        dismissButton = {
            Row {
                TextButton(
                    onClick = { onDelete(); onDismiss() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Hapus") }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            }
        },
    )
}

/**
 * Keputusan izin mikrofon/kamera yang tersimpan untuk satu akun.
 * Pengguna bisa membalik keputusan (izinkan/blokir) atau mencabutnya
 * (keputusan dihapus; halaman akan bertanya lagi). Kebijakan host tidak
 * berubah: hanya host Muse yang bisa memakai keputusan tersimpan.
 */
@Composable
internal fun MediaPermissionsDialog(
    account: Account,
    entries: List<MediaDecisionEntry>,
    onSetDecision: (MediaDecisionEntry, StoredMediaDecision) -> Unit,
    onRevoke: (MediaDecisionEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Izin mikrofon & kamera — ${account.alias}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Keputusan yang pernah kamu simpan untuk akun ini. " +
                        "Cabut untuk ditanya lagi saat halaman meminta izin.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (entries.isEmpty()) {
                    Text(
                        "Belum ada keputusan tersimpan untuk akun ini.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                entries.forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${if (entry.kind == MediaKind.MICROPHONE) "Mikrofon" else "Kamera"} • ${entry.host}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            if (entry.decision == StoredMediaDecision.ALWAYS) {
                                "Selalu izinkan"
                            } else {
                                "Diblokir"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = {
                                    onSetDecision(
                                        entry,
                                        if (entry.decision == StoredMediaDecision.ALWAYS) {
                                            StoredMediaDecision.BLOCKED
                                        } else {
                                            StoredMediaDecision.ALWAYS
                                        },
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    if (entry.decision == StoredMediaDecision.ALWAYS) {
                                        "Blokir"
                                    } else {
                                        "Izinkan"
                                    },
                                )
                            }
                            TextButton(
                                onClick = { onRevoke(entry) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Cabut") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        },
    )
}
