package id.kharui.musemulti.data.local

import android.content.Context
import org.json.JSONArray
import java.io.File

/** Log event aman: hanya kode event, tanpa nama akun/email/IP/secret. */
class EventLogStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "event_log.json")

    @Synchronized
    fun append(code: String) {
        val safe = code.replace(Regex("[^a-z0-9_.-]"), "_").take(80)
        val events = (list() + "${System.currentTimeMillis()} $safe").takeLast(100)
        AtomicFiles.writeText(file, JSONArray(events).toString())
    }

    @Synchronized
    fun list(): List<String> {
        val text = AtomicFiles.readText(file) ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            List(array.length()) { array.optString(it) }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }
}
