package id.kharui.musemulti.presentation.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import id.kharui.musemulti.di.AppContainer
import id.kharui.musemulti.presentation.manager.ManagerRoot
import id.kharui.musemulti.presentation.manager.ManagerViewModel
import id.kharui.musemulti.presentation.session.SessionLauncher

/**
 * Pintu masuk navigasi aplikasi.
 *
 * Struktur dalam-proses (Bottom Navigation Beranda/Akun/Internet/Unduhan/
 * Pengaturan + subhalaman Privasi) hidup di [ManagerRoot], yang memegang
 * NavController, Scaffold, dan semua state/dialog bersama di luar NavHost.
 *
 * Layar sesi akun tetap BUKAN destinasi NavController: setiap sesi wajib
 * berjalan di Activity pada proses Android-nya sendiri (:slot1..:slot50)
 * demi isolasi data directory WebView. Membuka sesi adalah effect
 * peluncuran Intent lewat [SessionLauncher].
 */
@Composable
fun KharuiNavHost(
    context: Context,
    managerViewModel: ManagerViewModel,
    container: AppContainer,
) {
    ManagerRoot(
        viewModel = managerViewModel,
        container = container,
        onOpenAccount = { slot ->
            context.startActivity(SessionLauncher.intent(context, slot))
        },
    )
}
