package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class VodDanmakuSourceTest {

    @Test
    fun `默认自动并兼容未知存储值`() {
        assertEquals(VodDanmakuSource.Auto, AppSettings().vodDanmakuSource)
        assertEquals(VodDanmakuSource.Auto, VodDanmakuSource.fromStorageKey(null))
        assertEquals(VodDanmakuSource.Auto, VodDanmakuSource.fromStorageKey(""))
        assertEquals(VodDanmakuSource.Auto, VodDanmakuSource.fromStorageKey("unknown"))
    }

    @Test
    fun `存储键往返一致`() {
        VodDanmakuSource.entries.forEach { source ->
            assertEquals(source, VodDanmakuSource.fromStorageKey(source.storageKey))
        }
        assertEquals(VodDanmakuSource.PublicLibrary, VodDanmakuSource.fromStorageKey("public"))
        assertEquals(VodDanmakuSource.Off, VodDanmakuSource.fromStorageKey("off"))
    }
}
