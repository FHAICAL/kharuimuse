package id.kharui.musemulti

import id.kharui.musemulti.presentation.navigation.BottomDestination
import id.kharui.musemulti.presentation.navigation.Routes
import id.kharui.musemulti.presentation.navigation.bottomDestinationForRoute
import id.kharui.musemulti.presentation.navigation.isSubRoute
import id.kharui.musemulti.presentation.navigation.titleForRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationDestinationTest {

    @Test
    fun `lima destinasi bawah berurutan dan route-nya unik`() {
        assertEquals(
            listOf("Beranda", "Akun", "Internet", "Unduhan", "Pengaturan"),
            BottomDestination.entries.map { it.label },
        )
        assertEquals(
            BottomDestination.entries.size,
            BottomDestination.entries.map { it.route }.toSet().size,
        )
        assertEquals(Routes.HOME, Routes.START)
    }

    @Test
    fun `route utama memetakan ke tab-nya sendiri`() {
        assertEquals(BottomDestination.HOME, bottomDestinationForRoute(Routes.HOME))
        assertEquals(BottomDestination.ACCOUNTS, bottomDestinationForRoute(Routes.ACCOUNTS))
        assertEquals(BottomDestination.INTERNET, bottomDestinationForRoute(Routes.INTERNET))
        assertEquals(BottomDestination.DOWNLOADS, bottomDestinationForRoute(Routes.DOWNLOADS))
        assertEquals(BottomDestination.SETTINGS, bottomDestinationForRoute(Routes.SETTINGS))
    }

    @Test
    fun `subhalaman privasi memilih tab pengaturan`() {
        assertEquals(BottomDestination.SETTINGS, bottomDestinationForRoute(Routes.PRIVACY))
        assertTrue(isSubRoute(Routes.PRIVACY))
        assertEquals("Privasi halaman", titleForRoute(Routes.PRIVACY))
    }

    @Test
    fun `route utama bukan subhalaman dan judulnya label tab`() {
        BottomDestination.entries.forEach { destination ->
            assertFalse(isSubRoute(destination.route))
            assertEquals(destination.label, titleForRoute(destination.route))
        }
    }

    @Test
    fun `route tak dikenal tidak memilih tab apa pun`() {
        assertNull(bottomDestinationForRoute(null))
        assertNull(bottomDestinationForRoute("manager"))
        assertNull(bottomDestinationForRoute(""))
        assertFalse(isSubRoute(null))
        assertEquals("KharuiMuse", titleForRoute(null))
    }
}
