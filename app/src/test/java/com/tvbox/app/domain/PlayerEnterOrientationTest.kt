package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerEnterOrientationTest {
    @Test
    fun `default keeps current behavior`() {
        assertEquals(PlayerEnterOrientation.Default, AppSettings().playerEnterOrientation)
        assertEquals(PlayerEnterOrientation.Default, PlayerEnterOrientation.fromStorageKey(null))
        assertEquals(PlayerEnterOrientation.Default, PlayerEnterOrientation.fromStorageKey(""))
        assertEquals(PlayerEnterOrientation.Default, PlayerEnterOrientation.fromStorageKey("unknown"))
    }

    @Test
    fun `all orientations round trip through storage key`() {
        PlayerEnterOrientation.entries.forEach { orientation ->
            assertEquals(orientation, PlayerEnterOrientation.fromStorageKey(orientation.storageKey))
        }
        assertEquals(PlayerEnterOrientation.Portrait, PlayerEnterOrientation.fromStorageKey("portrait"))
        assertEquals(PlayerEnterOrientation.Landscape, PlayerEnterOrientation.fromStorageKey("landscape"))
    }
}
