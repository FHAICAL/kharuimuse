package id.kharui.musemulti.presentation.session

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import id.kharui.musemulti.KharuiMuseApp
import id.kharui.musemulti.presentation.session.download.BlobDownloadBridge
import id.kharui.musemulti.presentation.session.download.SessionDownloads

/**
 * Satu sesi akun Muse. Kelas abstrak ini diwarisi 10 activity slot konkret;
 * setiap slot berjalan di proses Android-nya sendiri (:slotN, lihat manifest)
 * dengan data directory WebView "slotN" — itulah isolasi antar-akun.
 *
 * MENGAPA tampilan native (bukan Compose): v1.0–v1.3 menanam WebView lewat
 * AndroidView Compose. Bukti perangkat (Diagnostik v1.2/v1.3): dokumen
 * muse.ai selesai dimuat penuh (isi 94rb karakter, readyState complete,
 * tanpa error JS fatal) dan halaman uji statis tampil normal, tetapi
 * muse.ai hanya menggambar kosong/acak sesekali. Semua pembungkus Muse
 * yang terbukti jalan (termasuk versi Java aplikasi ini dan MusK) menanam
 * WebView di layout View klasik. Sejak v1.4 layar sesi memakai layout
 * native; Compose tetap dipakai di layar manager (proses utama).
 *
 * Urutan onCreate yang TIDAK boleh diubah:
 * 1) Pasang suffix data directory (sekali per proses, lihat
 *    [WebViewDataDirectory]) — sebelum WebView apa pun dibuat.
 * 2) Bila ada flag wipe untuk slot ini, bersihkan cookie/storage dulu.
 * 3) Bangun layout, lalu buat WebView dan muat HOME_URL.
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

        // 3) Layout native: bar atas ramping + WebView memenuhi sisa layar.
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(Color.rgb(23, 23, 31))
        }
        root.addView(buildTopBar(alias))
        val view = createWebView(wipe)
        view.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        )
        root.addView(view)
        // Android 15 menggambar edge-to-edge secara bawaan: tanpa ini bar
        // atas tertutup status bar sistem (judul & "Ganti Akun" bertumpuk
        // dengan jam/ikon sinyal — terlihat pada uji v1.4). Geser seluruh
        // isi ke bawah status bar dan ke atas navigation bar.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)
    }

    /** Bar atas: nama akun (kiri), Ganti Akun, muat ulang, menu ⋮ (kanan). */
    private fun buildTopBar(alias: String): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(16), dp(10), dp(8), dp(10))
            setBackgroundColor(Color.rgb(23, 23, 31))
        }
        val title = TextView(this).apply {
            text = alias
            setTextColor(Color.WHITE)
            textSize = 17f
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        bar.addView(title)
        // Ganti Akun sebagai ikon saja (permintaan user 2026-12-02): simbol
        // tukar ⇄, dengan deskripsi konten tetap "Ganti Akun".
        bar.addView(barButton("⇄") { finish() }.apply {
            textSize = 20f
            contentDescription = "Ganti Akun"
        })
        bar.addView(barButton("↻") { webView?.reload() })
        val menuButton = barButton("⋮") { }
        menuButton.setOnClickListener { showSessionMenu(menuButton) }
        bar.addView(menuButton)
        return bar
    }

    private fun barButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.rgb(199, 191, 255))
            textSize = 15f
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onClick() }
        }
    }

    private fun showSessionMenu(anchor: TextView) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, MENU_HOME, 0, "Beranda")
        menu.menu.add(0, MENU_BROWSER, 1, "Buka di Browser")
        menu.menu.add(0, MENU_DIAGNOSTICS, 2, "Diagnostik")
        menu.menu.add(0, MENU_CLEAR, 3, "Hapus Data Sesi")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_HOME -> webView?.loadUrl(HOME_URL)
                MENU_BROWSER -> {
                    val url = webView?.url ?: HOME_URL
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
                MENU_DIAGNOSTICS -> showDiagnostics()
                MENU_CLEAR -> {
                    clearSessionData()
                    webView?.apply {
                        clearCache(true)
                        clearHistory()
                        clearFormData()
                        loadUrl(HOME_URL)
                    }
                    Toast.makeText(this, "Data sesi dihapus. Memuat ulang…", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        menu.show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
            // Setelan persis resep pembungkus Muse yang terbukti jalan:
            // tanpa jendela ganda, tanpa viewport lebar / mode overview
            // (keduanya sempat ditambahkan di v1.1 dan membuat tata letak
            // muse.ai sesekali tampil acak), konten campuran kompatibel.
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Buang dua penanda WebView dari UA bawaan ("; wv" dan token
            // "Version/x.y") agar muse.ai melayani halaman seperti Chrome.
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(Regex("""Version/\d+(\.\d+)*\s+"""), "")
        }

        // Cookie pihak ketiga MATI secara bawaan di WebView (berbeda dari
        // Chrome). Alur login/app Muse membutuhkannya.
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, true)

        view.webViewClient = object : WebViewClient() {
            // Pasang hook unduhan sedini mungkin di setiap dokumen: mencatat
            // Blob sejak createObjectURL dipanggil halaman (lihat HOOK_JS).
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                view?.evaluateJavascript(HOOK_JS, null)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Idempoten (berjaga bila onPageStarted terlewat); SPA Muse
                // jarang memicu ini lagi setelah muat awal.
                view?.evaluateJavascript(HOOK_JS, null)
            }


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

            // Diagnostik: kegagalan muat frame utama jangan diam saja —
            // tampilkan pesan error jaringannya lewat Toast.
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
            // Tangkap pesan konsol JS untuk dialog Diagnostik.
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
                        if (name != null) "Mengunduh $name …" else "Gagal memulai unduhan.",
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
     * konsol JS terakhir, plus tombol "Muat Halaman Uji" (example.com)
     * sebagai pembeda WebView-sehat vs khusus-muse.ai.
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
        /**
         * Hook JS unduhan (pola yang sama dengan pembungkus Muse yang
         * terbukti): halaman web mencabut (revoke) blob URL-nya segera
         * setelah klik unduh, sehingga fetch ulang dari DownloadListener
         * kalah balapan dan gagal "Failed to fetch" (terjadi di v1.5).
         * Hook ini menyimpan referensi Blob sejak createObjectURL, menahan
         * revoke untuk URL terdaftar (maks. 5 terakhir), dan mencatat nama
         * berkas asli dari atribut download tautan yang diklik.
         */
        private const val HOOK_JS = """
(function(){
  if (window.__khHooked) return;
  window.__khHooked = true;
  window.__khBlobs = window.__khBlobs || {};
  var origCreate = URL.createObjectURL.bind(URL);
  var origRevoke = URL.revokeObjectURL.bind(URL);
  URL.createObjectURL = function(obj) {
    var u = origCreate(obj);
    try {
      if (obj instanceof Blob) {
        window.__khBlobs[u] = obj;
        var keys = Object.keys(window.__khBlobs);
        while (keys.length > 5) {
          var k = keys.shift();
          try { origRevoke(k); } catch (e) {}
          delete window.__khBlobs[k];
        }
      }
    } catch (e) {}
    return u;
  };
  URL.revokeObjectURL = function(u) {
    if (window.__khBlobs && window.__khBlobs[u]) return;
    return origRevoke(u);
  };
  document.addEventListener('click', function(ev) {
    try {
      var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;
      if (!a) return;
      var dl = a.getAttribute('download');
      var href = a.href || '';
      if (dl !== null || href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) {
        window.__khLastDownload = { url: href, name: (dl || '').trim(), ts: Date.now() };
      }
    } catch (e) {}
  }, true);
})();
"""

        const val HOME_URL = "https://muse.ai"
        private const val TEST_URL = "https://example.com"
        private const val BRIDGE_NAME = "KharuiDL"
        private const val REQUEST_STORAGE = 7
        private const val MENU_HOME = 1
        private const val MENU_BROWSER = 2
        private const val MENU_DIAGNOSTICS = 3
        private const val MENU_CLEAR = 4
    }
}
