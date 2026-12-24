package id.kharui.musemulti.domain.model

/**
 * Model rute jaringan (VPN per-aplikasi) KharuiMuse.
 *
 * Modul murni: tanpa dependensi Android, tanpa I/O, tanpa logging. Semua
 * transisi status rute melewati [RouteStateMachine] supaya aturan
 * anti-bocor-IP (fail-closed) konsisten di satu tempat.
 */

/** Status rute saat ini. */
enum class RouteStatus {
    /** VPN mati; trafik memakai IP asli perangkat. */
    DIRECT,

    /** Tunnel sedang dibangun; trafik harus ditahan (lihat [RouteState.blocked]). */
    CONNECTING,

    /** Tunnel aktif; trafik keluar lewat IP server VPN. */
    CONNECTED,

    /**
     * Tunnel gagal dibangun / terputus padahal pengguna masih menginginkan
     * VPN. Trafik tetap ditahan supaya IP asli tidak bocor diam-diam.
     */
    FAILED,
}

/**
 * Keadaan rute yang ditampilkan UI dan dipakai penjaga WebView.
 *
 * @property status status rute saat ini.
 * @property profileId id profil VPN yang sedang dipakai/dituju, `null` saat DIRECT.
 * @property profileName nama tampilan profil tersebut, `null` saat DIRECT.
 * @property ipBefore IP publik sebelum VPN dinyalakan (pembanding), bila diketahui.
 * @property ipNow IP publik terakhir yang teramati, bila diketahui.
 * @property message pesan siap tampil untuk pengguna.
 * @property generation nomor generasi rute; naik setiap [RouteEvent.ConnectStart]
 *   dan [RouteEvent.GoDirect]. Hasil async (probe IP, callback tunnel) dari
 *   generasi lama harus dibuang — periksa dengan [RouteStateMachine.isCurrent].
 * @property desiredOn keinginan pengguna: `true` untuk semua status selain
 *   [RouteStatus.DIRECT]. Inilah yang membuat kegagalan bersifat fail-closed:
 *   selama pengguna masih menginginkan VPN, status FAILED tidak diam-diam
 *   jatuh ke IP asli.
 * @property updatedAt epoch millis transisi terakhir.
 */
data class RouteState(
    val status: RouteStatus = RouteStatus.DIRECT,
    val profileId: String? = null,
    val profileName: String? = null,
    val ipBefore: String? = null,
    val ipNow: String? = null,
    val message: String = "VPN mati — memakai IP asli.",
    val generation: Long = 0,
    val desiredOn: Boolean = false,
    val updatedAt: Long = 0,
) {
    /**
     * `true` bila trafik (WebView) harus ditahan: tunnel sedang dibangun atau
     * gagal padahal VPN diinginkan. DIRECT dan CONNECTED tidak menahan trafik.
     */
    val blocked: Boolean
        get() = status == RouteStatus.CONNECTING || status == RouteStatus.FAILED
}

/** Peristiwa yang dapat mengubah [RouteState] lewat [RouteStateMachine.transition]. */
sealed interface RouteEvent {

    /**
     * Pengguna menyalakan VPN (atau berganti profil). Menaikkan generation
     * sehingga hasil async dari upaya sebelumnya menjadi basi.
     *
     * @property ipBefore IP publik sebelum tunnel dibangun, bila probe berhasil.
     */
    data class ConnectStart(
        val profileId: String?,
        val profileName: String?,
        val ipBefore: String?,
    ) : RouteEvent

    /** Tunnel terbukti aktif; [ipNow] adalah IP keluar yang teramati sesudahnya. */
    data class ConnectOk(val ipNow: String?) : RouteEvent

    /** Tunnel gagal dibangun / terputus; [message] siap ditampilkan ke pengguna. */
    data class ConnectFail(val message: String) : RouteEvent

    /**
     * Pengguna mematikan VPN dan kembali ke IP asli. Menaikkan generation
     * sehingga callback tunnel/probe yang terlambat tidak dapat menghidupkan
     * kembali status CONNECTED.
     *
     * @property ipNow IP publik sesudah kembali direct, bila probe berhasil.
     */
    data class GoDirect(val ipNow: String?) : RouteEvent

    /** Pembaruan IP teramati saja, tanpa mengubah status/desiredOn/generation. */
    data class IpRefresh(val ipNow: String?) : RouteEvent
}

/**
 * Mesin status rute murni. Tidak menyimpan keadaan sendiri; setiap transisi
 * mengembalikan [RouteState] baru.
 *
 * Aturan yang dijaga:
 * - [RouteEvent.ConnectStart] dan [RouteEvent.GoDirect] menaikkan generation.
 * - `desiredOn` bernilai `true` untuk semua status selain DIRECT.
 * - [RouteEvent.ConnectFail] mempertahankan profil dan `desiredOn`, sehingga
 *   [RouteState.blocked] tetap `true` (fail-closed, IP asli tidak bocor).
 */
object RouteStateMachine {

    fun transition(
        state: RouteState,
        event: RouteEvent,
        now: Long = System.currentTimeMillis(),
    ): RouteState = when (event) {
        is RouteEvent.ConnectStart -> RouteState(
            status = RouteStatus.CONNECTING,
            profileId = event.profileId,
            profileName = event.profileName,
            ipBefore = event.ipBefore,
            // IP keluar belum diketahui sampai tunnel terbukti aktif.
            ipNow = null,
            message = event.profileName?.takeIf { it.isNotBlank() }
                ?.let { "Menghubungkan VPN $it…" } ?: "Menghubungkan VPN…",
            generation = state.generation + 1,
            desiredOn = true,
            updatedAt = now,
        )

        is RouteEvent.ConnectOk -> state.copy(
            status = RouteStatus.CONNECTED,
            ipNow = event.ipNow,
            message = state.profileName?.let { "VPN aktif — $it." } ?: "VPN aktif.",
            desiredOn = true,
            updatedAt = now,
        )

        is RouteEvent.ConnectFail -> state.copy(
            status = RouteStatus.FAILED,
            // Jangan tampilkan IP lama seolah-olah IP keluar VPN.
            ipNow = null,
            message = event.message.ifBlank { "VPN gagal terhubung." },
            desiredOn = true,
            updatedAt = now,
        )

        is RouteEvent.GoDirect -> RouteState(
            status = RouteStatus.DIRECT,
            profileId = null,
            profileName = null,
            ipBefore = null,
            ipNow = event.ipNow,
            message = "VPN mati — memakai IP asli.",
            generation = state.generation + 1,
            desiredOn = false,
            updatedAt = now,
        )

        is RouteEvent.IpRefresh -> state.copy(
            ipNow = event.ipNow,
            updatedAt = now,
        )
    }

    /**
     * `true` bila [generation] (yang ditangkap saat operasi async dimulai)
     * masih generasi [state] saat ini. Hasil async yang tidak current wajib
     * dibuang, bukan diterapkan.
     */
    fun isCurrent(state: RouteState, generation: Long): Boolean =
        state.generation == generation
}

/**
 * Metadata profil VPN yang aman disimpan/ditampilkan.
 *
 * SENGAJA tidak memuat isi konfigurasi WireGuard: private key dan preshared
 * key tidak pernah masuk model ini. [endpoint] hanya `host:port` server.
 *
 * @property country negara server (kode atau nama, sesuai sumber profil).
 * @property timeZone zona waktu yang disarankan untuk profil ini, mis. `Asia/Singapore`.
 * @property language bahasa yang disarankan, mis. `en-SG`.
 * @property createdAt epoch millis profil dibuat/diimpor.
 * @property lastUsedAt epoch millis terakhir dipakai, 0 bila belum pernah.
 */
/** Asal profil VPN: diimpor manual oleh pengguna atau disinkronkan dari Google Drive. */
enum class VpnProfileSource {
    MANUAL,
    DRIVE,
}

data class VpnProfileMeta(
    val id: String,
    val name: String,
    val country: String,
    val timeZone: String,
    val language: String,
    val endpoint: String,
    val createdAt: Long,
    val lastUsedAt: Long = 0,
    /** [VpnProfileSource.DRIVE] hanya untuk profil hasil sinkronisasi Drive. */
    val source: VpnProfileSource = VpnProfileSource.MANUAL,
    /** ID file .conf di Google Drive (hanya profil DRIVE); bukan secret. */
    val driveFileId: String? = null,
    /** modifiedTime RFC3339 file Drive saat terakhir disinkronkan. */
    val driveModifiedTime: String? = null,
    /** md5Checksum file Drive saat terakhir disinkronkan, bila tersedia. */
    val driveMd5Checksum: String? = null,
    /**
     * Binding akun+folder Drive pemilik profil ini ("email|folderId").
     * Rekonsiliasi hanya menyentuh profil DRIVE dari binding aktif, jadi
     * mengganti akun/folder tidak mencampur atau menghapus profil lain.
     */
    val driveBindingId: String? = null,
)
