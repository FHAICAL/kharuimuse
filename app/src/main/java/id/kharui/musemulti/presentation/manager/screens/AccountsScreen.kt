package id.kharui.musemulti.presentation.manager.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.presentation.manager.ManagerUiState
import id.kharui.musemulti.presentation.manager.components.AccountCard
import id.kharui.musemulti.presentation.manager.components.EmptyState

/**
 * Menu Akun: daftar sampai 50 akun terisolasi. FAB "Tambah Akun" hanya
 * tampil di menu ini (diatur root coordinator). Membuka akun meluncurkan
 * Activity sesi native per slot, bukan destinasi NavController.
 */
@Composable
internal fun AccountsScreen(
    listState: ManagerUiState,
    onOpen: (Account) -> Unit,
    onRename: (Account) -> Unit,
    onDelete: (Account) -> Unit,
    onEmail: (Account) -> Unit,
    onMediaPermissions: (Account) -> Unit,
    onMove: (Account, Int) -> Unit,
    onToggleSleep: (Account) -> Unit,
    onAdd: () -> Unit,
    onRetryLoad: () -> Unit,
) {
    when (listState) {
        ManagerUiState.Empty -> EmptyState(onAddClicked = onAdd)
        else -> LazyColumn(
            state = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = 112.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (listState) {
                ManagerUiState.Loading -> item {
                    Box(
                        Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                }
                is ManagerUiState.Error -> item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Filled.ErrorOutline, contentDescription = null)
                            Spacer(Modifier.height(8.dp))
                            Text(listState.message)
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = onRetryLoad,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("Coba Lagi") }
                        }
                    }
                }
                is ManagerUiState.Content -> {
                    item {
                        Text(
                            "Akun (${listState.accounts.size}/${SlotConstraints.MAX_ACCOUNTS})",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    items(listState.accounts, key = { it.slot }) { account ->
                        AccountCard(
                            account = account,
                            onOpen = onOpen,
                            onRename = onRename,
                            onDelete = onDelete,
                            onEmail = onEmail,
                            onMediaPermissions = onMediaPermissions,
                            onMove = onMove,
                            onToggleSleep = onToggleSleep,
                        )
                    }
                }
                ManagerUiState.Empty -> Unit // ditangani di luar LazyColumn
            }
        }
    }
}
