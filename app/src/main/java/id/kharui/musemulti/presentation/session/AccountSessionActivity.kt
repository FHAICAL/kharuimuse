package id.kharui.musemulti.presentation.session

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.app.AlertDialog
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import id.kharui.musemulti.KharuiMuseApp
import id.kharui.musemulti.presentation.session.download.BlobDownloadBridge
import id.kharui.musemulti.presentation.session.download.SessionDownloads
import id.kharui.musemulti.presentation.theme.KharuiMuseTheme

/**
 * Satu sesi akun Muse. Kelas abstrak ini diwarisi 10 activity slot konkret;
 * setiap slot berjalan di proses Android-nya sendiri (:slotN, lihat manifest)
 * dengan data directory WebView "slotN" — itulah isolasi antar-akun.
 *
 * Urutan onCreate yang TIDAK boleh diubah:
 * 1) Pasang suffix data directory (sekali per proses, lihat
 *    [WebViewDataDirectory]) — sebelum WebView apa pun dibuat.
 * 2) Bila ada flag wipe untuk slot ini, bersihkan cookie/storage dulu.
 * 3) Baru buat UI Compose + WebView.
 */
abstract class AccountSessionActivity : ComponentActivity() {

    /** Nomor slot 1..10, ditentukan subclass. */
    protected abstract val slot: Int

    private var webView: WebView? = null
    private lateinit var blobBridge: BlobDownloadBridge

    /** Pesan konsol JS terakhir (untuk dialog Diagnostik). */
    private val consoleLog = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 1) Suffix data directory: statement pertama, sebelum super & WebView.
        WebViewDataDirectory.applyOnce(slot)

        super.onCreate(savedInstanceState)

        val app = application as KharuiMuseApp
        val dataSource = app.container.registryDataSource
        val alias = dataSource.aliasFor(slot)

        blobBridge = BlobDownloadBridge(this) { message ->
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }

        // 2) Semantik wipe-once: flag dari penghapusan akun di manager.
        val wipe = dataSource.hasWipeFlag(slot)
        if (wipe) {
            clearSessionData()
        }

        // Back: WebView mundur dulu, baru keluar sesi.
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val view = webView
                    if (view != null && view.canGoBack()) {
                        view.goBack()
                    } else {
                        finish()
                    }
                }
            },
        )

        // 3) UI.
        setContent {
            KharuiMuseTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    SessionContent(
                        alias = alias,
                        onSwitchAccount = { finish() },
                        onReload = { webView?.reload() },
                        onHome = { webView?.loadUrl(HOME_URL) },
                        onOpenInBrowser = {
                            val url = webView?.url ?: HOME_URL
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        },
                        onDiagnostics = { showDiagnostics() },
                        onClearSession = {
                            clearSessionData()
                            webView?.apply {
                                clearCache(true)
                                clearHistory()
                                clearFormData()
                                loadUrl(HOME_URL)
                            }
                            Toast.makeText(
                                this@AccountSessionActivity,
                                "Data sesi dihapus. Memuat ulang\u2026",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        webViewFactory = { createWebView(wipe) },
                    )
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(wipe: Boolean): WebView {
        val view = WebView(this)
        webView = view

        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportZoom(false)
            builtInZoomControls = false
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Situs Meta menolak/mendegradasi WebView yang terdeteksi. Resep
            // yang sama dengan aplikasi pembungkus Muse yang terbukti jalan:
            // buang penanda "; wv" DAN token "Version/x.y" dari UA bawaan,
            // sehingga UA identik pola Chrome Android biasa.
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(Regex("""Version/\d+(\.\d+)*\s+"""), "")
        }

        // Cookie pihak ketiga MATI secara bawaan di WebView (berbeda dari
        // Chrome). Alur login/app Muse membutuhkannya; tanpa ini halaman
        // berhenti di shell kosong walau jaringan sibuk mengunduh aset.
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, true)

        view.webViewClient = object : WebViewClient() {
            // Varian String ini deprecated sejak API 30, tetapi tetap varian
            // yang dipanggil WebView untuk navigasi biasa; perilakunya sama.
            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
                if (url == null) return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    // Muse / Meta / domain login (dan http[s] lain) tetap di
                    // dalam WebView slot ini agar sesi tidak bocor ke browser.
                    return false
                }
                if (url.startsWith("intent://")) {
                    runCatching {
                        startActivity(Intent.parseUri(url, Intent.URI_INTENT_SCHEME))
                    }
                    return true
                }
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
                return true
            }

            // Diagnostik: kegagalan muat frame utama JANGAN diam saja (itu
            // yang membuat v1.0 tampil blank tanpa penjelasan). Tampilkan
            // pesan error jaringannya ke pengguna lewat Toast.
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    Toast.makeText(
                        this@AccountSessionActivity,
                        "Gagal memuat: ${error?.description ?: "kesalahan jaringan"}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            // Tangkap pesan konsol JS: bila bundle aplikasi Muse melempar
            // error saat start, di sinilah buktinya terlihat (menu Diagnostik).
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage != null) {
                    val line = "[${consoleMessage.messageLevel()}] ${consoleMessage.message()}"
                    synchronized(consoleLog) {
                        consoleLog.addLast(line)
                        while (consoleLog.size > 30) consoleLog.removeFirst()
                    }
                }
                return true
            }
        }

        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            when {
                url == null -> Unit
                url.startsWith("blob:") || url.startsWith("data:") -> {
                    // Di API < 29 unduhan blob butuh izin tulis lama; minta dulu
                    // agar pesan gagalnya tidak membingungkan.
                    if (Build.VERSION.SDK_INT < 29 &&
                        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        requestPermissions(
                            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                            REQUEST_STORAGE,
                        )
                    }
                    view.evaluateJavascript(
                        SessionDownloads.buildBlobFetchJs(url, mimeType),
                        null,
                    )
                }
                url.startsWith("http://") || url.startsWith("https://") -> {
                    val name = SessionDownloads.enqueue(
                        this, url, userAgent, contentDisposition, mimeType,
                    )
                    Toast.makeText(
                        this,
                        if (name != null) "Mengunduh $name \u2026" else "Gagal memulai unduhan.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                else -> Toast.makeText(this, "Unduhan tidak didukung untuk URL ini.", Toast.LENGTH_SHORT).show()
            }
        }
        view.addJavascriptInterface(blobBridge, BRIDGE_NAME)

        if (wipe) {
            // WebView yang baru dibuat pun dibersihkan cache-nya, lalu flag
            // dihapus: wipe hanya terjadi SATU kali.
            view.clearCache(true)
            view.clearHistory()
            view.clearFormData()
            (application as KharuiMuseApp).container.registryDataSource.clearWipeFlag(slot)
        }

        view.loadUrl(HOME_URL)
        return view
    }

    /**
     * Dialog diagnostik: URL + judul halaman + ukuran isi dokumen + pesan
     * konsol JS terakhir. Membedakan tiga kegagalan yang tampilannya sama-sama
     * "blank": halaman tidak ter-render (body kosong), JS error saat aplikasi
     * start (konsol), atau konten ada tapi lapisan gambar WebView bermasalah.
     */
    private fun showDiagnostics() {
        val view = webView ?: return
        view.evaluateJavascript(
            "(document.title || '') + '|' + (document.body ? document.body.innerHTML.length : -1) + '|' + (document.readyState || '')",
        ) { result ->
            val consoleText = synchronized(consoleLog) {
                if (consoleLog.isEmpty()) "(konsol kosong)" else consoleLog.joinToString("\n")
            }
            val message = "URL: ${view.url}\n" +
                "Judul & isi: $result\n\n" +
                "Konsol JS terakhir:\n$consoleText"
            AlertDialog.Builder(this)
                .setTitle("Diagnostik sesi slot $slot")
                .setMessage(message)
                .setPositiveButton("Tutup", null)
                // Pembeda cepat untuk laporan blank berikutnya: bila halaman
                // uji ini tampil, WebView sehat dan masalahnya khusus muse.ai;
                // bila ikut blank, masalahnya di lapisan gambar WebView kita.
                .setNeutralButton("Muat Halaman Uji") { _, _ ->
                    view.loadUrl(TEST_URL)
                }
                .show()
        }
    }

    private fun clearSessionData() {
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies(null)
        cookies.flush()
        WebStorage.getInstance().deleteAllData()
    }

    override fun onPause() {
        super.onPause()
        webView?.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        const val HOME_URL = "https://muse.ai"
        private const val TEST_URL = "https://example.com"
        private const val BRIDGE_NAME = "KharuiDL"
        private const val REQUEST_STORAGE = 7
    }
}

/** Bar atas Material 3 yang ramping + WebView memenuhi sisa layar. */
@OptIn(ExperimentalMaterial3Api::class)
@androidx.compose.runtime.Composable
private fun SessionContent(
    alias: String,
    onSwitchAccount: () -> Unit,
    onReload: () -> Unit,
    onHome: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onDiagnostics: () -> Unit,
    onClearSession: () -> Unit,
    webViewFactory: () -> WebView,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = alias,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
            },
            actions = {
                TextButton(onClick = onSwitchAccount) { Text("Ganti Akun") }
                IconButton(onClick = onReload) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Muat ulang")
                }
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu sesi")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Beranda") },
                        onClick = {
                            menuExpanded = false
                            onHome()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Buka di Browser") },
                        onClick = {
                            menuExpanded = false
                            onOpenInBrowser()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Diagnostik") },
                        onClick = {
                            menuExpanded = false
                            onDiagnostics()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus Data Sesi") },
                        onClick = {
                            menuExpanded = false
                            onClearSession()
                        },
                    )
                }
            },
        )
        AndroidView(
            factory = { webViewFactory() },
            // HANYA weight(1f): kombinasi fillMaxSize()+weight pada AndroidView
            // bisa membuat WebView terukur setinggi 0 di Compose — halamannya
            // selesai dimuat (DOM lengkap) tapi area gambarnya nol, sehingga
            // yang terlihat hanya latar gelap aplikasi. Itulah bug "blank"
            // v1.0–v1.2 (bukti: Diagnostik menunjukkan body 94rb karakter,
            // readyState complete, tanpa error JS fatal).
            modifier = Modifier.weight(1f),
        )
    }
}
