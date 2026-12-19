package id.kharui.musemulti.presentation.manager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import id.kharui.musemulti.di.AppContainer
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.domain.usecase.AddAccountUseCase
import id.kharui.musemulti.domain.usecase.DeleteAccountUseCase
import id.kharui.musemulti.domain.usecase.GetAccountsUseCase
import id.kharui.musemulti.domain.usecase.RenameAccountUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel layar manager (MVVM): memegang [ManagerScreenState] sebagai
 * StateFlow tunggal; UI murni me-render state dan mengirim event ke sini.
 *
 * Pelajaran dari v0.1/v0.2 yang dipertahankan di level ViewModel:
 * - Debounce klik buka-akun (timestamp guard) agar tap cepat beruntun tidak
 *   meluncurkan sesi berkali-kali.
 * - Dialog tambah tidak bisa ditumpuk: onAddClicked() diabaikan selama ada
 *   dialog yang terbuka.
 */
class ManagerViewModel(
    private val getAccounts: GetAccountsUseCase,
    private val addAccount: AddAccountUseCase,
    private val renameAccount: RenameAccountUseCase,
    private val deleteAccount: DeleteAccountUseCase,
    private val loadError: kotlinx.coroutines.flow.Flow<String?>,
    private val refreshRegistry: suspend () -> Unit,
    private val container: AppContainer? = null,
) : ViewModel() {

    private val _state = MutableStateFlow(ManagerScreenState())
    val state: StateFlow<ManagerScreenState> = _state.asStateFlow()

    private var lastOpenAtMs: Long = 0L

    init {
        viewModelScope.launch {
            combine(getAccounts(), loadError) { accounts, error ->
                when {
                    error != null -> ManagerUiState.Error(error)
                    accounts.isEmpty() -> ManagerUiState.Empty
                    else -> ManagerUiState.Content(accounts)
                }
            }.collect { listState ->
                _state.update { it.copy(list = listState) }
            }
        }
    }

    // ------------------------------------------------------------- membuka sesi

    /**
     * Meminta izin membuka sesi untuk [slot].
     * @return true bila UI boleh meluncurkan Activity sesi sekarang.
     */
    fun tryOpenAccount(slot: Int): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastOpenAtMs < OPEN_DEBOUNCE_MS) return false
        lastOpenAtMs = now
        return true
    }

    // ------------------------------------------------------------------ dialog

    fun onAddClicked() {
        if (_state.value.dialog != null) return // dialog tidak boleh tertumpuk
        val accounts = (_state.value.list as? ManagerUiState.Content)?.accounts.orEmpty()
        if (accounts.size >= SlotConstraints.MAX_ACCOUNTS) {
            _state.update { it.copy(snackbarMessage = AddAccountUseCase.FULL_MESSAGE) }
            return
        }
        val used = accounts.map { a -> a.slot }.toSet()
        val target = (SlotConstraints.FIRST..SlotConstraints.LAST).first { it !in used }
        _state.update { it.copy(dialog = ManagerDialog.Add(targetSlot = target)) }
    }

    fun onRenameClicked(account: Account) {
        if (_state.value.dialog != null) return
        _state.update {
            it.copy(dialog = ManagerDialog.Rename(slot = account.slot, input = account.alias))
        }
    }

    fun onDeleteClicked(account: Account) {
        if (_state.value.dialog != null) return
        _state.update { it.copy(dialog = ManagerDialog.Delete(account)) }
    }

    fun onDialogInputChange(input: String) {
        _state.update { current ->
            val dialog = when (val d = current.dialog) {
                is ManagerDialog.Add -> d.copy(input = input)
                is ManagerDialog.Rename -> d.copy(input = input, error = null)
                else -> d
            }
            current.copy(dialog = dialog)
        }
    }

    fun onDialogDismiss() {
        _state.update { it.copy(dialog = null) }
    }

    fun onDialogConfirm() {
        when (val dialog = _state.value.dialog) {
            is ManagerDialog.Add -> {
                viewModelScope.launch {
                    addAccount(dialog.input)
                        .onSuccess { account ->
                            _state.update {
                                it.copy(
                                    dialog = null,
                                    snackbarMessage = "Akun \u201C${account.alias}\u201D ditambahkan di slot ${account.slot}.",
                                )
                            }
                        }
                        .onFailure { e ->
                            _state.update {
                                it.copy(dialog = null, snackbarMessage = e.message ?: "Gagal menambah akun.")
                            }
                        }
                }
            }
            is ManagerDialog.Rename -> {
                viewModelScope.launch {
                    renameAccount(dialog.slot, dialog.input)
                        .onSuccess {
                            _state.update { it.copy(dialog = null) }
                        }
                        .onFailure { e ->
                            // Error validasi (nama kosong) ditampilkan DI FORM, bukan snackbar.
                            _state.update { current ->
                                val d = current.dialog as? ManagerDialog.Rename
                                current.copy(dialog = d?.copy(error = e.message))
                            }
                        }
                }
            }
            is ManagerDialog.Delete -> {
                viewModelScope.launch {
                    container?.emailStore?.delete(dialog.account.slot)
                    container?.settingsDataSource?.clearMediaDecisions(dialog.account.slot)
                    container?.settingsDataSource?.update {
                        it.copy(emailAutofillSlots = it.emailAutofillSlots - dialog.account.slot)
                    }
                    deleteAccount(dialog.account.slot)
                    _state.update {
                        it.copy(
                            dialog = null,
                            snackbarMessage = "Akun \u201C${dialog.account.alias}\u201D dihapus. Slot ${dialog.account.slot} bebas.",
                        )
                    }
                }
            }
            null -> Unit
        }
    }

    // ------------------------------------------------------------------ lainnya

    fun onRetryLoad() {
        _state.update { it.copy(list = ManagerUiState.Loading) }
        viewModelScope.launch { refreshRegistry() }
    }

    fun onMoveClicked(account: Account, direction: Int) {
        viewModelScope.launch { container?.accountRepository?.moveAccount(account.slot, direction) }
    }

    fun onToggleSleepClicked(account: Account) {
        viewModelScope.launch {
            container?.accountRepository?.setSleeping(account.slot, !account.sleeping)
            _state.update {
                it.copy(
                    snackbarMessage = if (account.sleeping) {
                        "Akun \u201C${account.alias}\u201D dibangunkan."
                    } else {
                        "Akun \u201C${account.alias}\u201D ditidurkan. Sesi tetap tersimpan."
                    },
                )
            }
        }
    }

    fun refreshAccounts() {
        viewModelScope.launch { refreshRegistry() }
    }

    fun showMessage(message: String) {
        _state.update { it.copy(snackbarMessage = message) }
    }

    fun onSnackbarShown() {
        _state.update { it.copy(snackbarMessage = null) }
    }

    companion object {
        private const val OPEN_DEBOUNCE_MS = 1_200L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ManagerViewModel(
                    getAccounts = container.getAccounts,
                    addAccount = container.addAccount,
                    renameAccount = container.renameAccount,
                    deleteAccount = container.deleteAccount,
                    loadError = container.accountRepository.loadError,
                    refreshRegistry = { container.accountRepository.refresh() },
                    container = container,
                )
            }
        }
    }
}
