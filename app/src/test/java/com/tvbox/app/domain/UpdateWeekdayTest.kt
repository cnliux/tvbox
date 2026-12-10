package com.tvbox.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class UpdateWeekdayTest {

    /** 构造默认时区下某个「周几 12:00」的 epoch ms（周一基 0..6）。 */
    private fun epochMsAtWeekday(bucket: Int): Long {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.MAY)
            set(Calendar.DAY_OF_MONTH, 4) // 2026-05-04 是周一
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Calendar.DAY_OF_WEEK: 周日=1；周一基 bucket → 周日基 = (bucket + 1) % 7 + 1
        calendar.set(Calendar.DAY_OF_WEEK, (bucket + 1) % 7 + 1)
        return calendar.timeInMillis
    }

    @Test
    fun weekBucketMatchesCalendarConvention() {
        (0..6).forEach { bucket ->
            assertEquals(bucket, weekBucketOf(epochMsAtWeekday(bucket)))
        }
    }

    @Test
    fun recordAccumulatesPerBucket() {
        var counts = emptyList<Int>()
        counts = recordWeekdayObservation(counts, epochMsAtWeekday(2))
        counts = recordWeekdayObservation(counts, epochMsAtWeekday(2))
        counts = recordWeekdayObservation(counts, epochMsAtWeekday(5))
        assertEquals(7, counts.size)
        assertEquals(2, counts[2])
        assertEquals(1, counts[5])
    }

    @Test
    fun deriveNeedsMinimumObservationsAndShare() {
        assertNull(deriveUpdateWeekday(listOf(1, 0, 0, 0, 0, 0, 0))) // 单次观察不下结论
        assertEquals(2, deriveUpdateWeekday(listOf(0, 0, 2, 0, 0, 0, 0)))
        assertNull(deriveUpdateWeekday(listOf(1, 1, 1, 1, 1, 1, 1))) // 不规律
        // 3:2 占比 0.6 恰好达标
        assertEquals(0, deriveUpdateWeekday(listOf(3, 0, 2, 0, 0, 0, 0)))
    }

    @Test
    fun mergeTakesPerBucketMax() {
        val merged = mergeWeekdayCounts(
            listOf(2, 0, 1, 0, 0, 0, 0),
            listOf(1, 3, 0, 0, 0, 0, 0),
        )
        assertEquals(listOf(2, 3, 1, 0, 0, 0, 0), merged)
        assertEquals(listOf(1, 3, 0, 0, 0, 0, 0), mergeWeekdayCounts(emptyList(), listOf(1, 3, 0, 0, 0, 0, 0)))
    }

    @Test
    fun labelAndScheduleText() {
        assertEquals("每周三", weekdayLabel(2))
        val wedNoon = epochMsAtWeekday(2)
        assertEquals("今天更新", formatUpdateSchedule(listOf(0, 0, 3, 0, 0, 0, 0), nowMs = wedNoon))
        assertEquals("每周三更新", formatUpdateSchedule(listOf(0, 0, 3, 0, 0, 0, 0), nowMs = epochMsAtWeekday(4)))
        assertNull(formatUpdateSchedule(emptyList(), nowMs = wedNoon))
    }

    @Test
    fun watchHistoryScheduleLabelUsesObservations() {
        val base = WatchHistoryItem(
            movieId = 1, apiLineId = "a", apiLineName = "A", movieName = "M",
            posterUrl = "", typeName = "", remarks = "", sourceIndex = 0, sourceName = "",
            episodeIndex = 0, episodeTitle = "", episodeUrl = "", positionMs = 0,
            durationMs = 0, updatedAtEpochMs = 0,
        )
        assertNull(base.updateScheduleLabel)
        val observed = base.copy(
            updateWeekdayCounts = recordWeekdayObservation(
                recordWeekdayObservation(emptyList(), epochMsAtWeekday(3)),
                epochMsAtWeekday(3),
            ),
        )
        assertTrue(observed.updateScheduleLabel == "每周四更新" || observed.updateScheduleLabel == "今天更新")
    }
}
