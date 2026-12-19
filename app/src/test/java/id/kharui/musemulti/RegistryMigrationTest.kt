package id.kharui.musemulti

import id.kharui.musemulti.data.local.AccountsRegistryDataSource
import id.kharui.musemulti.presentation.session.AccountSessionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RegistryMigrationTest {
    @Test
    fun registryV18TermigrasiDenganDefaultAman() {
        val accounts = AccountsRegistryDataSource.parseRegistryJson(
            """[{"slot":2,"alias":"Cadangan","createdAt":123},{"slot":1,"alias":"Utama","createdAt":100}]""",
        )
        assertEquals(listOf(1, 2), accounts.map { it.slot })
        assertEquals(0L, accounts[0].lastActiveAt)
        assertEquals(AccountSessionStatus.UNKNOWN, accounts[0].sessionStatus)
        assertFalse(accounts[0].sleeping)
    }

    @Test
    fun registryBaruRoundTripUrutanDanStatus() {
        val original = AccountsRegistryDataSource.parseRegistryJson(
            """[{"slot":1,"alias":"A","createdAt":1,"sortOrder":20,"sessionStatus":"SIGNED_IN","sleeping":true},{"slot":2,"alias":"B","createdAt":2,"sortOrder":10}]""",
        )
        val restored = AccountsRegistryDataSource.parseRegistryJson(
            AccountsRegistryDataSource.registryToJson(original),
        )
        assertEquals(listOf(2, 1), restored.map { it.slot })
        assertEquals(AccountSessionStatus.SIGNED_IN, restored[1].sessionStatus)
    }
}
