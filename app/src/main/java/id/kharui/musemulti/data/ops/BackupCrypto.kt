package id.kharui.musemulti.data.ops

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Enkripsi backup yang dilindungi passphrase pengguna.
 *
 * Format payload adalah satu string JSON:
 * `{"format":"kharuimuse-backup-v1","salt":"<b64>","iv":"<b64>","ciphertext":"<b64>"}`
 * dengan Base64 tanpa wrap. Kunci diturunkan dengan PBKDF2WithHmacSHA256
 * (210.000 iterasi, 256-bit) dan data dienkripsi AES/GCM/NoPadding
 * (salt 16 byte, IV 12 byte, tag GCM 128-bit) — passphrase salah atau
 * payload yang diubah akan gagal autentikasi saat [decrypt].
 *
 * Array passphrase milik pemanggil tidak diubah; pemanggil yang bertanggung
 * jawab menghapusnya setelah dipakai. Salinan internal di sini dihapus
 * sebisa mungkin setelah digunakan.
 */
object BackupCrypto {

    const val FORMAT = "kharuimuse-backup-v1"

    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_ALGORITHM = "AES/GCM/NoPadding"
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun encrypt(plainText: String, passphrase: CharArray): String {
        requirePassphrase(passphrase)
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val plainBytes = plainText.toByteArray(StandardCharsets.UTF_8)
        try {
            val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                deriveKey(passphrase, salt),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            val cipherBytes = cipher.doFinal(plainBytes)
            val encoder = Base64.getEncoder() // tanpa wrap (setara NO_WRAP)
            return buildString {
                append("{\"format\":\"").append(FORMAT).append('"')
                append(",\"salt\":\"").append(encoder.encodeToString(salt)).append('"')
                append(",\"iv\":\"").append(encoder.encodeToString(iv)).append('"')
                append(",\"ciphertext\":\"")
                append(encoder.encodeToString(cipherBytes)).append('"')
                append('}')
            }
        } finally {
            plainBytes.fill(0)
        }
    }

    /**
     * @throws IllegalArgumentException bila passphrase kosong, payload bukan
     * format backup v1, passphrase salah, atau payload rusak/diubah.
     */
    fun decrypt(payload: String, passphrase: CharArray): String {
        requirePassphrase(passphrase)
        val format = extractStringField(payload, "format")
        require(format == FORMAT) { "Format backup tidak dikenal." }
        val salt = decodeField(payload, "salt")
        val iv = decodeField(payload, "iv")
        val cipherBytes = decodeField(payload, "ciphertext")
        require(salt.size == SALT_BYTES) { "Salt backup tidak valid." }
        require(iv.size == IV_BYTES) { "IV backup tidak valid." }
        require(cipherBytes.isNotEmpty()) { "Ciphertext backup kosong." }

        val plainBytes = try {
            val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(passphrase, salt),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            cipher.doFinal(cipherBytes)
        } catch (e: Exception) {
            // AEADBadTagException (passphrase salah / payload diubah) dan
            // kegagalan cipher lain diseragamkan agar pemanggil cukup
            // menangani satu jenis error.
            throw IllegalArgumentException(
                "Backup tidak bisa dibuka: passphrase salah atau payload rusak.",
                e,
            )
        }
        try {
            return String(plainBytes, StandardCharsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun requirePassphrase(passphrase: CharArray) {
        require(passphrase.isNotEmpty() && passphrase.any { !it.isWhitespace() }) {
            "Passphrase tidak boleh kosong."
        }
    }

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        // Salin agar salinan internal bisa dihapus tanpa menyentuh array
        // milik pemanggil.
        val copy = passphrase.copyOf()
        val spec = PBEKeySpec(copy, salt, ITERATIONS, KEY_BITS)
        var encoded: ByteArray? = null
        try {
            encoded = SecretKeyFactory.getInstance(KDF_ALGORITHM)
                .generateSecret(spec).encoded
            return SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
            copy.fill('\u0000')
            encoded?.fill(0)
        }
    }

    private fun decodeField(payload: String, field: String): ByteArray {
        val value = extractStringField(payload, field)
            ?: throw IllegalArgumentException("Payload backup tidak lengkap: $field.")
        return try {
            Base64.getDecoder().decode(value)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Payload backup rusak: $field.", e)
        }
    }

    /**
     * Mengambil nilai string satu field JSON. Payload yang dihasilkan
     * [encrypt] hanya berisi Base64 + label format, jadi parser JSON penuh
     * tidak diperlukan; escape sederhana tetap ditangani.
     */
    private fun extractStringField(json: String, field: String): String? {
        val pattern = Regex(
            """"${Regex.escape(field)}"\s*:\s*"((?:\\.|[^"\\])*)"""",
        )
        val raw = pattern.find(json)?.groupValues?.get(1) ?: return null
        if ('\\' !in raw) return raw
        return buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '\\' && i + 1 < raw.length) {
                    when (val next = raw[i + 1]) {
                        'n' -> append('\n')
                        't' -> append('\t')
                        'r' -> append('\r')
                        'b' -> append('\b')
                        'f' -> append('\u000C')
                        'u' -> {
                            val hex = raw.substring(i + 2, minOf(i + 6, raw.length))
                            val code = hex.toIntOrNull(16)
                            if (code != null && hex.length == 4) {
                                append(code.toChar())
                                i += 4
                            } else {
                                append('u')
                            }
                        }
                        else -> append(next)
                    }
                    i += 2
                } else {
                    append(c)
                    i++
                }
            }
        }
    }
}
