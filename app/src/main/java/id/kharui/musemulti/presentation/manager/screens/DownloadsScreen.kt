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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.presentation.manager.components.formatBytes
import id.kharui.musemulti.presentation.manager.components.formatDateTime
import id.kharui.musemulti.presentation.manager.components.queryDownloadSize
import id.kharui.musemulti.presentation.session.download.RecentDownloadsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Menu Unduhan: riwayat unduhan terakhir dari semua slot (nama, slot,
 * waktu, lokasi, ukuran bila provider URI menyediakannya), dengan aksi
 * buka/bagikan dan bersihkan riwayat (konfirmasi dulu; file tidak dihapus).
 */
@Composable
internal fun DownloadsScreen(
    downloads: List<RecentDownloadsStore.RecentDownload>,
    onOpen: (RecentDownloadsStore.RecentDownload) -> Unit,
    onShare: (RecentDownloadsStore.RecentDownload) -> Unit,
    onClear: () -> Unit,
    onTestSave: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Unduhan terakhir (${downloads.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (downloads.isNotEmpty()) {
                    TextButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(
                            Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Bersihkan")
                    }
                }
            }
        }
        item {
            TextButton(onClick = onTestSave, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tes simpan file")
            }
        }
        item {
            Text(
                "Semua unduhan tersimpan di Download/KharuiMuse, dipisah ke subfolder " +
                    "Gambar, Video, Audio, Dokumen, dan Lainnya.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (downloads.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp),
                        )
                        Text("Belum ada unduhan.", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "File yang diunduh dari sesi akun akan muncul di sini.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        items(
            downloads,
            key = { "${it.atMs}|${it.slot}|${it.fileName}|${it.uri}" },
        ) { download ->
            DownloadRow(
                download = download,
                onOpen = { onOpen(download) },
                onShare = { onShare(download) },
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Bersihkan riwayat unduhan?") },
            text = {
                Text(
                    "Daftar riwayat akan dikosongkan. File hasil unduhan tidak dihapus " +
                        "dari perangkat.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmClear = false; onClear() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Bersihkan") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClear = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun DownloadRow(
    download: RecentDownloadsStore.RecentDownload,
    onOpen: () -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    // Ukuran hanya dari metadata provider URI (lokal, tanpa jaringan),
    // dibaca di thread latar dan boleh tidak tersedia.
    val sizeBytes by produceState<Long?>(initialValue = null, download.uri) {
        value = withContext(Dispatchers.IO) { queryDownloadSize(context, download.uri) }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        download.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append("Slot ${download.slot}")
                            if (download.atMs > 0L) {
                                append(" • ${formatDateTime(download.atMs)}")
                            }
                            sizeBytes?.let { append(" • ${formatBytes(it)}") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        download.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onOpen,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Buka") }
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Bagikan") }
            }
        }
    }
}
