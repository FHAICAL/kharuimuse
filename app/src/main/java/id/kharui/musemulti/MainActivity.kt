package id.kharui.musemulti

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import id.kharui.musemulti.presentation.manager.ManagerViewModel
import id.kharui.musemulti.presentation.navigation.KharuiNavHost
import id.kharui.musemulti.presentation.theme.KharuiMuseTheme

/**
 * Layar utama (manager akun) — proses default aplikasi.
 *
 * INVARIAN PENTING (dipertahankan dari versi Java): activity ini TIDAK PERNAH
 * membuat WebView. Membuat WebView di proses default akan mengklaim data
 * directory WebView default dan merusak skema isolasi per-slot; semua WebView
 * hanya hidup di activity sesi pada proses :slotN masing-masing.
 */
class MainActivity : ComponentActivity() {

    private val app: KharuiMuseApp get() = application as KharuiMuseApp

    private val managerViewModel: ManagerViewModel by viewModels {
        ManagerViewModel.factory(app.container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KharuiMuseTheme {
                KharuiNavHost(
                    context = this@MainActivity,
                    managerViewModel = managerViewModel,
                )
            }
        }
    }
}
