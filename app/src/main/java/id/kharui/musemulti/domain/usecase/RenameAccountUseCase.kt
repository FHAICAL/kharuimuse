package id.kharui.musemulti.domain.usecase

import id.kharui.musemulti.domain.repository.AccountRepository

/** Mengganti nama akun. Alias kosong ditolak dengan pesan yang bisa ditampilkan di form. */
class RenameAccountUseCase(private val repository: AccountRepository) {
    suspend operator fun invoke(slot: Int, alias: String): Result<Unit> {
        val trimmed = alias.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException(EMPTY_NAME_MESSAGE))
        }
        return repository.renameAccount(slot, trimmed)
    }

    companion object {
        const val EMPTY_NAME_MESSAGE = "Nama tidak boleh kosong"
    }
}
