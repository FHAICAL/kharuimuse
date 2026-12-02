package id.kharui.musemulti.domain.usecase

import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.repository.AccountRepository
import kotlinx.coroutines.flow.Flow

/** Mengamati daftar akun (sudah terurut per slot). */
class GetAccountsUseCase(private val repository: AccountRepository) {
    operator fun invoke(): Flow<List<Account>> = repository.accounts
}
