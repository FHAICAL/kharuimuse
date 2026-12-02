package id.kharui.musemulti.data.local

import android.content.Context
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/** Registry ada di disk tapi rusak/tidak bisa diparse. */
class RegistryLoadException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/**
 * Sumber data lokal registry akun: file JSON `accounts.json` di filesDir.
 *
 * - Isi file HANYA metadata (slot, alias, createdAt) — tidak ada password/cookie.
 * - Penulisan ATOMIK: tulis ke file .tmp, fsync, lalu rename — file registry
 *   tidak pernah setengah tertulis bila aplikasi mati di tengah simpan.
 * - Berbeda dari versi lama (yang diam-diam mengembalikan daftar kosong saat
 *   file rusak), versi ini melempar [RegistryLoadException] agar UI bisa
 *   menampilkan state error + tombol coba lagi. File yang BELUM ada tetap
 *   berarti registry kosong (bukan error).
 * - Semua fungsi sinkron dan @Synchronized: registry kecil, dan proses manager
 *   maupun proses sesi membaca file yang sama.
 */
class AccountsRegistryDataSource(context: Context) {

    private val filesDir: File = context.applicationContext.filesDir

    private fun registryFile(): File = File(filesDir, FILE_NAME)

    fun wipeFlagFile(slot: Int): File = File(filesDir, "wipe_slot$slot")

    @Synchronized
    fun load(): List<Account> {
        val file = registryFile()
        if (!file.exists()) return emptyList()
        val text = try {
            file.readText(StandardCharsets.UTF_8)
        } catch (e: Exception) {
            throw RegistryLoadException("Registry akun tidak bisa dibaca.", e)
        }
        return try {
            val array = JSONArray(text)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val slot = obj.getInt("slot")
                    if (!SlotConstraints.isValid(slot)) continue
                    add(
                        Account(
                            slot = slot,
                            alias = obj.optString("alias", ""),
                            createdAt = obj.optLong("createdAt", 0L),
                        )
                    )
                }
            }.sortedBy { it.slot }
        } catch (e: Exception) {
            throw RegistryLoadException("Registry akun rusak dan tidak bisa dibaca.", e)
        }
    }

    @Synchronized
    fun save(accounts: List<Account>) {
        val array = JSONArray()
        for (account in accounts.sortedBy { it.slot }) {
            array.put(
                JSONObject()
                    .put("slot", account.slot)
                    .put("alias", account.alias)
                    .put("createdAt", account.createdAt)
            )
        }
        val bytes = array.toString().toByteArray(StandardCharsets.UTF_8)
        val target = registryFile()
        val tmp = File(filesDir, "$FILE_NAME.tmp")
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.flush()
            runCatching { (out as? java.io.FileOutputStream)?.fd?.sync() }
        }
        if (!tmp.renameTo(target)) {
            // Fallback terakhir: tulis langsung (rename seharusnya selalu berhasil
            // di filesDir yang sama, tapi jangan sampai perubahan hilang diam-diam).
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    /** Alias sinkron untuk layar sesi; fallback nama default bila slot tak ditemukan. */
    fun aliasFor(slot: Int): String =
        runCatching { load().firstOrNull { it.slot == slot }?.alias }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: SlotConstraints.defaultAlias(slot)

    /** Menandai data sesi [slot] untuk dihapus pada peluncuran sesi berikutnya. */
    fun requestWipe(slot: Int) {
        runCatching { wipeFlagFile(slot).writeBytes(byteArrayOf(1)) }
    }

    fun hasWipeFlag(slot: Int): Boolean = wipeFlagFile(slot).exists()

    fun clearWipeFlag(slot: Int) {
        runCatching { wipeFlagFile(slot).delete() }
    }

    companion object {
        private const val FILE_NAME = "accounts.json"
    }
}
