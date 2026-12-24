package id.kharui.musemulti.presentation.manager.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountCard(
    account: Account,
    onOpen: (Account) -> Unit,
    onRename: (Account) -> Unit,
    onDelete: (Account) -> Unit,
    onEmail: (Account) -> Unit,
    onMediaPermissions: (Account) -> Unit,
    onMove: (Account, Int) -> Unit,
    onToggleSleep: (Account) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val statusText = when {
        account.sleeping -> "Tidur (hemat RAM)"
        account.sessionStatus == AccountSessionStatus.SIGNED_IN -> "Sudah login"
        account.sessionStatus == AccountSessionStatus.SIGNED_OUT -> "Belum login"
        else -> "Status belum diketahui"
    }
    val lastActiveText = remember(account.lastActiveAt, account.createdAt) {
        if (account.lastActiveAt > 0L) {
            "terakhir aktif " + SimpleDateFormat("d MMM HH:mm", Locale("id", "ID"))
                .format(Date(account.lastActiveAt))
        } else {
            "dibuat " + SimpleDateFormat("d MMM yyyy", Locale("id", "ID"))
                .format(Date(account.createdAt))
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { onOpen(account) }, onLongClick = { menuExpanded = true }),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = account.alias.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = account.slot.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = account.alias,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Slot ${account.slot} • $statusText",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = lastActiveText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu akun ${account.alias}")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Email autofill") },
                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                        onClick = { menuExpanded = false; onEmail(account) },
                    )
                    DropdownMenuItem(
                        text = { Text("Izin mikrofon & kamera") },
                        leadingIcon = { Icon(Icons.Filled.Mic, contentDescription = null) },
                        onClick = { menuExpanded = false; onMediaPermissions(account) },
                    )
                    DropdownMenuItem(
                        text = { Text("Pindah lebih awal") },
                        leadingIcon = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                        onClick = { menuExpanded = false; onMove(account, -1) },
                    )
                    DropdownMenuItem(
                        text = { Text("Pindah lebih akhir") },
                        leadingIcon = { Icon(Icons.Filled.ArrowDownward, contentDescription = null) },
                        onClick = { menuExpanded = false; onMove(account, 1) },
                    )
                    DropdownMenuItem(
                        text = { Text(if (account.sleeping) "Bangunkan akun" else "Tidurkan akun") },
                        leadingIcon = { Icon(Icons.Filled.Bedtime, contentDescription = null) },
                        onClick = { menuExpanded = false; onToggleSleep(account) },
                    )
                    DropdownMenuItem(
                        text = { Text("Ganti Nama") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuExpanded = false; onRename(account) },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus Akun") },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = { menuExpanded = false; onDelete(account) },
                    )
                }
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = null)
        }
    }
}
