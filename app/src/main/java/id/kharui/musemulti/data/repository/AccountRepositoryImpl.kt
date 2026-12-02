package id.kharui.musemulti.data.repository

import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.domain.repository.AccountRepository
import id.kharui.musemulti.domain.usecase.AddAccountUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Implementasi [AccountRepository] di atas file JSON lokal.
 *
 * State disimpan sebagai StateFlow di memori proses manager; setiap mutasi
 * menulis ulang registry secara atomik lewat data source. Semua mutasi
 * di-@Synchronized agar race antar-tap cepat (mis. dua tap "Tambah" yang
 * berurutan) tidak bisa mengalokasikan slot yang sama dua kali.
 */
class AccountRepositoryImpl(
    private val dataSource: AccountsRegistryDataSource,
) : AccountRepository {

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    override val accounts: Flow<List<Account>> = _accounts.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    override val loadError: Flow<String?> = _loadError.asStateFlow()

    init {
        reload()
    }

    override suspend fun refresh() = reload()

    private fun reload() {
        try {
            _accounts.value = dataSource.load()
            _loadError.value = null
        } catch (e: Exception) {
            _loadError.value = e.message ?: "Registry akun tidak bisa dimuat."
        }
    }

    @Synchronized
    override suspend fun addAccount(alias: String): Result<Account> {
        // Baca ulang dari disk tepat sebelum menulis: menutup race bila daftar
        // di memori tertinggal dari perubahan terakhir.
        val current = try {
            dataSource.load()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (current.size >= SlotConstraints.MAX_ACCOUNTS) {
            return Result.failure(IllegalStateException(AddAccountUseCase.FULL_MESSAGE))
        }
        val slot = lowestFreeSlot(current)
            ?: return Result.failure(IllegalStateException(AddAccountUseCase.FULL_MESSAGE))
        if (current.any { it.slot == slot }) {
            return Result.failure(IllegalStateException("Slot $slot baru saja terisi, coba lagi."))
        }
        val account = Account(
            slot = slot,
            alias = alias.ifBlank { SlotConstraints.defaultAlias(slot) },
            createdAt = System.currentTimeMillis(),
        )
        val updated = (current + account).sortedBy { it.slot }
        dataSource.save(updated)
        _accounts.value = updated
        _loadError.value = null
        return Result.success(account)
    }

    @Synchronized
    override suspend fun renameAccount(slot: Int, alias: String): Result<Unit> {
        val current = try {
            dataSource.load()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (current.none { it.slot == slot }) {
            return Result.failure(NoSuchElementException("Akun pada slot $slot tidak ditemukan."))
        }
        val updated = current.map { if (it.slot == slot) it.copy(alias = alias) else it }
        dataSource.save(updated)
        _accounts.value = updated
        return Result.success(Unit)
    }

    @Synchronized
    override suspend fun deleteAccount(slot: Int) {
        val current = try {
            dataSource.load()
        } catch (e: Exception) {
            // Registry tidak terbaca: jangan ubah state, jangan tandai wipe.
            return
        }
        val updated = current.filterNot { it.slot == slot }
        dataSource.save(updated)
        _accounts.value = updated
        // Data sesi (cookie/storage WebView) tidak dihapus dari sini — proses
        // manager tidak boleh menyentuh data directory proses slot. Cukup
        // tandai; proses slot yang akan me-wipe datanya sendiri saat start.
        dataSource.requestWipe(slot)
    }

    override fun aliasFor(slot: Int): String = dataSource.aliasFor(slot)

    private fun lowestFreeSlot(accounts: List<Account>): Int? {
        val used = accounts.map { it.slot }.toSet()
        return (SlotConstraints.FIRST..SlotConstraints.LAST).firstOrNull { it !in used }
    }
}
