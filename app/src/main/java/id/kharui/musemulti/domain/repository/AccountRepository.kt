package id.kharui.musemulti.domain.repository

import id.kharui.musemulti.domain.model.Account
import kotlinx.coroutines.flow.Flow

/**
 * Kontrak penyimpanan akun untuk layer domain/presentation.
 * Implementasi berada di data layer (file JSON lokal).
 */
interface AccountRepository {

    /** Daftar akun terurut berdasarkan slot; terbit ulang setiap ada perubahan. */
    val accounts: Flow<List<Account>>

    /** Pesan error pemuatan registry terakhir (null = tidak ada error). */
    val loadError: Flow<String?>

    /** Muat ulang registry dari disk (dipakai tombol "Coba Lagi" pada state error). */
    suspend fun refresh()

    /**
     * Menambah akun pada slot kosong terendah.
     * Gagal bila sudah penuh (50 akun) — pengecekan ulang slot dilakukan di
     * dalam implementasi tepat sebelum menulis, untuk menutup race antar-tap.
     */
    suspend fun addAccount(alias: String): Result<Account>

    /** Mengganti alias akun pada [slot]. Gagal bila alias kosong. */
    suspend fun renameAccount(slot: Int, alias: String): Result<Unit>

    /**
     * Menghapus akun dari registry DAN menandai data sesi slot-nya untuk
     * dihapus (wipe flag) pada peluncuran sesi berikutnya.
     */
    suspend fun deleteAccount(slot: Int)

    /**
     * Alias untuk [slot] yang dibaca sinkron dari registry — dipakai layar
     * sesi (proses terpisah) untuk judul bar atas; fallback "Akun N".
     */
    fun aliasFor(slot: Int): String
}
