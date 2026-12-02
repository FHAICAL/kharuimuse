package id.kharui.musemulti.domain.usecase

import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.domain.repository.AccountRepository

/**
 * Menambah akun baru.
 *
 * Alias kosong BUKAN error di sini: sesuai perilaku versi lama, alias kosong
 * diganti nama default "Akun N" setelah slot ditentukan oleh repository.
 * Validasi "penuh" dan race slot ganda ditutup di repository (sumber kebenaran
 * tunggal), use case ini hanya meneruskan hasil.
 */
class AddAccountUseCase(private val repository: AccountRepository) {
    suspend operator fun invoke(alias: String): Result<Account> =
        repository.addAccount(alias.trim())

    companion object {
        const val FULL_MESSAGE = "Sudah penuh: maksimal ${SlotConstraints.MAX_ACCOUNTS} akun."
    }
}
