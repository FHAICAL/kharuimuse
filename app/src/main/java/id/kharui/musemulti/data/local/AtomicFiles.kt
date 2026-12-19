package id.kharui.musemulti.data.local

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

/** Penulisan file kecil yang atomik dan aman antar-proses slot/manager. */
object AtomicFiles {
    fun readText(file: File): String? = if (file.exists()) file.readText(StandardCharsets.UTF_8) else null

    fun writeText(file: File, text: String) {
        file.parentFile?.mkdirs()
        val lockFile = File(file.parentFile, ".${file.name}.lock")
        RandomAccessFile(lockFile, "rw").use { raf ->
            raf.channel.lock().use {
                val tmp = File(file.parentFile, "${file.name}.${android.os.Process.myPid()}.tmp")
                FileOutputStream(tmp).use { out ->
                    out.write(text.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                if (!tmp.renameTo(file)) {
                    file.writeText(text, StandardCharsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    fun <T> withLock(file: File, block: () -> T): T {
        file.parentFile?.mkdirs()
        val lockFile = File(file.parentFile, ".${file.name}.lock")
        return RandomAccessFile(lockFile, "rw").use { raf ->
            raf.channel.lock().use { block() }
        }
    }
}
