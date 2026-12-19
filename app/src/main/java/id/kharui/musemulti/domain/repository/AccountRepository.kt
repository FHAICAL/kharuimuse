package id.kharui.musemulti.domain.repository

import id.kharui.musemulti.domain.model.Account
import kotlinx.coroutines.flow.Flow

interface AccountRepository {
    val accounts: Flow<List<Account>>
    val loadError: Flow<String?>
    suspend fun refresh()
    suspend fun addAccount(alias: String): Result<Account>
    suspend fun renameAccount(slot: Int, alias: String): Result<Unit>
    suspend fun deleteAccount(slot: Int)
    suspend fun moveAccount(slot: Int, direction: Int)
    suspend fun setSleeping(slot: Int, sleeping: Boolean)
    fun aliasFor(slot: Int): String
}
