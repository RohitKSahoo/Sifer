package com.rohit.sifer

import android.service.quicksettings.Tile
import com.rohit.sifer.logic.SiferTileService
import com.rohit.sifer.logic.UpdateManager
import org.junit.Test

import org.junit.Assert.*

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun updateVersionComparison_handlesTagsAndSuffixes() {
        // Stable upgrades
        assertTrue(UpdateManager.isNewerVersion("4.2.1", "v4.2.2"))
        assertTrue(UpdateManager.isNewerVersion("4.2.1", "V5.0.0+build123"))
        assertTrue(UpdateManager.isNewerVersion("4.2", "4.2.1"))

        // Pre-release vs stable
        assertTrue(UpdateManager.isNewerVersion("4.3.0-beta1", "4.3.0"))
        assertFalse(UpdateManager.isNewerVersion("4.3.0", "4.3.0-beta1"))
        assertTrue(UpdateManager.isNewerVersion("4.2.1", "4.3.0-beta1"))
        assertTrue(UpdateManager.isNewerVersion("4.3.0-alpha", "4.3.0-beta"))

        // Equal / Downgrade / Malformed (never prompt downgrade)
        assertFalse(UpdateManager.isNewerVersion("4.2.1", "v4.2.1"))
        assertFalse(UpdateManager.isNewerVersion("4.2.1", "v4.1.9-dev"))
        assertFalse(UpdateManager.isNewerVersion("4.2.1-dev", "4.2.0"))
        assertFalse(UpdateManager.isNewerVersion("4.2.1", "invalid"))
        assertFalse(UpdateManager.isNewerVersion("4.2.1", ""))
    }

    @Test
    fun quickTileState_mapsPermissionsAndServiceFlags() {
        val noPerm = SiferTileService.computeTileState(
            hasPermissions = false,
            isEnabled = true,
            activeZoneCount = 2
        )
        assertEquals(Tile.STATE_UNAVAILABLE, noPerm.state)
        assertEquals("Setup needed", noPerm.subtitle)

        val scanning = SiferTileService.computeTileState(
            hasPermissions = true,
            isEnabled = true,
            activeZoneCount = 0
        )
        assertEquals(Tile.STATE_ACTIVE, scanning.state)
        assertEquals("Scanning", scanning.subtitle)

        val activeZones = SiferTileService.computeTileState(
            hasPermissions = true,
            isEnabled = true,
            activeZoneCount = 2
        )
        assertEquals(Tile.STATE_ACTIVE, activeZones.state)
        assertEquals("Active (2)", activeZones.subtitle)

        val paused = SiferTileService.computeTileState(
            hasPermissions = true,
            isEnabled = false,
            activeZoneCount = 0
        )
        assertEquals(Tile.STATE_INACTIVE, paused.state)
        assertEquals("Paused", paused.subtitle)
    }
}