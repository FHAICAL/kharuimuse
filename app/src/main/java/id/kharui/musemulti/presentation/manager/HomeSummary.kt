package id.kharui.musemulti.presentation.manager

import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.session.AccountSessionStatus

/** Peringatan jalur internet yang ditampilkan di Beranda. */
enum class HomeWarning {
    /** VPN terhubung; tidak ada peringatan. */
    NONE,

    /** VPN mati; semua akun memakai IP asli perangkat. */
    DIRECT_IP_ASLI,

    /** VPN sedang menyambung; trafik ditahan (fail-closed). */
    CONNECTING_BLOCKED,

    /** VPN gagal padahal diinginkan; trafik ditahan (fail-closed). */
    FAILED_BLOCKED,
}

/**
 * Ringkasan Beranda yang sudah dihitung dari state yang ada. Menghitung
 * ringkasan ini TIDAK memicu request jaringan apa pun: IP publik hanya
 * ditampilkan bila sudah diketahui dari state rute terakhir.
 */
data class HomeSummary(
    val accountCount: Int,
    val signedInCount: Int,
    val sleepingCount: Int,
    /** Akun dengan aktivitas terakhir paling baru, `null` bila belum ada. */
    val lastActiveAccount: Account?,
    val routeStatus: RouteStatus,
    val routeMessage: String,
    /** Nama profil aktif/terpilih, `null` bila belum ada profil. */
    val profileName: String?,
    /** Negara profil, hanya bila profil terpilih adalah profil rute ini. */
    val profileCountry: String?,
    /** IP publik terakhir yang teramati, `null` bila belum diketahui. */
    val publicIp: String?,
    val warning: HomeWarning,
)

fun summarizeHome(
    accounts: List<Account>,
    routeState: RouteState,
    selectedProfile: VpnProfileMeta?,
): HomeSummary {
    val profileMatchesRoute = selectedProfile != null &&
        (routeState.profileId == null || routeState.profileId == selectedProfile.id)
    return HomeSummary(
        accountCount = accounts.size,
        signedInCount = accounts.count {
            it.sessionStatus == AccountSessionStatus.SIGNED_IN
        },
        sleepingCount = accounts.count { it.sleeping },
        lastActiveAccount = accounts
            .filter { it.lastActiveAt > 0L }
            .maxByOrNull { it.lastActiveAt },
        routeStatus = routeState.status,
        routeMessage = routeState.message,
        profileName = routeState.profileName ?: selectedProfile?.name,
        profileCountry = if (profileMatchesRoute) selectedProfile?.country else null,
        publicIp = routeState.ipNow,
        warning = when (routeState.status) {
            RouteStatus.DIRECT -> HomeWarning.DIRECT_IP_ASLI
            RouteStatus.CONNECTING -> HomeWarning.CONNECTING_BLOCKED
            RouteStatus.FAILED -> HomeWarning.FAILED_BLOCKED
            RouteStatus.CONNECTED -> HomeWarning.NONE
        },
    )
}

/** Label status rute yang konsisten di Beranda dan Internet. */
fun routeStatusLabel(status: RouteStatus): String = when (status) {
    RouteStatus.DIRECT -> "Langsung — IP asli"
    RouteStatus.CONNECTING -> "Menyambung — trafik diblokir"
    RouteStatus.CONNECTED -> "Terhubung via VPN"
    RouteStatus.FAILED -> "Gagal — trafik diblokir"
}
