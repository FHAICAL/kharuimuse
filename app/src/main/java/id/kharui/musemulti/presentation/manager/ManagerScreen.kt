package id.kharui.musemulti.presentation.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.kharui.musemulti.presentation.manager.components.AccountCard
import id.kharui.musemulti.presentation.manager.components.EmptyState

/**
 * Layar manager akun (satu-satunya destinasi Compose di aplikasi).
 *
 * Membuka sesi BUKAN navigasi NavController: sesi berjalan di Activity proses
 * lain, jadi di sini klik kartu hanya meminta izin debounce ke ViewModel lalu
 * memanggil [onOpenAccount] (effect meluncurkan Intent) yang disediakan host.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerScreen(
    viewModel: ManagerViewModel,
    onOpenAccount: (slot: Int) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.onSnackbarShown()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("KharuiMuse", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "Pengelola multi-akun Muse",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = viewModel::onAddClicked,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Tambah Akun") },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val list = state.list) {
                ManagerUiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                ManagerUiState.Empty -> {
                    EmptyState(onAddClicked = viewModel::onAddClicked)
                }

                is ManagerUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = list.message,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = viewModel::onRetryLoad) { Text("Coba Lagi") }
                    }
                }

                is ManagerUiState.Content -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(list.accounts, key = { it.slot }) { account ->
                            AccountCard(
                                account = account,
                                onOpen = { if (viewModel.tryOpenAccount(it.slot)) onOpenAccount(it.slot) },
                                onRename = viewModel::onRenameClicked,
                                onDelete = viewModel::onDeleteClicked,
                            )
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- dialog

    when (val dialog = state.dialog) {
        is ManagerDialog.Add -> {
            AlertDialog(
                onDismissRequest = viewModel::onDialogDismiss,
                title = { Text("Tambah Akun \u2014 Slot ${dialog.targetSlot}") },
                text = {
                    OutlinedTextField(
                        value = dialog.input,
                        onValueChange = viewModel::onDialogInputChange,
                        label = { Text("Nama akun") },
                        placeholder = { Text("mis. Utama / Kerja / Cadangan") },
                        supportingText = { Text("Kosongkan untuk nama default \u201CAkun ${dialog.targetSlot}\u201D") },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::onDialogConfirm) { Text("Tambah") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") }
                },
            )
        }

        is ManagerDialog.Rename -> {
            AlertDialog(
                onDismissRequest = viewModel::onDialogDismiss,
                title = { Text("Ganti Nama") },
                text = {
                    OutlinedTextField(
                        value = dialog.input,
                        onValueChange = viewModel::onDialogInputChange,
                        label = { Text("Nama akun") },
                        singleLine = true,
                        isError = dialog.error != null,
                        supportingText = {
                            if (dialog.error != null) Text(dialog.error!!)
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::onDialogConfirm) { Text("Simpan") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") }
                },
            )
        }

        is ManagerDialog.Delete -> {
            AlertDialog(
                onDismissRequest = viewModel::onDialogDismiss,
                title = { Text("Hapus Akun?") },
                text = {
                    Text(
                        "\u201C${dialog.account.alias}\u201D (slot ${dialog.account.slot}) akan dihapus dari daftar " +
                            "dan data sesinya (login/cookie) akan dibersihkan saat slot dipakai lagi. Lanjut?"
                    )
                },
                confirmButton = {
                    TextButton(onClick = viewModel::onDialogConfirm) { Text("Hapus") }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::onDialogDismiss) { Text("Batal") }
                },
            )
        }

        null -> Unit
    }
}
