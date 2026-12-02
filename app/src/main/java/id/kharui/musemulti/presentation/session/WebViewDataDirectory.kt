package id.kharui.musemulti.presentation.session

import android.webkit.WebView

/**
 * Pemasang suffix data directory WebView — SEKALI per proses.
 *
 * MENGAPA harus sekali: Android melempar IllegalStateException
 * ("WebView has already been initialized in this process") bila
 * [WebView.setDataDirectorySuffix] dipanggil lagi setelah WebView pernah
 * dibuat di proses itu. Itulah crash v0.1: onCreate memanggilnya tanpa guard,
 * sehingga pembuatan activity kedua di proses slot yang masih di-cache
 * (ketuk cepat beruntun, buka lagi setelah "Ganti Akun", instance bertumpuk)
 * selalu crash. Perbaikannya dipertahankan dari v0.2:
 * 1) flag statis per proses — proses slot hanya melayani slot-nya sendiri,
 *    jadi melewatkan panggilan kedua selalu aman;
 * 2) try/catch IllegalStateException sebagai sabuk pengaman terakhir.
 */
object WebViewDataDirectory {

    @Volatile
    private var applied = false

    fun applyOnce(slot: Int) {
        if (applied) return
        applied = true
        try {
            WebView.setDataDirectorySuffix("slot$slot")
        } catch (ignored: IllegalStateException) {
            // WebView sudah terinisialisasi di proses ini dengan suffix slot
            // ini juga (satu proses = satu slot), jadi aman diabaikan.
        }
    }
}
