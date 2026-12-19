package id.kharui.musemulti

import id.kharui.musemulti.domain.model.EffectiveIsolation
import id.kharui.musemulti.domain.model.IsolationMode
import id.kharui.musemulti.domain.model.IsolationSettings
import id.kharui.musemulti.presentation.session.AccountEmail
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import id.kharui.musemulti.presentation.session.MediaAction
import id.kharui.musemulti.presentation.session.MediaKind
import id.kharui.musemulti.presentation.session.MediaPermissionPolicy
import id.kharui.musemulti.presentation.session.PrivacyIsolation
import id.kharui.musemulti.presentation.session.SessionStatusDetector
import id.kharui.musemulti.presentation.session.StoredMediaDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyEmailSessionTest {

    // ---------- PrivacyIsolation: sanitasi ----------

    @Test
    fun sanitizeTimeZone_keepsKnownZones() {
        assertEquals("Asia/Singapore", PrivacyIsolation.sanitizeTimeZone("Asia/Singapore"))
        assertEquals("Asia/Jakarta", PrivacyIsolation.sanitizeTimeZone(" Asia/Jakarta "))
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone("UTC"))
        assertEquals("America/New_York", PrivacyIsolation.sanitizeTimeZone("America/New_York"))
    }

    @Test
    fun sanitizeTimeZone_rejectsUnknownAndInjection() {
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone("Foo/Bar"))
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone(null))
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone(""))
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone("Asia/Singapore';alert(1);//"))
        assertEquals(
            "Asia/Singapore",
            PrivacyIsolation.sanitizeTimeZone("bukan/zona", fallback = "Asia/Singapore"),
        )
        // Fallback yang ikut tidak valid jatuh ke UTC.
        assertEquals("UTC", PrivacyIsolation.sanitizeTimeZone("x", fallback = "juga/salah"))
    }

    @Test
    fun sanitizeLanguage_normalizesAndRejects() {
        assertEquals("en-SG", PrivacyIsolation.sanitizeLanguage("en-SG"))
        assertEquals("en-SG", PrivacyIsolation.sanitizeLanguage("EN-sg"))
        assertEquals("id-ID", PrivacyIsolation.sanitizeLanguage(" id-id "))
        assertEquals("zh-Hant-TW", PrivacyIsolation.sanitizeLanguage("zh-hant-tw"))
        assertEquals("en-US", PrivacyIsolation.sanitizeLanguage(null))
        assertEquals("en-US", PrivacyIsolation.sanitizeLanguage(""))
        assertEquals("en-US", PrivacyIsolation.sanitizeLanguage("en';alert(1)"))
        assertEquals("en-US", PrivacyIsolation.sanitizeLanguage("english"))
        assertEquals(
            "en-SG",
            PrivacyIsolation.sanitizeLanguage("!!", fallback = "en-SG"),
        )
        assertEquals("en-US", PrivacyIsolation.sanitizeLanguage("!!", fallback = "??"))
    }

    // ---------- PrivacyIsolation: mode efektif ----------

    @Test
    fun effective_autoUsesProfileWhenPresent() {
        val effective = PrivacyIsolation.effective(
            IsolationSettings(),
            profileTimeZone = "Asia/Jakarta",
            profileLanguage = "id-ID",
        )
        assertEquals(EffectiveIsolation("Asia/Jakarta", "id-ID"), effective)
    }

    @Test
    fun effective_autoWithoutProfileUsesNeutralDefaultsNotSystem() {
        val effective = PrivacyIsolation.effective(
            IsolationSettings(),
            profileTimeZone = null,
            profileLanguage = null,
        )
        assertEquals(EffectiveIsolation("Asia/Singapore", "en-SG"), effective)

        val blankProfile = PrivacyIsolation.effective(
            IsolationSettings(),
            profileTimeZone = "  ",
            profileLanguage = "",
        )
        assertEquals(EffectiveIsolation("Asia/Singapore", "en-SG"), blankProfile)

        // Profil tidak valid juga jatuh ke bawaan netral, bukan sistem.
        val invalidProfile = PrivacyIsolation.effective(
            IsolationSettings(),
            profileTimeZone = "Zona/Palsu",
            profileLanguage = "!!",
        )
        assertEquals(EffectiveIsolation("Asia/Singapore", "en-SG"), invalidProfile)
    }

    @Test
    fun effective_customUsesSanitizedCustomValues() {
        val settings = IsolationSettings(
            timeZoneMode = IsolationMode.CUSTOM,
            customTimeZone = "Europe/London",
            languageMode = IsolationMode.CUSTOM,
            customLanguage = "EN-gb",
        )
        val effective = PrivacyIsolation.effective(settings, "Asia/Jakarta", "id-ID")
        assertEquals(EffectiveIsolation("Europe/London", "en-GB"), effective)

        val invalidCustom = IsolationSettings(
            timeZoneMode = IsolationMode.CUSTOM,
            customTimeZone = "x';evil",
            languageMode = IsolationMode.CUSTOM,
            customLanguage = "x';evil",
        )
        assertEquals(
            EffectiveIsolation("UTC", "en-US"),
            PrivacyIsolation.effective(invalidCustom, null, null),
        )
    }

    @Test
    fun effective_systemIsNullPerAspect() {
        val both = IsolationSettings(
            timeZoneMode = IsolationMode.SYSTEM,
            languageMode = IsolationMode.SYSTEM,
        )
        assertEquals(
            EffectiveIsolation(null, null),
            PrivacyIsolation.effective(both, "Asia/Jakarta", "id-ID"),
        )

        val mixed = IsolationSettings(
            timeZoneMode = IsolationMode.SYSTEM,
            languageMode = IsolationMode.AUTO,
        )
        assertEquals(
            EffectiveIsolation(null, "id-ID"),
            PrivacyIsolation.effective(mixed, "Asia/Jakarta", "id-ID"),
        )
    }

    @Test
    fun isolationSettings_defaults() {
        val settings = IsolationSettings()
        assertEquals(IsolationMode.AUTO, settings.timeZoneMode)
        assertEquals("Asia/Singapore", settings.customTimeZone)
        assertEquals(IsolationMode.AUTO, settings.languageMode)
        assertEquals("en-SG", settings.customLanguage)
    }

    // ---------- PrivacyIsolation: script ----------

    @Test
    fun script_containsOverridesAndBlocks() {
        val script = PrivacyIsolation.script(EffectiveIsolation("Asia/Singapore", "en-SG"))
        assertTrue(script.contains("'Asia/Singapore'"))
        assertTrue(script.contains("'en-SG'"))
        assertTrue(script.contains("Intl.DateTimeFormat"))
        assertTrue(script.contains("resolvedOptions"))
        assertTrue(script.contains("timeZone"))
        assertTrue(script.contains("getTimezoneOffset"))
        assertTrue(script.contains("'language'"))
        assertTrue(script.contains("'languages'"))
        assertTrue(script.contains("getCurrentPosition"))
        assertTrue(script.contains("watchPosition"))
        assertTrue(script.contains("code: 1"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("webkitRTCPeerConnection"))
        assertTrue(script.contains("throw"))
    }

    @Test
    fun script_systemModeStillBlocksGeoAndWebRtc() {
        val script = PrivacyIsolation.script(EffectiveIsolation(null, null))
        assertTrue(script.contains("var TZ = null;"))
        assertTrue(script.contains("var LANG = null;"))
        assertTrue(script.contains("getCurrentPosition"))
        assertTrue(script.contains("watchPosition"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("webkitRTCPeerConnection"))
    }

    @Test
    fun script_doesNotSpoofHardwareOrScreen() {
        val script = PrivacyIsolation.script(EffectiveIsolation("Asia/Singapore", "en-SG"))
        assertFalse(script.contains("screen"))
        assertFalse(script.contains("hardwareConcurrency"))
        assertFalse(script.contains("deviceMemory"))
        assertFalse(script.contains("userAgent"))
        assertFalse(script.contains("platform"))
    }

    @Test
    fun script_escapesInjectedStrings() {
        val script = PrivacyIsolation.script(
            EffectiveIsolation("x';alert(1);//", "en</script>"),
        )
        assertFalse(script.contains("x';alert(1)"))
        assertTrue(script.contains("\\'"))
        assertFalse(script.contains("</script>"))
        assertTrue(script.contains("\\u003c"))
    }

    // ---------- AccountEmail ----------

    @Test
    fun normalizeEmail() {
        assertEquals("user@example.com", AccountEmail.normalize("  User@Example.COM "))
        assertEquals("a.b+tag@sub.domain.co.id", AccountEmail.normalize("a.b+tag@sub.domain.co.id"))
        assertNull(AccountEmail.normalize(null))
        assertNull(AccountEmail.normalize(""))
        assertNull(AccountEmail.normalize("bukan-email"))
        assertNull(AccountEmail.normalize("a@b"))
        assertNull(AccountEmail.normalize("a@@b.com"))
        assertNull(AccountEmail.normalize("@example.com"))
        assertNull(AccountEmail.normalize("user@"))
        assertNull(AccountEmail.normalize("us er@example.com"))
        assertNull(AccountEmail.normalize(".user@example.com"))
        assertNull(AccountEmail.normalize("user..x@example.com"))
        assertNull(AccountEmail.normalize("user@example..com"))
        assertNull(AccountEmail.normalize("user@-example.com"))
        assertNull(AccountEmail.normalize("user@example.c"))
    }

    @Test
    fun isMuseHost_onlyMuseAiAndSubdomains() {
        assertTrue(AccountEmail.isMuseHost("muse.ai"))
        assertTrue(AccountEmail.isMuseHost("www.muse.ai"))
        assertTrue(AccountEmail.isMuseHost("app.muse.ai"))
        assertTrue(AccountEmail.isMuseHost("MUSE.AI"))
        assertTrue(AccountEmail.isMuseHost("muse.ai."))
        assertTrue(AccountEmail.isMuseHost("https://www.muse.ai/login"))
        assertFalse(AccountEmail.isMuseHost("evilmuse.ai"))
        assertFalse(AccountEmail.isMuseHost("muse.ai.evil.example"))
        assertFalse(AccountEmail.isMuseHost("notmuse.ai"))
        assertFalse(AccountEmail.isMuseHost("example.com"))
        assertFalse(AccountEmail.isMuseHost(null))
        assertFalse(AccountEmail.isMuseHost(""))
    }

    @Test
    fun shouldAutofill_gates() {
        assertTrue(AccountEmail.shouldAutofill("muse.ai", "user@example.com", true, false))
        assertTrue(AccountEmail.shouldAutofill("www.muse.ai", " User@Example.com ", true, false))
        // Nonaktif.
        assertFalse(AccountEmail.shouldAutofill("muse.ai", "user@example.com", false, false))
        // Diblokir.
        assertFalse(AccountEmail.shouldAutofill("muse.ai", "user@example.com", true, true))
        // Host bukan Muse.
        assertFalse(AccountEmail.shouldAutofill("evil.example", "user@example.com", true, false))
        assertFalse(AccountEmail.shouldAutofill("muse.ai.evil.example", "user@example.com", true, false))
        // Email tidak valid / kosong.
        assertFalse(AccountEmail.shouldAutofill("muse.ai", "bukan-email", true, false))
        assertFalse(AccountEmail.shouldAutofill("muse.ai", null, true, false))
        assertFalse(AccountEmail.shouldAutofill(null, "user@example.com", true, false))
    }

    @Test
    fun shouldAutofill_blockedSet() {
        assertFalse(
            AccountEmail.shouldAutofill(
                "muse.ai", "user@example.com", true, setOf("muse.ai"),
            ),
        )
        assertFalse(
            AccountEmail.shouldAutofill(
                "muse.ai", "user@example.com", true, setOf("user@example.com"),
            ),
        )
        assertTrue(
            AccountEmail.shouldAutofill(
                "muse.ai", "user@example.com", true, setOf("lain.example"),
            ),
        )
    }

    @Test
    fun autofillScript_onlyEmptyIdentifierFields() {
        val script = AccountEmail.autofillScript("User@Example.com")
        assertTrue(script.contains("'user@example.com'"))
        assertTrue(script.contains("input[type=\"email\"]"))
        assertTrue(script.contains("autocomplete=\"username\""))
        assertTrue(script.contains("placeholder*=\"email\""))
        assertTrue(script.contains("placeholder*=\"tel\""))
        // Hanya field kosong.
        assertTrue(script.contains("field.value"))
        // Event input/change di-dispatch.
        assertTrue(script.contains("new Event('input'"))
        assertTrue(script.contains("new Event('change'"))
        // Tidak pernah menyentuh field kata sandi.
        assertFalse(script.lowercase().contains("password"))
    }

    @Test
    fun autofillScript_invalidEmailIsNoOp() {
        val script = AccountEmail.autofillScript("bukan';alert(1)")
        assertFalse(script.contains("alert"))
        assertTrue(script.contains("return 0"))
        assertFalse(AccountEmail.autofillScript(null).contains("@"))
    }

    // ---------- SessionStatus ----------

    @Test
    fun fromUrl() {
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromUrl("https://muse.ai/login"),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromUrl("https://www.muse.ai/auth/sign-in?next=/"),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromUrl("https://muse.ai/signup"),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_IN,
            SessionStatusDetector.fromUrl("https://muse.ai/chat/abc-123"),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_IN,
            SessionStatusDetector.fromUrl("https://app.muse.ai/new"),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromUrl("https://muse.ai/"),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromUrl("https://muse.ai"),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromUrl("https://evil.example/login"),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromUrl("https://muse.ai.evil.example/chat/1"),
        )
        assertEquals(AccountSessionStatus.UNKNOWN, SessionStatusDetector.fromUrl(null))
        assertEquals(AccountSessionStatus.UNKNOWN, SessionStatusDetector.fromUrl(""))
        assertEquals(AccountSessionStatus.UNKNOWN, SessionStatusDetector.fromUrl("bukan url"))
    }

    @Test
    fun fromSignals() {
        // Composer = sudah masuk, mengalahkan sinyal lain.
        assertEquals(
            AccountSessionStatus.SIGNED_IN,
            SessionStatusDetector.fromSignals(false, false, false, true),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_IN,
            SessionStatusDetector.fromSignals(true, true, true, true),
        )
        // Halaman login.
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromSignals(true, true, true, false),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromSignals(true, true, false, false),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromSignals(true, false, true, false),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromSignals(false, true, true, false),
        )
        assertEquals(
            AccountSessionStatus.SIGNED_OUT,
            SessionStatusDetector.fromSignals(false, false, true, false),
        )
        // Ambigu / kosong.
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromSignals(true, false, false, false),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromSignals(false, true, false, false),
        )
        assertEquals(
            AccountSessionStatus.UNKNOWN,
            SessionStatusDetector.fromSignals(false, false, false, false),
        )
    }

    @Test
    fun probeScript_booleanSelectorsOnly() {
        val script = SessionStatusDetector.probeScript()
        assertTrue(script.contains("input[type=\"email\"]"))
        assertTrue(script.contains("input[type=\"password\"]"))
        assertTrue(script.contains("/login"))
        assertTrue(script.contains("textarea"))
        assertTrue(script.contains("contenteditable"))
        // Mengembalikan "email,password,signin,composer" 0/1.
        assertTrue(script.contains("[email, password, signin, composer].join(',')"))
        // Tidak membaca teks/isi halaman.
        assertFalse(script.contains("textContent"))
        assertFalse(script.contains("innerText"))
        assertFalse(script.contains("innerHTML"))
        assertFalse(script.contains(".value"))
    }

    // ---------- MediaPermissions ----------

    @Test
    fun mediaDecide_museHost() {
        assertEquals(
            MediaAction.PROMPT,
            MediaPermissionPolicy.decide("muse.ai", MediaKind.MICROPHONE, null),
        )
        assertEquals(
            MediaAction.PROMPT,
            MediaPermissionPolicy.decide("www.muse.ai", MediaKind.CAMERA, null),
        )
        assertEquals(
            MediaAction.ALLOW_STORED,
            MediaPermissionPolicy.decide("muse.ai", MediaKind.MICROPHONE, StoredMediaDecision.ALWAYS),
        )
        assertEquals(
            MediaAction.ALLOW_STORED,
            MediaPermissionPolicy.decide("app.muse.ai", MediaKind.CAMERA, StoredMediaDecision.ALWAYS),
        )
        assertEquals(
            MediaAction.DENY_STORED,
            MediaPermissionPolicy.decide("muse.ai", MediaKind.CAMERA, StoredMediaDecision.BLOCKED),
        )
    }

    @Test
    fun mediaDecide_nonMuseHostAlwaysDenied() {
        assertEquals(
            MediaAction.DENY_HOST,
            MediaPermissionPolicy.decide("evil.example", MediaKind.MICROPHONE, null),
        )
        // Keputusan tersimpan tidak berlaku untuk host lain.
        assertEquals(
            MediaAction.DENY_HOST,
            MediaPermissionPolicy.decide("evil.example", MediaKind.CAMERA, StoredMediaDecision.ALWAYS),
        )
        assertEquals(
            MediaAction.DENY_HOST,
            MediaPermissionPolicy.decide("muse.ai.evil.example", MediaKind.MICROPHONE, null),
        )
        assertEquals(
            MediaAction.DENY_HOST,
            MediaPermissionPolicy.decide(null, MediaKind.MICROPHONE, null),
        )
    }

    @Test
    fun kindsForResources() {
        assertEquals(
            setOf(MediaKind.MICROPHONE),
            MediaPermissionPolicy.kindsForResources(
                arrayOf("android.webkit.resource.AUDIO_CAPTURE"),
            ),
        )
        assertEquals(
            setOf(MediaKind.CAMERA),
            MediaPermissionPolicy.kindsForResources(
                arrayOf("android.webkit.resource.VIDEO_CAPTURE"),
            ),
        )
        assertEquals(
            setOf(MediaKind.MICROPHONE, MediaKind.CAMERA),
            MediaPermissionPolicy.kindsForResources(
                arrayOf(
                    "android.webkit.resource.VIDEO_CAPTURE",
                    "android.webkit.resource.AUDIO_CAPTURE",
                    "android.webkit.resource.VIDEO_CAPTURE",
                ),
            ),
        )
        assertEquals(
            emptySet<MediaKind>(),
            MediaPermissionPolicy.kindsForResources(
                arrayOf(
                    "android.webkit.resource.MIDI_SYSEX",
                    "android.webkit.resource.PROTECTED_MEDIA_ID",
                    "AUDIO_CAPTURE",
                    "",
                ),
            ),
        )
        assertEquals(
            emptySet<MediaKind>(),
            MediaPermissionPolicy.kindsForResources(emptyArray()),
        )
    }
}
