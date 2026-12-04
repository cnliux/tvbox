package com.tvbox.app.data

import com.tvbox.app.domain.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpgDiskCacheTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_700_000_000_000L

    private fun cache() = EpgDiskCache({ folder.root }) { now }

    private val programs = mapOf(
        "CCTV-1" to listOf(
            EpgProgram("新闻联播", now, now + 1_800_000L),
            EpgProgram("天气预报", now + 1_800_000L, now + 1_860_000L),
        ),
        "CCTV-2" to listOf(EpgProgram("经济与生活", now, now + 3_000_000L)),
    )

    @Test
    fun roundTripPreservesProgramsTimestampAndUrl() {
        cache().save("https://e/x.xml", "Asia/Shanghai", programs, now - 5_000L)
        val snapshot = cache().load("https://e/x.xml", "Asia/Shanghai")
        assertEquals(now - 5_000L, snapshot?.fetchedAtMs)
        assertEquals(programs, snapshot?.programs)
        assertEquals("https://e/x.xml", snapshot?.usedUrl)
    }

    @Test
    fun urlOrTimezoneMismatchIsTreatedAsMiss() {
        cache().save("https://e/x.xml", "Asia/Shanghai", programs, now - 1L)
        assertNull(cache().load("https://e/other.xml", "Asia/Shanghai"))
        assertNull(cache().load("https://e/x.xml", "UTC"))
    }

    @Test
    fun olderThanMaxAgeIsTreatedAsMiss() {
        cache().save("u", "", programs, now - EpgDiskCache.MAX_AGE_MS - 1)
        assertNull("超过 24 小时的节目单已无意义，不得命中", cache().load("u", ""))
        cache().save("u", "", programs, now - EpgDiskCache.MAX_AGE_MS + 1)
        assertEquals("边界内仍应命中", programs, cache().load("u", "")?.programs)
    }

    @Test
    fun emptyProgramsAreNeverCached() {
        cache().save("u", "", emptyMap(), now)
        assertNull(cache().load("u", ""))
    }

    @Test
    fun missingFileIsMissAndSaveOverwritesPreviousEntry() {
        assertNull(cache().load("u", ""))
        cache().save("u", "", programs, now - 1L)
        val replacement = mapOf("CCTV-1" to listOf(EpgProgram("焦点访谈", now, now + 600_000L)))
        cache().save("u", "", replacement, now - 2L)
        assertEquals(replacement, cache().load("u", "")?.programs)
    }
}
