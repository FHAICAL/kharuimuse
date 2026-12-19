package id.kharui.musemulti.data.local

import android.content.Context
import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.SlotConstraints
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RegistryLoadException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

/**
 * Registry metadata akun JSON. Field baru opsional agar registry v1.8
 * (slot/alias/createdAt) termigrasi tanpa menghapus akun atau sesi WebView.
 */
class AccountsRegistryDataSource(context: Context) {
    private val filesDir: File = context.applicationContext.filesDir
    private fun registryFile(): File = File(filesDir, FILE_NAME)
    fun wipeFlagFile(slot: Int): File = File(filesDir, "wipe_slot$slot")

    @Synchronized
    fun load(): List<Account> {
        val text = try {
            AtomicFiles.readText(registryFile())
        } catch (e: Exception) {
            throw RegistryLoadException("Registry akun tidak bisa dibaca.", e)
        } ?: return emptyList()
        return try {
            parseRegistryJson(text)
        } catch (e: Exception) {
            throw RegistryLoadException("Registry akun rusak dan tidak bisa dibaca.", e)
        }
    }

    @Synchronized
    fun save(accounts: List<Account>) {
        AtomicFiles.writeText(registryFile(), registryToJson(accounts))
    }

    fun aliasFor(slot: Int): String =
        runCatching { load().firstOrNull { it.slot == slot }?.alias }
            .getOrNull()?.takeIf { it.isNotBlank() }
            ?: SlotConstraints.defaultAlias(slot)

    fun accountFor(slot: Int): Account? = runCatching { load().firstOrNull { it.slot == slot } }.getOrNull()

    /** Update metadata dari proses slot/manager dengan baca-ubah-tulis terkunci file. */
    @Synchronized
    fun updateAccount(slot: Int, transform: (Account) -> Account): Account? {
        return AtomicFiles.withLock(registryFile()) {
            val current = load()
            val existing = current.firstOrNull { it.slot == slot } ?: return@withLock null
            val updatedAccount = transform(existing)
            val updated = current.map { if (it.slot == slot) updatedAccount else it }
            // Tulis langsung di dalam lock yang sama; AtomicFiles.writeText akan
            // mencoba lock file yang sama, jadi gunakan tmp+rename manual di sini.
            val tmp = File(filesDir, "$FILE_NAME.${android.os.Process.myPid()}.tmp")
            tmp.writeText(registryToJson(updated), Charsets.UTF_8)
            if (!tmp.renameTo(registryFile())) {
                registryFile().writeText(registryToJson(updated), Charsets.UTF_8)
                tmp.delete()
            }
            updatedAccount
        }
    }

    fun requestWipe(slot: Int) {
        runCatching { wipeFlagFile(slot).writeBytes(byteArrayOf(1)) }
    }

    fun hasWipeFlag(slot: Int): Boolean = wipeFlagFile(slot).exists()
    fun clearWipeFlag(slot: Int) {
        runCatching { wipeFlagFile(slot).delete() }
    }

    companion object {
        private const val FILE_NAME = "accounts.json"

        fun parseRegistryJson(text: String): List<Account> {
            val array = JSONArray(text)
            val seen = mutableSetOf<Int>()
            return buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val slot = obj.getInt("slot")
                    if (!SlotConstraints.isValid(slot) || !seen.add(slot)) continue
                    add(
                        Account(
                            slot = slot,
                            alias = obj.optString("alias", SlotConstraints.defaultAlias(slot))
                                .ifBlank { SlotConstraints.defaultAlias(slot) },
                            createdAt = obj.optLong("createdAt", 0L),
                            lastActiveAt = obj.optLong("lastActiveAt", 0L),
                            sessionStatus = runCatching {
                                AccountSessionStatus.valueOf(obj.optString("sessionStatus"))
                            }.getOrDefault(AccountSessionStatus.UNKNOWN),
                            sortOrder = obj.optInt("sortOrder", slot * 10),
                            sleeping = obj.optBoolean("sleeping", false),
                        ),
                    )
                }
            }.sortedWith(compareBy<Account> { it.sortOrder }.thenBy { it.slot })
        }

        fun registryToJson(accounts: List<Account>): String {
            val array = JSONArray()
            accounts.sortedWith(compareBy<Account> { it.sortOrder }.thenBy { it.slot })
                .forEach { account ->
                    array.put(
                        JSONObject()
                            .put("slot", account.slot)
                            .put("alias", account.alias)
                            .put("createdAt", account.createdAt)
                            .put("lastActiveAt", account.lastActiveAt)
                            .put("sessionStatus", account.sessionStatus.name)
                            .put("sortOrder", account.sortOrder)
                            .put("sleeping", account.sleeping),
                    )
                }
            return array.toString()
        }
    }
}
