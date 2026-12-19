package id.kharui.musemulti.data.local

import android.content.Context
import java.io.File

/** Email autofill per slot, terenkripsi. Password tidak pernah disimpan. */
class EmailStore(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "emails").apply { mkdirs() }

    fun get(slot: Int): String? = runCatching {
        AtomicFiles.readText(file(slot))?.let { SecretVault.decrypt(it) }
    }.getOrNull()

    fun set(slot: Int, email: String) {
        AtomicFiles.writeText(file(slot), SecretVault.encrypt(email))
    }

    fun delete(slot: Int) {
        file(slot).delete()
    }

    private fun file(slot: Int): File = File(dir, "slot$slot.enc")
}
