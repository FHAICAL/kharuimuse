package id.kharui.musemulti.presentation.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import id.kharui.musemulti.presentation.manager.ManagerScreen
import id.kharui.musemulti.di.AppContainer
import id.kharui.musemulti.presentation.manager.ManagerViewModel
import id.kharui.musemulti.presentation.session.SessionLauncher

/**
 * NavHost aplikasi — sengaja hanya berisi SATU destinasi: Manager.
 *
 * Keputusan arsitektur: layar sesi akun TIDAK bisa menjadi destinasi
 * NavController karena setiap sesi wajib berjalan di Activity pada proses
 * Android-nya sendiri (:slot1..:slot50) demi isolasi data directory WebView.
 * Navigasi lintas-proses di Android selalu berupa peluncuran Intent Activity,
 * jadi membuka sesi adalah sebuah *effect* dari layar Manager (lewat
 * [SessionLauncher]), bukan transisi NavController. NavHost tetap dipakai agar
 * layar manager terstruktur sebagai destinasi dan siap ditambah destinasi
 * dalam-proses (mis. Pengaturan) di masa depan.
 */
@Composable
fun KharuiNavHost(
    context: Context,
    managerViewModel: ManagerViewModel,
    container: AppContainer,
) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.MANAGER) {
        composable(Routes.MANAGER) {
            ManagerScreen(
                viewModel = managerViewModel,
                container = container,
                onOpenAccount = { slot ->
                    context.startActivity(SessionLauncher.intent(context, slot))
                },
            )
        }
    }
}

object Routes {
    const val MANAGER = "manager"
}
