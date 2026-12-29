package com.bellseboss.alarma.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmVolumeTest {

    @Test
    fun `curve has nine control points from 0_2 to 1_0`() {
        assertEquals(9, AlarmVolume.CURVE_GAINS.size)
        assertEquals(0.2f, AlarmVolume.CURVE_GAINS.first(), 0.0001f)
        assertEquals(1.0f, AlarmVolume.CURVE_GAINS.last(), 0.0001f)
        assertEquals(AlarmVolume.CURVE_GAINS.size, AlarmVolume.CURVE_TIMES.size)
    }

    @Test
    fun `gains increase 0_1 per step`() {
        for (i in 1 until AlarmVolume.CURVE_GAINS.size) {
            assertEquals(
                "escalón $i",
                0.1f,
                AlarmVolume.CURVE_GAINS[i] - AlarmVolume.CURVE_GAINS[i - 1],
                0.0001f,
            )
        }
        for (i in AlarmVolume.CURVE_GAINS.indices) {
            assertEquals(
                "punto $i",
                AlarmVolume.INITIAL_GAIN + AlarmVolume.STEP_GAIN * i,
                AlarmVolume.CURVE_GAINS[i],
                0.0001f,
            )
        }
    }

    @Test
    fun `times evenly spaced 0 to 1`() {
        assertEquals(9, AlarmVolume.CURVE_TIMES.size)
        assertEquals(0.0f, AlarmVolume.CURVE_TIMES.first(), 0.0001f)
        assertEquals(1.0f, AlarmVolume.CURVE_TIMES.last(), 0.0001f)
        for (i in 1 until AlarmVolume.CURVE_TIMES.size) {
            assertEquals(
                "paso $i",
                1f / (AlarmVolume.CURVE_TIMES.size - 1),
                AlarmVolume.CURVE_TIMES[i] - AlarmVolume.CURVE_TIMES[i - 1],
                0.0001f,
            )
        }
    }

    @Test
    fun `ramp lasts 80000 ms`() {
        assertEquals(80_000L, AlarmVolume.RAMP_DURATION_MS)
        assertEquals(10_000L, AlarmVolume.STEP_INTERVAL_MS)
        assertEquals(
            AlarmVolume.RAMP_DURATION_MS,
            AlarmVolume.STEP_INTERVAL_MS * (AlarmVolume.CURVE_GAINS.size - 1),
        )
    }

    @Test
    fun `gain at 0 is 0_2`() {
        assertEquals(0.2f, AlarmVolume.gainAt(0L), 0.0001f)
        assertEquals(0.2f, AlarmVolume.gainAt(-5_000L), 0.0001f)
    }

    @Test
    fun `at 9999 ms 0_2, at 10000 ms 0_3`() {
        assertEquals(0.2f, AlarmVolume.gainAt(9_999L), 0.0001f)
        assertEquals(0.3f, AlarmVolume.gainAt(10_000L), 0.0001f)
        assertEquals(0.3f, AlarmVolume.gainAt(19_999L), 0.0001f)
        assertEquals(0.4f, AlarmVolume.gainAt(20_000L), 0.0001f)
    }

    @Test
    fun `1_0 at 80000 ms`() {
        assertEquals(0.9f, AlarmVolume.gainAt(79_999L), 0.0001f)
        assertEquals(1.0f, AlarmVolume.gainAt(80_000L), 0.0001f)
        assertEquals(1.0f, AlarmVolume.gainAt(125_000L), 0.0001f)
    }

    @Test
    fun `1_0 at 200000 ms`() {
        assertEquals(1.0f, AlarmVolume.gainAt(200_000L), 0.0001f)
    }
}
