package id.kharui.musemulti.domain.model

/**
 * Satu akun Muse yang dikelola aplikasi.
 *
 * Hanya METADATA: nomor [slot], nama tampilan [alias], dan waktu pembuatan
 * [createdAt] (epoch millis). Password dan cookie sesi TIDAK PERNAH disimpan
 * di model/registry ini — cookie hidup di data directory WebView milik slot
 * yang bersangkutan, dikelola oleh Android.
 */
data class Account(
    val slot: Int,
    val alias: String,
    val createdAt: Long,
) {
    init {
        require(slot in SlotConstraints.FIRST..SlotConstraints.LAST) {
            "Slot harus di antara ${SlotConstraints.FIRST}..${SlotConstraints.LAST}, dapat: $slot"
        }
    }
}

/** Batasan slot: aplikasi mendukung hingga 50 akun (slot 1..50). */
object SlotConstraints {
    const val FIRST = 1
    const val LAST = 50
    const val MAX_ACCOUNTS = 50

    fun isValid(slot: Int): Boolean = slot in FIRST..LAST

    /** Nama default bila pengguna tidak mengisi alias. */
    fun defaultAlias(slot: Int): String = "Akun $slot"
}
