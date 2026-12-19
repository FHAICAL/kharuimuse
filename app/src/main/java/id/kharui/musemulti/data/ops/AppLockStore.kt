package id.kharui.musemulti.data.ops

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Hashing PIN murni (tanpa Android) agar bisa diuji di JVM.
 *
 * PIN 4-12 digit angka, di-hash PBKDF2WithHmacSHA256 dengan salt acak.
 * Verifikasi memakai perbandingan constant-time.
 */
object PinHasher {

    const val ITERATIONS = 210_000
    const val SALT_BYTES = 16
    const val HASH_BITS = 256
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 12

    private val secureRandom = SecureRandom()

    fun isValidPin(pin: String): Boolean =
        pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }

    fun generateSalt(): ByteArray =
        ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    /**
     * @throws IllegalArgumentException bila PIN bukan 4-12 digit angka.
     */
    fun hash(pin: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        require(isValidPin(pin)) { "PIN harus 4-12 digit angka." }
        require(salt.isNotEmpty()) { "Salt tidak boleh kosong." }
        require(iterations > 0) { "Iterasi harus positif." }
        val pinChars = pin.toCharArray()
        val spec = PBEKeySpec(pinChars, salt, iterations, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            pinChars.fill('\u0000')
        }
    }

    /** PIN tidak valid / salt / hash kosong selalu false, tidak melempar. */
    fun verify(
        pin: String,
        salt: ByteArray,
        expectedHash: ByteArray,
        iterations: Int = ITERATIONS,
    ): Boolean {
        if (!isValidPin(pin) || salt.isEmpty() || expectedHash.isEmpty() ||
            iterations <= 0
        ) {
            return false
        }
        val actual = hash(pin, salt, iterations)
        return try {
            MessageDigest.isEqual(actual, expectedHash)
        } finally {
            actual.fill(0)
        }
    }
}

/**
 * Penyimpanan kunci aplikasi (PIN + flag biometrik) di `app_lock.json`
 * pada filesDir.
 *
 * - Yang disimpan HANYA salt + hash PBKDF2 (Base64) dan flag biometrik —
 *   PIN plaintext tidak pernah ditulis ke disk.
 * - Penulisan atomik: file .tmp, fsync, lalu rename (pola yang sama dengan
 *   registry akun).
 * - File belum ada / rusak berarti kunci nonaktif, bukan error, agar
 *   pengguna tidak terkunci keluar oleh file yang korup.
 * - Semua fungsi sinkron dan @Synchronized; hashing PBKDF2 butuh waktu,
 *   jadi panggil dari thread latar, bukan main thread.
 */
class AppLockStore(context: Context) {

    private val filesDir: File = context.applicationContext.filesDir

    private data class State(
        val salt: ByteArray?,
        val hash: ByteArray?,
        val iterations: Int,
        val biometricEnabled: Boolean,
    ) {
        val pinEnabled: Boolean get() = salt != null && hash != null
    }

    @Synchronized
    fun isEnabled(): Boolean = readState().pinEnabled

    /**
     * Mengaktifkan/mengganti PIN. Flag biometrik yang sudah ada dipertahankan.
     *
     * @throws IllegalArgumentException bila PIN bukan 4-12 digit angka.
     */
    @Synchronized
    fun setPin(pin: String) {
        require(PinHasher.isValidPin(pin)) { "PIN harus 4-12 digit angka." }
        val salt = PinHasher.generateSalt()
        val hash = PinHasher.hash(pin, salt)
        try {
            writeState(
                State(
                    salt = salt,
                    hash = hash,
                    iterations = PinHasher.ITERATIONS,
                    biometricEnabled = readState().biometricEnabled,
                ),
            )
        } finally {
            hash.fill(0)
        }
    }

    @Synchronized
    fun verifyPin(pin: String): Boolean {
        val state = readState()
        val salt = state.salt ?: return false
        val hash = state.hash ?: return false
        return PinHasher.verify(pin, salt, hash, state.iterations)
    }

    /** Mematikan kunci: PIN dihapus dan biometrik ikut dimatikan. */
    @Synchronized
    fun disable() {
        writeState(
            State(
                salt = null,
                hash = null,
                iterations = PinHasher.ITERATIONS,
                biometricEnabled = false,
            ),
        )
    }

    /**
     * True hanya bila flag biometrik menyala DAN PIN aktif — biometrik
     * adalah jalan pintas membuka kunci PIN, bukan penggantinya.
     */
    @Synchronized
    fun isBiometricEnabled(): Boolean {
        val state = readState()
        return state.pinEnabled && state.biometricEnabled
    }

    @Synchronized
    fun setBiometricEnabled(enabled: Boolean) {
        writeState(readState().copy(biometricEnabled = enabled))
    }

    private fun lockFile(): File = File(filesDir, FILE_NAME)

    private fun readState(): State {
        val empty = State(null, null, PinHasher.ITERATIONS, biometricEnabled = false)
        val file = lockFile()
        if (!file.exists()) return empty
        val text = try {
            file.readText(StandardCharsets.UTF_8)
        } catch (e: Exception) {
            return empty
        }
        val salt = extractStringField(text, "salt")?.let { decodeBase64(it) }
        val hash = extractStringField(text, "hash")?.let { decodeBase64(it) }
        val iterations = extractIntField(text, "iterations")
            ?.takeIf { it > 0 } ?: PinHasher.ITERATIONS
        val biometric = Regex(""""biometricEnabled"\s*:\s*true""")
            .containsMatchIn(text)
        // Salt/hash setengah ada = file rusak; perlakukan sebagai nonaktif.
        return if (salt != null && hash != null) {
            State(salt, hash, iterations, biometric)
        } else {
            empty.copy(biometricEnabled = biometric)
        }
    }

    private fun writeState(state: State) {
        val encoder = Base64.getEncoder() // tanpa wrap (setara NO_WRAP)
        val json = buildString {
            append("{\"version\":1")
            append(",\"iterations\":").append(state.iterations)
            append(",\"biometricEnabled\":").append(state.biometricEnabled)
            if (state.salt != null && state.hash != null) {
                append(",\"salt\":\"").append(encoder.encodeToString(state.salt))
                    .append('"')
                append(",\"hash\":\"").append(encoder.encodeToString(state.hash))
                    .append('"')
            }
            append('}')
        }
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        val target = lockFile()
        val tmp = File(filesDir, "$FILE_NAME.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(target)) {
            // Fallback terakhir agar perubahan tidak hilang diam-diam.
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun decodeBase64(value: String): ByteArray? = try {
        Base64.getDecoder().decode(value).takeIf { it.isNotEmpty() }
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun extractStringField(json: String, field: String): String? =
        Regex(""""${Regex.escape(field)}"\s*:\s*"([^"]*)"""")
            .find(json)?.groupValues?.get(1)

    private fun extractIntField(json: String, field: String): Int? =
        Regex(""""${Regex.escape(field)}"\s*:\s*(\d+)""")
            .find(json)?.groupValues?.get(1)?.toIntOrNull()

    private companion object {
        const val FILE_NAME = "app_lock.json"
    }
}
