package id.kharui.musemulti

import id.kharui.musemulti.domain.model.Account
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.domain.model.VpnProfileMeta
import id.kharui.musemulti.presentation.manager.HomeWarning
import id.kharui.musemulti.presentation.manager.mediaDecisionsForSlot
import id.kharui.musemulti.presentation.manager.routeStatusLabel
import id.kharui.musemulti.presentation.manager.summarizeHome
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import id.kharui.musemulti.presentation.session.MediaKind
import id.kharui.musemulti.presentation.session.StoredMediaDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeSummaryTest {

    private fun profile(id: String = "sg-1") = VpnProfileMeta(
        id = id,
        name = "Singapura 1",
        country = "Singapura",
        timeZone = "Asia/Singapore",
        language = "en-SG",
        endpoint = "sg.example:51820",
        createdAt = 1_000L,
    )

    private fun account(
        slot: Int,
        status: AccountSessionStatus = AccountSessionStatus.UNKNOWN,
        lastActiveAt: Long = 0L,
        sleeping: Boolean = false,
    ) = Account(
        slot = slot,
        alias = "Akun $slot",
        createdAt = 1_000L,
        lastActiveAt = lastActiveAt,
        sessionStatus = status,
        sleeping = sleeping,
    )

    @Test
    fun `direct memberi peringatan IP asli dan IP publik dari state`() {
        val summary = summarizeHome(
            accounts = emptyList(),
            routeState = RouteState(
                status = RouteStatus.DIRECT,
                ipNow = "203.0.113.10",
                message = "VPN mati — memakai IP asli.",
            ),
            selectedProfile = profile(),
        )
        assertEquals(HomeWarning.DIRECT_IP_ASLI, summary.warning)
        assertEquals("203.0.113.10", summary.publicIp)
        assertEquals("Singapura 1", summary.profileName)
        assertEquals("Singapura", summary.profileCountry)
        assertEquals(0, summary.accountCount)
        assertNull(summary.lastActiveAccount)
    }

    @Test
    fun `connecting dan failed adalah peringatan fail-closed`() {
        val connecting = summarizeHome(
            emptyList(),
            RouteState(status = RouteStatus.CONNECTING, profileId = "sg-1"),
            profile(),
        )
        val failed = summarizeHome(
            emptyList(),
            RouteState(status = RouteStatus.FAILED, profileId = "sg-1"),
            profile(),
        )
        assertEquals(HomeWarning.CONNECTING_BLOCKED, connecting.warning)
        assertEquals(HomeWarning.FAILED_BLOCKED, failed.warning)
        // IP keluar belum terbukti saat blocked; jangan tampilkan IP lama.
        assertNull(connecting.publicIp)
        assertNull(failed.publicIp)
    }

    @Test
    fun `connected tanpa peringatan dan negara hanya untuk profil rute`() {
        val summary = summarizeHome(
            accounts = listOf(account(1)),
            routeState = RouteState(
                status = RouteStatus.CONNECTED,
                profileId = "lain",
                profileName = "Belanda 1",
                ipNow = "198.51.100.7",
            ),
            selectedProfile = profile(),
        )
        assertEquals(HomeWarning.NONE, summary.warning)
        assertEquals("Belanda 1", summary.profileName)
        // Profil terpilih bukan profil rute ini; negaranya tidak ditampilkan.
        assertNull(summary.profileCountry)
        assertEquals("198.51.100.7", summary.publicIp)
    }

    @Test
    fun `ringkasan akun menghitung login tidur dan terakhir aktif`() {
        val summary = summarizeHome(
            accounts = listOf(
                account(1, AccountSessionStatus.SIGNED_IN, lastActiveAt = 5_000L),
                account(2, AccountSessionStatus.SIGNED_OUT, lastActiveAt = 9_000L, sleeping = true),
                account(3, AccountSessionStatus.SIGNED_IN),
            ),
            routeState = RouteState(),
            selectedProfile = null,
        )
        assertEquals(3, summary.accountCount)
        assertEquals(2, summary.signedInCount)
        assertEquals(1, summary.sleepingCount)
        assertEquals(2, summary.lastActiveAccount?.slot)
        assertNull(summary.profileName)
        assertNull(summary.profileCountry)
    }

    @Test
    fun `label status rute konsisten`() {
        assertEquals("Langsung — IP asli", routeStatusLabel(RouteStatus.DIRECT))
        assertEquals("Menyambung — trafik diblokir", routeStatusLabel(RouteStatus.CONNECTING))
        assertEquals("Terhubung via VPN", routeStatusLabel(RouteStatus.CONNECTED))
        assertEquals("Gagal — trafik diblokir", routeStatusLabel(RouteStatus.FAILED))
    }

    @Test
    fun `keputusan media diparsing per slot dan kunci rusak diabaikan`() {
        val decisions = mapOf(
            "2|claude.ai|MICROPHONE" to StoredMediaDecision.ALWAYS,
            "2|claude.ai|CAMERA" to StoredMediaDecision.BLOCKED,
            "3|claude.ai|MICROPHONE" to StoredMediaDecision.ALWAYS,
            "rusak" to StoredMediaDecision.ALWAYS,
            "2|claude.ai|TIDAK_ADA" to StoredMediaDecision.ALWAYS,
            "x|claude.ai|CAMERA" to StoredMediaDecision.BLOCKED,
        )
        val entries = mediaDecisionsForSlot(decisions, slot = 2)
        assertEquals(2, entries.size)
        assertEquals(MediaKind.CAMERA, entries[0].kind)
        assertEquals(StoredMediaDecision.BLOCKED, entries[0].decision)
        assertEquals(MediaKind.MICROPHONE, entries[1].kind)
        assertEquals(StoredMediaDecision.ALWAYS, entries[1].decision)
        assertEquals("claude.ai", entries[1].host)
        assertEquals(0, mediaDecisionsForSlot(decisions, slot = 7).size)
    }
}
