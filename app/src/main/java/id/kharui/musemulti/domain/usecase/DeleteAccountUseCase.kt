package id.kharui.musemulti.domain.usecase

import id.kharui.musemulti.domain.repository.AccountRepository

/**
 * Menghapus akun: entri registry dibuang dan data sesi slot ditandai untuk
 * di-wipe pada peluncuran sesi berikutnya (semantik wipe-once versi lama).
 */
class DeleteAccountUseCase(private val repository: AccountRepository) {
    suspend operator fun invoke(slot: Int) = repository.deleteAccount(slot)
}
