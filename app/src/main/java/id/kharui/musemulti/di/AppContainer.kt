package id.kharui.musemulti.di

import android.content.Context
import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.data.repository.AccountRepositoryImpl
import id.kharui.musemulti.domain.repository.AccountRepository
import id.kharui.musemulti.domain.usecase.AddAccountUseCase
import id.kharui.musemulti.domain.usecase.DeleteAccountUseCase
import id.kharui.musemulti.domain.usecase.GetAccountsUseCase
import id.kharui.musemulti.domain.usecase.RenameAccountUseCase

/**
 * Dependency injection manual.
 *
 * Aplikasi ini kecil dan dependency-nya sedikit, jadi Hilt/Koin hanya menambah
 * kompleksitas build tanpa manfaat nyata. Semua objek graf aplikasi dibuat di
 * satu tempat ini dan dimiliki oleh [id.kharui.musemulti.KharuiMuseApp].
 *
 * Catatan multi-proses: setiap proses slot membuat container-nya sendiri;
 * yang dipakai proses sesi hanyalah [registryDataSource] (baca alias + flag
 * wipe), sedangkan repository/use case hanya hidup di proses manager.
 */
class AppContainer(context: Context) {

    val registryDataSource: AccountsRegistryDataSource =
        AccountsRegistryDataSource(context.applicationContext)

    val accountRepository: AccountRepository =
        AccountRepositoryImpl(registryDataSource)

    val getAccounts: GetAccountsUseCase = GetAccountsUseCase(accountRepository)
    val addAccount: AddAccountUseCase = AddAccountUseCase(accountRepository)
    val renameAccount: RenameAccountUseCase = RenameAccountUseCase(accountRepository)
    val deleteAccount: DeleteAccountUseCase = DeleteAccountUseCase(accountRepository)
}
