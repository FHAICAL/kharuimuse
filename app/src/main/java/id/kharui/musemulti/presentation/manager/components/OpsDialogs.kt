package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/** Dialog diagnostik teredaksi: salin ke clipboard atau simpan ke file. */
@Composable
internal fun DiagnosticsDialog(
    text: String,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diagnostik teredaksi") },
        text = {
            Text(
                text,
                modifier = Modifier.verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Salin")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSave, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Simpan")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Tutup")
                }
            }
        },
    )
}

/** Dialog pembaruan GitHub: info, unduh & pasang, lewati, atau nanti. */
@Composable
internal fun UpdateDialog(
    text: String,
    canDownload: Boolean,
    downloadProgress: Float?,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pembaruan KharuiMuse") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(text)
                if (downloadProgress != null) {
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Mengunduh ${(downloadProgress * 100).toInt()}%…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (downloadProgress != null) {
                TextButton(
                    onClick = onCancelDownload,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Batalkan unduhan") }
            } else if (canDownload) {
                Button(onClick = onDownload, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Unduh & pasang")
                }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Mengerti")
                }
            }
        },
        dismissButton = {
            Row {
                if (canDownload && downloadProgress == null) {
                    TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Lewati versi ini")
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Nanti")
                }
            }
        },
    )
}

/**
 * Dialog PIN aplikasi. Mode "set" mengatur/mengganti PIN, mode "disable"
 * meminta PIN saat ini untuk mematikan kunci.
 */
@Composable
internal fun PinDialog(
    mode: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pinInput by remember(mode) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (mode == "set") "Atur PIN aplikasi" else "Matikan kunci aplikasi") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (mode == "set") {
                        "PIN 4–12 digit. PIN tidak disimpan plaintext."
                    } else {
                        "Masukkan PIN saat ini untuk mematikan kunci."
                    },
                )
                OutlinedTextField(
                    pinInput,
                    { pinInput = it.filter(Char::isDigit).take(12) },
                    label = { Text("PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pinInput); onDismiss() },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (mode == "set") "Simpan" else "Matikan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}

/**
 * Dialog passphrase backup/restore metadata. Passphrase minimal 8 karakter;
 * error ditampilkan di form dan dialog tetap terbuka.
 */
@Composable
internal fun BackupDialog(
    mode: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember(mode) { mutableStateOf("") }
    var error by remember(mode) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (mode == "export") "Backup metadata" else "Pulihkan backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (mode == "export") {
                        "Backup terenkripsi passphrase. Isinya metadata akun, pengaturan, " +
                            "email autofill, dan metadata profil. Cookie dan isi .conf tidak ikut."
                    } else {
                        "Restore mengganti metadata akun dan pengaturan. Sesi login WebView " +
                            "tidak disentuh. Profil tanpa config lokal akan dilewati."
                    },
                )
                OutlinedTextField(
                    passphrase,
                    { passphrase = it; error = null },
                    label = { Text("Passphrase") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (passphrase.length < 8) {
                        error = "Passphrase minimal 8 karakter."
                    } else {
                        onConfirm(passphrase)
                        onDismiss()
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (mode == "export") "Pilih file" else "Pulihkan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        },
    )
}
