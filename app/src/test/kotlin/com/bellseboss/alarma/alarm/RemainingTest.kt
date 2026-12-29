package com.bellseboss.alarma.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Bordes de la cuenta regresiva del temporalizador: [TriggerMath.remainingMs],
 * [TriggerMath.formatRemaining] y [TriggerMath.formatCountdown].
 */
class RemainingTest {

    private val now = 1_700_000_000_000L

    // ---- remainingMs ----

    @Test
    fun `remaining between two instants is their difference in milliseconds`() {
        assertEquals(
            300_000L,
            TriggerMath.remainingMs(endsAtEpochMs = now + 300_000L, nowEpochMs = now),
        )
        assertEquals(1L, TriggerMath.remainingMs(endsAtEpochMs = now + 1L, nowEpochMs = now))
        assertEquals(
            86_400_000L,
            TriggerMath.remainingMs(endsAtEpochMs = now + 86_400_000L, nowEpochMs = now),
        )
    }

    @Test
    fun `remaining is zero at the end instant and after it`() {
        assertEquals(0L, TriggerMath.remainingMs(endsAtEpochMs = now, nowEpochMs = now))
        assertEquals(0L, TriggerMath.remainingMs(endsAtEpochMs = now - 1L, nowEpochMs = now))
        assertEquals(
            0L,
            TriggerMath.remainingMs(endsAtEpochMs = now - 86_400_000L, nowEpochMs = now),
        )
    }

    @Test
    fun `remaining keeps sub-second precision instead of rounding`() {
        assertEquals(999L, TriggerMath.remainingMs(endsAtEpochMs = now + 999L, nowEpochMs = now))
        assertEquals(1_001L, TriggerMath.remainingMs(endsAtEpochMs = now + 1_001L, nowEpochMs = now))
        assertEquals(1L, TriggerMath.remainingMs(endsAtEpochMs = now + 1_001L, nowEpochMs = now + 1_000L))
    }

    // ---- formatRemaining ----

    @Test
    fun `format remaining floors partial seconds`() {
        assertEquals("00:00", TriggerMath.formatRemaining(1L))
        assertEquals("00:00", TriggerMath.formatRemaining(999L))
        assertEquals("00:01", TriggerMath.formatRemaining(1_000L))
        assertEquals("00:01", TriggerMath.formatRemaining(1_999L))
    }

    @Test
    fun `format remaining crosses minute and hour boundaries exactly`() {
        assertEquals("00:59", TriggerMath.formatRemaining(59_000L))
        assertEquals("01:00", TriggerMath.formatRemaining(60_000L))
        assertEquals("59:59", TriggerMath.formatRemaining(3_599_000L))
        assertEquals("1:00:00", TriggerMath.formatRemaining(3_600_000L))
        assertEquals("23:59:59", TriggerMath.formatRemaining(86_399_000L))
        assertEquals("24:00:00", TriggerMath.formatRemaining(86_400_000L))
    }

    @Test
    fun `format remaining never shows negative time`() {
        assertEquals("00:00", TriggerMath.formatRemaining(-1L))
        assertEquals("00:00", TriggerMath.formatRemaining(-999L))
        assertEquals("00:00", TriggerMath.formatRemaining(-86_400_000L))
    }

    @Test
    fun `format remaining does not wrap hours at a full day`() {
        assertEquals("25:00:00", TriggerMath.formatRemaining(90_000_000L))
        assertEquals("1000:00:00", TriggerMath.formatRemaining(3_600_000_000L))
    }

    // ---- formatCountdown ----

    @Test
    fun `countdown shows the full duration right after a timer starts`() {
        assertEquals("05:00", TriggerMath.formatCountdown(endsAtEpochMs = now + 300_000L, nowEpochMs = now))
        assertEquals("05:00", TriggerMath.formatCountdown(endsAtEpochMs = now + 300_000L, nowEpochMs = now + 1L))
        assertEquals("05:00", TriggerMath.formatCountdown(endsAtEpochMs = now + 300_000L, nowEpochMs = now + 999L))
    }

    @Test
    fun `countdown rounds partial seconds up`() {
        assertEquals("00:01", TriggerMath.formatCountdown(endsAtEpochMs = now + 1L, nowEpochMs = now))
        assertEquals("00:01", TriggerMath.formatCountdown(endsAtEpochMs = now + 999L, nowEpochMs = now))
        assertEquals("00:01", TriggerMath.formatCountdown(endsAtEpochMs = now + 1_000L, nowEpochMs = now))
        assertEquals("00:02", TriggerMath.formatCountdown(endsAtEpochMs = now + 1_001L, nowEpochMs = now))
        assertEquals("04:59", TriggerMath.formatCountdown(endsAtEpochMs = now + 299_000L, nowEpochMs = now))
        assertEquals("04:59", TriggerMath.formatCountdown(endsAtEpochMs = now + 298_001L, nowEpochMs = now))
    }

    @Test
    fun `countdown is zero when the timer is due or overdue`() {
        assertEquals("00:00", TriggerMath.formatCountdown(endsAtEpochMs = now, nowEpochMs = now))
        assertEquals("00:00", TriggerMath.formatCountdown(endsAtEpochMs = now - 1L, nowEpochMs = now))
        assertEquals("00:00", TriggerMath.formatCountdown(endsAtEpochMs = now - 5_000L, nowEpochMs = now))
    }

    @Test
    fun `countdown shows hours from one hour and keeps the full allowed day`() {
        assertEquals("1:00:00", TriggerMath.formatCountdown(endsAtEpochMs = now + 3_600_000L, nowEpochMs = now))
        assertEquals("1:00:00", TriggerMath.formatCountdown(endsAtEpochMs = now + 3_599_001L, nowEpochMs = now))
        assertEquals(
            "24:00:00",
            TriggerMath.formatCountdown(endsAtEpochMs = now + 86_400_000L, nowEpochMs = now),
        )
    }

    @Test
    fun `countdown matches the exact remaining at each second of a five minute timer`() {
        val endsAt = now + 300_000L
        for (elapsedSeconds in 0..300) {
            val remaining = 300 - elapsedSeconds
            val expected = TriggerMath.formatRemaining(remaining * 1_000L)
            val actual = TriggerMath.formatCountdown(
                endsAtEpochMs = endsAt,
                nowEpochMs = now + elapsedSeconds * 1_000L,
            )
            assertEquals("second $elapsedSeconds", expected, actual)
        }
    }

    @Test
    fun `countdown decrements one second per second and reaches zero at the end`() {
        val endsAt = now + 10_000L
        val shown = (0..10).map { elapsedSeconds ->
            TriggerMath.formatCountdown(
                endsAtEpochMs = endsAt,
                nowEpochMs = now + elapsedSeconds * 1_000L,
            )
        }

        assertEquals(
            listOf(
                "00:10",
                "00:09",
                "00:08",
                "00:07",
                "00:06",
                "00:05",
                "00:04",
                "00:03",
                "00:02",
                "00:01",
                "00:00",
            ),
            shown,
        )
    }
}
