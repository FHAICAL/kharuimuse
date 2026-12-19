package id.kharui.musemulti.domain.model

import id.kharui.musemulti.presentation.session.AccountSessionStatus

/**
 * Metadata akun. Password, cookie, dan email tidak disimpan di registry ini;
 * cookie hidup di data directory WebView slot, email autofill di vault terpisah.
 */
data class Account(
    val slot: Int,
    val alias: String,
    val createdAt: Long,
    val lastActiveAt: Long = 0L,
    val sessionStatus: AccountSessionStatus = AccountSessionStatus.UNKNOWN,
    val sortOrder: Int = slot * 10,
    val sleeping: Boolean = false,
) {
    init {
        require(slot in SlotConstraints.FIRST..SlotConstraints.LAST) {
            "Slot harus di antara ${SlotConstraints.FIRST}..${SlotConstraints.LAST}, dapat: $slot"
        }
    }
}

object SlotConstraints {
    const val FIRST = 1
    const val LAST = 50
    const val MAX_ACCOUNTS = 50

    fun isValid(slot: Int): Boolean = slot in FIRST..LAST
    fun defaultAlias(slot: Int): String = "Akun $slot"
}
