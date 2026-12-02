package id.kharui.musemulti.presentation.manager

import id.kharui.musemulti.domain.model.Account

/** State daftar akun pada layar manager — selalu tepat satu dari empat ini. */
sealed interface ManagerUiState {
    data object Loading : ManagerUiState
    data object Empty : ManagerUiState
    data class Content(val accounts: List<Account>) : ManagerUiState
    data class Error(val message: String) : ManagerUiState
}

/** Dialog yang sedang terbuka (null = tidak ada). Input & error form hidup di sini agar selamat dari rotasi. */
sealed interface ManagerDialog {
    data class Add(
        val input: String = "",
        val targetSlot: Int,
    ) : ManagerDialog

    data class Rename(
        val slot: Int,
        val input: String,
        val error: String? = null,
    ) : ManagerDialog

    data class Delete(val account: Account) : ManagerDialog
}

/** State lengkap layar manager yang diobservasi UI sebagai satu StateFlow. */
data class ManagerScreenState(
    val list: ManagerUiState = ManagerUiState.Loading,
    val dialog: ManagerDialog? = null,
    /** Pesan satu-kali untuk Snackbar; UI mengosongkannya lewat onSnackbarShown(). */
    val snackbarMessage: String? = null,
)
