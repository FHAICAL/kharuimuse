package id.kharui.musemulti.domain.model

/**
 * Mode isolasi privasi per akun untuk satu aspek (zona waktu atau bahasa).
 *
 * - [AUTO]: pakai nilai profil akun bila ada; bila tidak ada, pakai nilai
 *   bawaan netral (Asia/Singapore / en-SG) — TIDAK PERNAH membocorkan nilai
 *   sistem perangkat.
 * - [CUSTOM]: pakai nilai kustom yang dipilih pengguna (setelah disanitasi).
 * - [SYSTEM]: jangan spoof sama sekali; biarkan WebView memakai nilai sistem.
 */
enum class IsolationMode {
    AUTO,
    CUSTOM,
    SYSTEM,
}

/**
 * Pengaturan isolasi privasi satu akun.
 *
 * [customTimeZone] adalah nama zona IANA (mis. "Asia/Singapore") dan
 * [customLanguage] adalah tag bahasa BCP-47 (mis. "en-SG"). Keduanya hanya
 * dipakai saat mode aspek terkait adalah [IsolationMode.CUSTOM], dan selalu
 * disanitasi sebelum dipakai (lihat PrivacyIsolation).
 */
data class IsolationSettings(
    val timeZoneMode: IsolationMode = IsolationMode.AUTO,
    val customTimeZone: String = "Asia/Singapore",
    val languageMode: IsolationMode = IsolationMode.AUTO,
    val customLanguage: String = "en-SG",
)

/**
 * Hasil akhir isolasi yang benar-benar diterapkan ke halaman.
 *
 * Nilai `null` berarti aspek itu tidak di-spoof (mode SYSTEM), sehingga
 * script privasi tidak menyentuhnya sama sekali.
 */
data class EffectiveIsolation(
    val timeZone: String?,
    val language: String?,
)
