package id.kharui.musemulti.data.repository

import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.domain.repository.AccountRepository
import id.kharui.musemulti.domain.usecase.AddAccountUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Implementasi [AccountRepository] di atas file JSON lokal.
 *
 * State disimpan sebagai StateFlow di memori proses manager; setiap mutasi
 * menulis ulang registry secara atomik lewat data source. Semua mutasi
 * dikunci [Mutex] agar race antar-tap cepat (mis. dua tap "Tambah" yang
 * berurutan) tidak bisa mengalokasikan slot yang sama dua kali. (@Synchronized
 * tidak bisa dipakai di fungsi suspend — itu error kompilasi.)
 */
class AccountRepositoryImpl(
    private val dataSource: AccountsRegistryDataSource,
) : AccountRepository {

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    override val accounts: Flow<List<Account>> = _accounts.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    override val loadError: Flow<String?> = _loadError.asStateFlow()

    private val mutex = Mutex()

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

    override suspend fun addAccount(alias: String): Result<Account> = mutex.withLock {
        // Baca ulang dari disk tepat sebelum menulis: menutup race bila daftar
        // di memori tertinggal dari perubahan terakhir.
        val current = try {
            dataSource.load()
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        if (current.size >= SlotConstraints.MAX_ACCOUNTS) {
            return@withLock Result.failure(IllegalStateException(AddAccountUseCase.FULL_MESSAGE))
        }
        val slot = lowestFreeSlot(current)
            ?: return@withLock Result.failure(IllegalStateException(AddAccountUseCase.FULL_MESSAGE))
        if (current.any { it.slot == slot }) {
            return@withLock Result.failure(IllegalStateException("Slot $slot baru saja terisi, coba lagi."))
        }
        val account = Account(
            slot = slot,
            alias = alias.ifBlank { SlotConstraints.defaultAlias(slot) },
            createdAt = System.currentTimeMillis(),
            sortOrder = (current.maxOfOrNull { it.sortOrder } ?: 0) + 10,
        )
        val updated = (current + account).sortedWith(compareBy<Account> { it.sortOrder }.thenBy { it.slot })
        dataSource.save(updated)
        _accounts.value = updated
        _loadError.value = null
        Result.success(account)
    }

    override suspend fun renameAccount(slot: Int, alias: String): Result<Unit> = mutex.withLock {
        val current = try {
            dataSource.load()
        } catch (e: Exception) {
            return@withLock Result.failure(e)
        }
        if (current.none { it.slot == slot }) {
            return@withLock Result.failure(NoSuchElementException("Akun pada slot $slot tidak ditemukan."))
        }
        val updated = current.map { if (it.slot == slot) it.copy(alias = alias) else it }
        dataSource.save(updated)
        _accounts.value = updated
        Result.success(Unit)
    }

    override suspend fun deleteAccount(slot: Int) {
        mutex.withLock {
            val current = try {
                dataSource.load()
            } catch (e: Exception) {
                // Registry tidak terbaca: jangan ubah state, jangan tandai wipe.
                return@withLock
            }
            val updated = current.filterNot { it.slot == slot }
            dataSource.save(updated)
            _accounts.value = updated
            // Data sesi (cookie/storage WebView) tidak dihapus dari sini — proses
            // manager tidak boleh menyentuh data directory proses slot. Cukup
            // tandai; proses slot yang akan me-wipe datanya sendiri saat start.
            dataSource.requestWipe(slot)
        }
    }

    override suspend fun moveAccount(slot: Int, direction: Int) {
        mutex.withLock {
            val current = runCatching { dataSource.load() }.getOrNull() ?: return@withLock
            val index = current.indexOfFirst { it.slot == slot }
            val target = index + direction
            if (index < 0 || target !in current.indices) return@withLock
            val reordered = current.toMutableList()
            val moved = reordered.removeAt(index)
            reordered.add(target, moved)
            val normalized = reordered.mapIndexed { i, account -> account.copy(sortOrder = (i + 1) * 10) }
            dataSource.save(normalized)
            _accounts.value = normalized
        }
    }

    override suspend fun setSleeping(slot: Int, sleeping: Boolean) {
        mutex.withLock {
            val current = runCatching { dataSource.load() }.getOrNull() ?: return@withLock
            val updated = current.map { if (it.slot == slot) it.copy(sleeping = sleeping) else it }
            dataSource.save(updated)
            _accounts.value = updated
        }
    }

    override fun aliasFor(slot: Int): String = dataSource.aliasFor(slot)

    private fun lowestFreeSlot(accounts: List<Account>): Int? {
        val used = accounts.map { it.slot }.toSet()
        return (SlotConstraints.FIRST..SlotConstraints.LAST).firstOrNull { it !in used }
    }
}
