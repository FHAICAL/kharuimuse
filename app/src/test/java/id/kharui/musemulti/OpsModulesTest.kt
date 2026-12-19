package id.kharui.musemulti

import id.kharui.musemulti.data.ops.BackupCrypto
import id.kharui.musemulti.data.ops.Diagnostics
import id.kharui.musemulti.data.ops.PinHasher
import id.kharui.musemulti.data.ops.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OpsModulesTest {

    // ---- Diagnostics.redact ----

    @Test
    fun redactEmail() {
        val result = Diagnostics.redact("login gagal untuk user@example.com tadi")
        assertFalse(result.contains("user@example.com"))
        assertTrue(result.contains("login gagal"))
    }

    @Test
    fun redactUrlQueryKeepsHostAndPath() {
        val result = Diagnostics.redact(
            "GET https://example.com/callback?token=abc123&next=/home gagal",
        )
        assertFalse(result.contains("abc123"))
        assertFalse(result.contains("next=/home"))
        assertTrue(result.contains("https://example.com/callback"))
    }

    @Test
    fun redactCookieHeader() {
        val result = Diagnostics.redact(
            "Cookie: session=rahasia123; theme=dark\nstatus 401",
        )
        assertFalse(result.contains("rahasia123"))
        assertFalse(result.contains("theme=dark"))
        assertTrue(result.contains("status 401"))
    }

    @Test
    fun redactSetCookieAndAuthorizationHeaders() {
        val result = Diagnostics.redact(
            "Set-Cookie: sid=xyz; HttpOnly\nAuthorization: Bearer tokenrahasia",
        )
        assertFalse(result.contains("sid=xyz"))
        assertFalse(result.contains("tokenrahasia"))
    }

    @Test
    fun redactPrivateKeyBlock() {
        val pem = """
            -----BEGIN PRIVATE KEY-----
            MIIEvQIBADANBgkqhkiG9w0BAQEFAASC
            -----END PRIVATE KEY-----
        """.trimIndent()
        val result = Diagnostics.redact("kunci:\n$pem\nselesai")
        assertFalse(result.contains("PRIVATE KEY"))
        assertFalse(result.contains("MIIEvQIBADANBgkqhkiG9w0BAQEFAASC"))
        assertTrue(result.contains("selesai"))
    }

    @Test
    fun redactLongTokenButKeepsShortText() {
        val token = "Ab3dEf6hIjKlMnOpQrStUvWxYz0123456789abcd"
        val result = Diagnostics.redact("sesi $token berakhir jam 12:30:45")
        assertFalse(result.contains(token))
        assertTrue(result.contains("berakhir jam 12:30:45"))
    }

    @Test
    fun redactIpAddresses() {
        val result = Diagnostics.redact("dari 192.168.1.20 dan 2001:db8::1 masuk")
        assertFalse(result.contains("192.168.1.20"))
        assertFalse(result.contains("2001:db8::1"))
    }

    @Test
    fun redactLeavesPlainTextAlone() {
        val text = "sesi slot 2 gagal dimuat, coba lagi"
        assertEquals(text, Diagnostics.redact(text))
    }

    // ---- Diagnostics.report ----

    @Test
    fun reportContainsVersionsAndCountsOnly() {
        val report = Diagnostics.report(
            appVersion = "1.8",
            versionCode = 11,
            androidVersion = "14",
            webViewVersion = null,
            routeStatus = "relay ok",
            accountCount = 3,
            profileCount = 2,
            events = listOf(
                "login user@example.com dari 10.0.0.5 gagal",
                "sesi slot 1 dimuat",
            ),
        )
        assertTrue(report.contains("1.8"))
        assertTrue(report.contains("11"))
        assertTrue(report.contains("Accounts: 3"))
        assertTrue(report.contains("Profiles: 2"))
        assertTrue(report.contains("sesi slot 1 dimuat"))
        assertFalse(report.contains("user@example.com"))
        assertFalse(report.contains("10.0.0.5"))
    }

    // ---- BackupCrypto ----

    @Test
    fun backupRoundTrip() {
        val plain = """{"accounts":[{"slot":1,"alias":"Utama — é"}]}"""
        val payload = BackupCrypto.encrypt(plain, "passphrase-kuat".toCharArray())
        assertTrue(payload.contains("\"format\":\"kharuimuse-backup-v1\""))
        assertTrue(payload.contains("\"salt\":\""))
        assertTrue(payload.contains("\"iv\":\""))
        assertTrue(payload.contains("\"ciphertext\":\""))
        assertFalse(payload.contains("Utama"))
        assertEquals(
            plain,
            BackupCrypto.decrypt(payload, "passphrase-kuat".toCharArray()),
        )
    }

    @Test
    fun backupEncryptTwiceProducesDifferentPayload() {
        val first = BackupCrypto.encrypt("isi", "passphrase".toCharArray())
        val second = BackupCrypto.encrypt("isi", "passphrase".toCharArray())
        assertFalse(first == second)
    }

    @Test
    fun backupWrongPassphraseThrows() {
        val payload = BackupCrypto.encrypt("isi rahasia", "benar".toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(payload, "salah".toCharArray())
        }
    }

    @Test
    fun backupEmptyPassphraseRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.encrypt("isi", CharArray(0))
        }
        val payload = BackupCrypto.encrypt("isi", "benar".toCharArray())
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt(payload, CharArray(0))
        }
    }

    @Test
    fun backupTamperedOrUnknownFormatThrows() {
        val payload = BackupCrypto.encrypt("isi", "benar".toCharArray())
        val tampered = payload.replaceFirst(
            Regex(""""ciphertext":"[A-Za-z0-9+/]"""),
            "\"ciphertext\":\"A",
        )
        // Bila karakter pertama memang 'A', payload tidak berubah; kasus itu
        // tetap harus lolos decrypt, jadi hanya uji bila benar-benar berubah.
        if (tampered != payload) {
            assertThrows(IllegalArgumentException::class.java) {
                BackupCrypto.decrypt(tampered, "benar".toCharArray())
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt("""{"format":"lain"}""", "benar".toCharArray())
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupCrypto.decrypt("bukan json", "benar".toCharArray())
        }
    }

    // ---- UpdateChecker.parseReleaseJson ----

    @Test
    fun parseReleaseFixture() {
        val json = """
            {
              "tag_name": "build-terbaru",
              "name": "Build terbaru \"1.9\"",
              "html_url": "https://github.com/FHAICAL/kharuimuse/releases/tag/build-terbaru",
              "published_at": "2026-12-19T01:00:00Z",
              "draft": false,
              "assets": [
                {
                  "name": "catatan.txt",
                  "size": 123,
                  "digest": "sha256:aaaa",
                  "updated_at": "2026-12-19T01:01:00Z"
                },
                {
                  "name": "KharuiMuse.apk",
                  "size": 4567890,
                  "digest": "sha256:0123abcd",
                  "updated_at": "2026-12-19T01:02:00Z"
                }
              ]
            }
        """.trimIndent()
        val info = UpdateChecker.parseReleaseJson(json)
        assertNotNull(info)
        info!!
        assertEquals("build-terbaru", info.tagName)
        assertEquals("Build terbaru \"1.9\"", info.name)
        assertEquals(
            "https://github.com/FHAICAL/kharuimuse/releases/tag/build-terbaru",
            info.htmlUrl,
        )
        assertEquals("2026-12-19T01:00:00Z", info.publishedAt)
        assertEquals("KharuiMuse.apk", info.assetName)
        assertEquals(4567890L, info.assetSize)
        assertEquals("sha256:0123abcd", info.assetDigest)
        assertEquals("2026-12-19T01:02:00Z", info.assetUpdatedAt)
    }

    @Test
    fun parseReleaseWithoutApkAsset() {
        val json = """
            {"tag_name":"build-terbaru","name":null,"html_url":"https://example.com",
             "published_at":"2026-12-19T01:00:00Z","assets":[]}
        """.trimIndent()
        val info = UpdateChecker.parseReleaseJson(json)
        assertNotNull(info)
        info!!
        assertEquals("build-terbaru", info.name)
        assertNull(info.assetName)
        assertEquals(0L, info.assetSize)
        assertNull(info.assetDigest)
        assertNull(info.assetUpdatedAt)
    }

    @Test
    fun parseReleaseInvalidReturnsNull() {
        assertNull(UpdateChecker.parseReleaseJson("bukan json"))
        assertNull(UpdateChecker.parseReleaseJson("{}"))
        assertNull(UpdateChecker.parseReleaseJson("""{"tag_name":""}"""))
        assertNull(UpdateChecker.parseReleaseJson("""{"tag_name":"x"} sisa"""))
    }

    // ---- PinHasher ----

    @Test
    fun pinValidation() {
        assertTrue(PinHasher.isValidPin("1234"))
        assertTrue(PinHasher.isValidPin("123456789012"))
        assertFalse(PinHasher.isValidPin("123"))
        assertFalse(PinHasher.isValidPin("1234567890123"))
        assertFalse(PinHasher.isValidPin("12a4"))
        assertFalse(PinHasher.isValidPin(""))
        assertFalse(PinHasher.isValidPin(" 1234"))
    }

    @Test
    fun pinHashAndVerify() {
        val salt = PinHasher.generateSalt()
        assertEquals(PinHasher.SALT_BYTES, salt.size)
        val hash = PinHasher.hash("2468", salt, iterations = 1_000)
        assertEquals(PinHasher.HASH_BITS / 8, hash.size)
        assertFalse(String(hash, Charsets.ISO_8859_1).contains("2468"))
        assertTrue(PinHasher.verify("2468", salt, hash, iterations = 1_000))
        assertFalse(PinHasher.verify("2469", salt, hash, iterations = 1_000))
        assertFalse(PinHasher.verify("abc", salt, hash, iterations = 1_000))
    }

    @Test
    fun pinHashDependsOnSalt() {
        val first = PinHasher.hash("2468", ByteArray(16) { 1 }, iterations = 1_000)
        val second = PinHasher.hash("2468", ByteArray(16) { 2 }, iterations = 1_000)
        assertFalse(first.contentEquals(second))
    }

    @Test
    fun pinHashRejectsInvalidPin() {
        assertThrows(IllegalArgumentException::class.java) {
            PinHasher.hash("12", PinHasher.generateSalt(), iterations = 1_000)
        }
    }
}
