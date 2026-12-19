package id.kharui.musemulti

import id.kharui.musemulti.domain.model.RouteEvent
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStateMachine
import id.kharui.musemulti.domain.model.RouteStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteStateMachineTest {

    private fun connecting(generationBase: RouteState = RouteState()): RouteState =
        RouteStateMachine.transition(
            generationBase,
            RouteEvent.ConnectStart(
                profileId = "sg-1",
                profileName = "Singapura",
                ipBefore = "203.0.113.10",
            ),
            now = 1_000L,
        )

    @Test
    fun `keadaan awal direct tidak blocked dan tidak desiredOn`() {
        val state = RouteState()
        assertEquals(RouteStatus.DIRECT, state.status)
        assertFalse(state.blocked)
        assertFalse(state.desiredOn)
        assertEquals(0L, state.generation)
        assertEquals("VPN mati — memakai IP asli.", state.message)
    }

    @Test
    fun `connectStart masuk connecting blocked dan menaikkan generation`() {
        val state = connecting()

        assertEquals(RouteStatus.CONNECTING, state.status)
        assertTrue(state.blocked)
        assertTrue(state.desiredOn)
        assertEquals(1L, state.generation)
        assertEquals("sg-1", state.profileId)
        assertEquals("Singapura", state.profileName)
        assertEquals("203.0.113.10", state.ipBefore)
        assertNull(state.ipNow)
        assertEquals(1_000L, state.updatedAt)
    }

    @Test
    fun `connectStart tanpa profil tetap connecting dan blocked`() {
        val state = RouteStateMachine.transition(
            RouteState(),
            RouteEvent.ConnectStart(profileId = null, profileName = null, ipBefore = null),
            now = 1_000L,
        )
        assertEquals(RouteStatus.CONNECTING, state.status)
        assertTrue(state.blocked)
        assertTrue(state.desiredOn)
        assertNull(state.profileId)
    }

    @Test
    fun `connectOk masuk connected tanpa menaikkan generation`() {
        val connecting = connecting()
        val state = RouteStateMachine.transition(
            connecting,
            RouteEvent.ConnectOk(ipNow = "198.51.100.7"),
            now = 2_000L,
        )

        assertEquals(RouteStatus.CONNECTED, state.status)
        assertFalse(state.blocked)
        assertTrue(state.desiredOn)
        assertEquals(connecting.generation, state.generation)
        assertEquals("sg-1", state.profileId)
        assertEquals("203.0.113.10", state.ipBefore)
        assertEquals("198.51.100.7", state.ipNow)
        assertEquals(2_000L, state.updatedAt)
    }

    @Test
    fun `connectFail tetap blocked dan desiredOn fail-closed`() {
        val state = RouteStateMachine.transition(
            connecting(),
            RouteEvent.ConnectFail("Handshake gagal."),
            now = 2_000L,
        )

        assertEquals(RouteStatus.FAILED, state.status)
        assertTrue(state.blocked)
        assertTrue(state.desiredOn)
        assertEquals("sg-1", state.profileId)
        assertEquals("Handshake gagal.", state.message)
        assertNull(state.ipNow)
    }

    @Test
    fun `goDirect kembali direct membersihkan profil dan menaikkan generation`() {
        val connected = RouteStateMachine.transition(
            connecting(),
            RouteEvent.ConnectOk(ipNow = "198.51.100.7"),
            now = 2_000L,
        )
        val state = RouteStateMachine.transition(
            connected,
            RouteEvent.GoDirect(ipNow = "203.0.113.10"),
            now = 3_000L,
        )

        assertEquals(RouteStatus.DIRECT, state.status)
        assertFalse(state.blocked)
        assertFalse(state.desiredOn)
        assertEquals(connected.generation + 1, state.generation)
        assertNull(state.profileId)
        assertNull(state.profileName)
        assertNull(state.ipBefore)
        assertEquals("203.0.113.10", state.ipNow)
        assertEquals("VPN mati — memakai IP asli.", state.message)
        assertEquals(3_000L, state.updatedAt)
    }

    @Test
    fun `ipRefresh hanya memperbarui ipNow dan updatedAt`() {
        val connected = RouteStateMachine.transition(
            connecting(),
            RouteEvent.ConnectOk(ipNow = "198.51.100.7"),
            now = 2_000L,
        )
        val state = RouteStateMachine.transition(
            connected,
            RouteEvent.IpRefresh(ipNow = "198.51.100.8"),
            now = 4_000L,
        )

        assertEquals(RouteStatus.CONNECTED, state.status)
        assertEquals(connected.generation, state.generation)
        assertEquals(connected.desiredOn, state.desiredOn)
        assertEquals(connected.profileId, state.profileId)
        assertEquals("198.51.100.8", state.ipNow)
        assertEquals(4_000L, state.updatedAt)
    }

    @Test
    fun `generation lama tidak current sesudah connectStart dan goDirect`() {
        val awal = RouteState()
        val connecting = connecting(awal)
        assertTrue(RouteStateMachine.isCurrent(connecting, connecting.generation))
        assertFalse(RouteStateMachine.isCurrent(connecting, awal.generation))

        val direct = RouteStateMachine.transition(
            connecting,
            RouteEvent.GoDirect(ipNow = null),
            now = 2_000L,
        )
        // Hasil async dari upaya connect sebelumnya wajib dibuang.
        assertFalse(RouteStateMachine.isCurrent(direct, connecting.generation))
        assertTrue(RouteStateMachine.isCurrent(direct, direct.generation))
    }

    @Test
    fun `desiredOn benar untuk semua status selain direct`() {
        val connecting = connecting()
        val connected = RouteStateMachine.transition(
            connecting, RouteEvent.ConnectOk(null), now = 2_000L
        )
        val failed = RouteStateMachine.transition(
            connecting, RouteEvent.ConnectFail("gagal"), now = 2_000L
        )
        val direct = RouteStateMachine.transition(
            connected, RouteEvent.GoDirect(null), now = 3_000L
        )

        assertTrue(connecting.desiredOn)
        assertTrue(connected.desiredOn)
        assertTrue(failed.desiredOn)
        assertFalse(direct.desiredOn)
    }
}
