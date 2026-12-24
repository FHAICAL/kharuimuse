package id.kharui.musemulti.presentation.manager.components

import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.kharui.musemulti.data.route.IpRiskTestResult
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.domain.model.VpnProfileSource
import id.kharui.musemulti.presentation.manager.routeStatusLabel
import id.kharui.musemulti.presentation.theme.Success
import id.kharui.musemulti.presentation.theme.Warning

/** Aksi jalur internet yang disediakan root coordinator ke layar Internet. */
data class RouteActions(
    val onToggle: (Boolean) -> Unit,
    val onImport: () -> Unit,
    val onSelectProfile: (VpnProfileMeta) -> Unit,
    val onEditProfile: (VpnProfileMeta) -> Unit,
    val onReimportProfile: (VpnProfileMeta) -> Unit,
    val onDeleteProfile: (VpnProfileMeta) -> Unit,
    val onRetry: () -> Unit,
    val onLeakTest: () -> Unit,
    val onIpRiskTest: (Boolean) -> Unit,
    val onOpenIpRiskReport: (String) -> Unit,
)

/**
 * Kartu jalur internet: saklar VPN global fail-closed, daftar profil
 * WireGuard, tes kebocoran, dan tes IP Risk. Murni tampilan; semua state
 * dan efek dimiliki root coordinator agar tidak hilang saat pindah menu.
 */
@Composable
internal fun RouteCard(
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
) {
    val desiredOn = routeStatus != RouteStatus.DIRECT
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Jalur Internet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        routeStatusLabel(routeStatus),
                        color = when (routeStatus) {
                            RouteStatus.CONNECTED -> Success
                            RouteStatus.CONNECTING -> Warning
                            RouteStatus.FAILED -> MaterialTheme.colorScheme.error
                            RouteStatus.DIRECT -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Switch(checked = desiredOn, onCheckedChange = actions.onToggle)
            }
            Text(routeMessage, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Profil: ${profileName ?: "belum ada"} • IP: ${ipBefore ?: "?"} → ${ipNow ?: "?"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Satu VPN global untuk semua akun. Layanan cek IP melihat IP yang dipakai, bukan akun Muse.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = actions.onImport,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Tambah profil (.conf)", maxLines = 1) }
                OutlinedButton(
                    onClick = actions.onLeakTest,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Tes kebocoran", maxLines = 1) }
                if (routeStatus == RouteStatus.FAILED) {
                    Button(
                        onClick = actions.onRetry,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) { Text("Coba lagi", maxLines = 1) }
                }
            }
            Button(
                onClick = { actions.onIpRiskTest(false) },
                enabled = !ipRiskLoading,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                if (ipRiskLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.height(18.dp).width(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Menguji IP Risk…", maxLines = 1)
                } else {
                    Text("Tes IP Risk", maxLines = 1)
                }
            }
            Text(
                "Saat ditekan, IP publik yang sedang dipakai aplikasi dikirim ke iprisk.top " +
                    "untuk dinilai. Tes tidak berjalan otomatis.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (val result = ipRiskResult) {
                is IpRiskTestResult.Success -> IpRiskResultContent(
                    result = result,
                    loading = ipRiskLoading,
                    onRefresh = { actions.onIpRiskTest(true) },
                    onOpenReport = { actions.onOpenIpRiskReport(result.report.reportUrl) },
                )
                is IpRiskTestResult.Failure -> Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        result.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { actions.onIpRiskTest(true) },
                            enabled = !ipRiskLoading,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) { Text("Coba lagi", maxLines = 1) }
                        if (result.reportUrl != null) {
                            OutlinedButton(
                                onClick = { actions.onOpenIpRiskReport(result.reportUrl) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) { Text("Laporan lengkap", maxLines = 1) }
                        }
                    }
                }
                null -> Unit
            }
            Text(
                "Profil / server VPN",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                "Ketuk Kelola untuk memilih/mengaktifkan, mengedit nama dan metadata, " +
                    "mengimpor ulang config, atau menghapus profil.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (profiles.isEmpty()) {
                Text(
                    "Belum ada profil VPN. Impor file WireGuard .conf untuk mulai.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            profiles.forEach { profile ->
                var menu by remember(profile.id) { mutableStateOf(false) }
                val selected = profile.id == selectedProfileId
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (selected) {
                            Icons.Filled.CheckCircle
                        } else {
                            Icons.Filled.RadioButtonUnchecked
                        },
                        contentDescription = if (selected) "Profil terpilih" else null,
                        tint = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "${profile.country} • ${profile.endpoint} • " +
                                "${profile.timeZone} • ${profile.language}" +
                                if (profile.source == VpnProfileSource.DRIVE) {
                                    " • Google Drive"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box {
                        TextButton(
                            onClick = { menu = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("Kelola") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Pilih & aktifkan") }, onClick = {
                                menu = false; actions.onSelectProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Edit nama & metadata") }, onClick = {
                                menu = false; actions.onEditProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Impor ulang .conf") }, onClick = {
                                menu = false; actions.onReimportProfile(profile)
                            })
                            DropdownMenuItem(text = { Text("Hapus profil") }, onClick = {
                                menu = false; actions.onDeleteProfile(profile)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IpRiskResultContent(
    result: IpRiskTestResult.Success,
    loading: Boolean,
    onRefresh: () -> Unit,
    onOpenReport: () -> Unit,
) {
    val report = result.report
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        report.score.toString(),
                        style = MaterialTheme.typography.displaySmall,
                        color = when {
                            report.score >= 80 -> Success
                            report.score >= 50 -> Warning
                            else -> MaterialTheme.colorScheme.error
                        },
                    )
                    Text(
                        "/100",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(report.healthLabel, style = MaterialTheme.typography.titleMedium)
                    report.verdict?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        "${result.routeLabel} • ${report.ip}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (result.fromCache) {
                        Text(
                            if (result.refreshTooSoon) {
                                "Hasil cache; refresh dibatasi 60 detik agar tidak membebani IPRisk."
                            } else {
                                "Hasil cache terakhir untuk IP ini."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            IpRiskField("Tipe IP", report.ipType)
            IpRiskField(
                "Lokasi",
                listOfNotNull(report.city, report.country)
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { null },
            )
            IpRiskField("ISP", report.isp)
            IpRiskField("ASN", report.asn)
            IpRiskField("Proxy/VPN", report.proxyVpn)
            IpRiskField("Tipe proxy", report.proxyType)
            IpRiskField("Datacenter", report.datacenter)
            IpRiskField("Sinyal perhatian", report.needsAttentionCount?.toString())
            IpRiskField("Pemeriksaan lolos", report.passedChecksCount?.toString())
            IpRiskField("Cakupan sumber", report.coverageSources?.let { "$it sumber" })
            IpRiskField("Snapshot IPRisk", report.checkedAtText)

            if (report.attentionSignals.isNotEmpty()) {
                Text("Perlu perhatian", style = MaterialTheme.typography.titleSmall)
                report.attentionSignals.forEach { signal ->
                    Text("• $signal", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (report.isStale()) {
                Text(
                    "Peringatan: snapshot IPRisk sudah lebih dari 24 jam. " +
                        "Skor dapat berubah setelah laporan diperbarui.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Warning,
                )
            }
            Text(
                "Skor lebih tinggi berarti lebih sedikit sinyal risiko menurut IPRisk, " +
                    "bukan jaminan diterima Muse atau layanan lain. IP VPN/datacenter " +
                    "wajar mendapat skor lebih rendah.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onOpenReport,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Laporan lengkap", maxLines = 1) }
                OutlinedButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Refresh", maxLines = 1) }
            }
        }
    }
}

@Composable
private fun IpRiskField(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            label,
            modifier = Modifier.weight(0.42f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            modifier = Modifier.weight(0.58f),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Laporan lengkap IPRisk di WebView dialog, terkunci ke host iprisk.top. */
@Composable
internal fun IpRiskReportDialog(url: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            Modifier.fillMaxWidth().padding(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Laporan IPRisk", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Dibuka di dalam KharuiMuse berdasarkan IP hasil tes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Tutup") }
                }
                Box(Modifier.fillMaxWidth().height(560.dp)) {
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val target = request?.url ?: return true
                                        return !(target.scheme == "https" && target.host == "iprisk.top")
                                    }
                                }
                                loadUrl(url)
                            }
                        },
                        update = { webView ->
                            if (webView.url != url) webView.loadUrl(url)
                        },
                        onRelease = { webView ->
                            webView.stopLoading()
                            webView.destroy()
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}
