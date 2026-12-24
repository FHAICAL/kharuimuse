package id.kharui.musemulti.presentation.navigation

/**
 * Peta navigasi KharuiMuse (murni, tanpa dependensi Android/Compose agar
 * bisa diuji di JVM biasa).
 *
 * Lima destinasi utama tampil di Bottom Navigation. [Routes.PRIVACY] adalah
 * subhalaman dari Pengaturan: ia tidak punya tab sendiri, jadi tab
 * Pengaturan tetap terpilih saat subhalaman itu terbuka dan tombol back
 * mengembalikan pengguna ke halaman sebelumnya.
 */
object Routes {
    const val HOME = "beranda"
    const val ACCOUNTS = "akun"
    const val INTERNET = "internet"
    const val DOWNLOADS = "unduhan"
    const val SETTINGS = "pengaturan"

    /** Subhalaman Privasi (di bawah Pengaturan). */
    const val PRIVACY = "pengaturan/privasi"

    /** Destinasi awal NavHost. */
    const val START = HOME
}

/** Destinasi Bottom Navigation, urut sesuai tampilannya di layar. */
enum class BottomDestination(
    val route: String,
    val label: String,
) {
    HOME(Routes.HOME, "Beranda"),
    ACCOUNTS(Routes.ACCOUNTS, "Akun"),
    INTERNET(Routes.INTERNET, "Internet"),
    DOWNLOADS(Routes.DOWNLOADS, "Unduhan"),
    SETTINGS(Routes.SETTINGS, "Pengaturan"),
}

/**
 * Tab Bottom Navigation yang harus tampak terpilih untuk [route] saat ini.
 * Subhalaman Privasi memetakan ke tab Pengaturan; route tak dikenal
 * (termasuk `null` saat NavController belum siap) mengembalikan `null`
 * agar tidak ada tab yang salah terpilih.
 */
fun bottomDestinationForRoute(route: String?): BottomDestination? = when (route) {
    Routes.PRIVACY -> BottomDestination.SETTINGS
    else -> BottomDestination.values().firstOrNull { it.route == route }
}

/** Judul TopAppBar untuk [route] saat ini. */
fun titleForRoute(route: String?): String = when (route) {
    Routes.PRIVACY -> "Privasi halaman"
    else -> bottomDestinationForRoute(route)?.label ?: "KharuiMuse"
}

/** `true` bila [route] adalah subhalaman yang menampilkan tombol back. */
fun isSubRoute(route: String?): Boolean = route == Routes.PRIVACY
