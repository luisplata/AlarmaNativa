package com.bellseboss.alarma.data

import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerCodecTest {

    private val alarm = Trigger(
        id = "a1",
        kind = TriggerKind.ALARM,
        label = "Despertar",
        enabled = true,
        hour = 7,
        minute = 30,
    )

    private val timer = Trigger(
        id = "t1",
        kind = TriggerKind.TIMER,
        label = "Té",
        enabled = true,
        durationSeconds = 300,
        endsAtEpochMs = 1_800_000_000_000,
    )

    @Test
    fun `empty list encodes to empty string and decodes back to an empty list`() {
        assertEquals("", TriggerCodec.encode(emptyList()))
        assertTrue(TriggerCodec.decode("").isEmpty())
    }

    @Test
    fun `alarm record uses the documented field order`() {
        assertEquals("a1|ALARM|true|7|30|||Despertar|DAILY||", TriggerCodec.encode(listOf(alarm)))
    }

    @Test
    fun `timer record uses the documented field order`() {
        assertEquals("t1|TIMER|true|||300|1800000000000|T%C3%A9|DAILY||", TriggerCodec.encode(listOf(timer)))
    }

    @Test
    fun `round trips alarms and timers`() {
        val triggers = listOf(
            alarm,
            timer,
            alarm.copy(id = "a2", enabled = false, label = ""),
            timer.copy(id = "t2", endsAtEpochMs = null),
        )

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `round trips special characters in labels`() {
        val labels = listOf(
            "Despertar | mañana\npronto",
            "100% & = ?",
            "  espacios  ",
            "Emoji ⏰ y ñandú",
        )
        val triggers = labels.mapIndexed { index, label -> alarm.copy(id = "a$index", label = label) }

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `disabled alarm and timer without endsAt round trip`() {
        val triggers = listOf(alarm.copy(enabled = false), timer.copy(endsAtEpochMs = null))

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `invalid lines are dropped while valid ones survive`() {
        val valid = TriggerCodec.encode(listOf(alarm))
        val raw = listOf(
            "basura",
            "|ALARM|true|7|30|||sin id",
            "x1|ALARM|true|24|30|||hora inválida",
            "x2|ALARM|true|7|75|||minuto inválido",
            "x3|ALARM|maybe|7|30|||enabled inválido",
            "x4|CRON|true|7|30|||kind inválido",
            "x5|ALARM|true|7|||etiqueta",
            "x6|ALARM|true|7|30|||a|b",
            "x7|TIMER|true|||0||duración cero",
            "x8|TIMER|true|||86401||duración excesiva",
            "x9|ALARM|true|7|30|||${"a".repeat(61)}",
            "x10|ALARM|true|abc|30|||hora no numérica",
            "x11|TIMER|true|||300|pronto|endsAt no numérico",
            "x12|ALARM|true|7|30|||%ZZ",
            valid,
        ).joinToString("\n")

        assertEquals(listOf(alarm), TriggerCodec.decode(raw))
    }

    @Test
    fun `alarm ignores timer fields and timer ignores alarm fields on decode`() {
        assertEquals(
            listOf(alarm),
            TriggerCodec.decode("a1|ALARM|true|7|30|999|12345|Despertar|DAILY||"),
        )
        assertEquals(
            listOf(timer),
            TriggerCodec.decode("t1|TIMER|true|7|30|300|1800000000000|T%C3%A9|DAILY||"),
        )
    }

    @Test
    fun `decode ignores a trailing newline`() {
        val raw = TriggerCodec.encode(listOf(alarm, timer)) + "\n"

        assertEquals(listOf(alarm, timer), TriggerCodec.decode(raw))
    }

    @Test
    fun `round trips alarms with every repeat type, snooze and handled occurrence`() {
        val triggers = listOf(
            alarm.copy(
                snoozedUntilEpochMs = 1_800_000_060_000,
                lastHandledOccurrenceEpochMs = 1_800_000_000_000,
            ),
            alarm.copy(
                id = "a2",
                repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
                snoozedUntilEpochMs = 1_800_000_060_000,
            ),
            alarm.copy(id = "a3", repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31))),
            alarm.copy(
                id = "a4",
                enabled = false,
                repeat = AlarmRepeat.EveryNDays(5, LocalDate.of(2026, 3, 10)),
                lastHandledOccurrenceEpochMs = 1_800_000_000_000,
            ),
            timer,
        )

        assertEquals(triggers, TriggerCodec.decode(TriggerCodec.encode(triggers)))
    }

    @Test
    fun `legacy eight field alarm lines decode as daily with null state`() {
        assertEquals(
            listOf(alarm),
            TriggerCodec.decode("a1|ALARM|true|7|30|||Despertar"),
        )
    }

    @Test
    fun `legacy timer lines decode unchanged`() {
        assertEquals(
            listOf(timer),
            TriggerCodec.decode("t1|TIMER|true|||300|1800000000000|T%C3%A9"),
        )
    }

    @Test
    fun `weekdays mask round trips with monday lowest bit`() {
        val mondayWednesdayFriday = alarm.copy(
            repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
        )
        assertEquals(
            "a1|ALARM|true|7|30|||Despertar|WEEKDAYS:21||",
            TriggerCodec.encode(listOf(mondayWednesdayFriday)),
        )
        assertEquals(
            listOf(mondayWednesdayFriday),
            TriggerCodec.decode(TriggerCodec.encode(listOf(mondayWednesdayFriday))),
        )

        val sunday = alarm.copy(repeat = AlarmRepeat.Weekdays(setOf(DayOfWeek.SUNDAY)))
        assertEquals(
            "a1|ALARM|true|7|30|||Despertar|WEEKDAYS:64||",
            TriggerCodec.encode(listOf(sunday)),
        )
        assertEquals(
            listOf(sunday),
            TriggerCodec.decode("a1|ALARM|true|7|30|||Despertar|WEEKDAYS:64||"),
        )
    }

    @Test
    fun `seven weekdays decode as daily`() {
        assertEquals(
            listOf(alarm),
            TriggerCodec.decode("a1|ALARM|true|7|30|||Despertar|WEEKDAYS:127||"),
        )
        assertEquals(
            "a1|ALARM|true|7|30|||Despertar|DAILY||",
            TriggerCodec.encode(listOf(alarm.copy(repeat = AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS)))),
        )
    }

    @Test
    fun `every n days round trips number and anchor epoch day`() {
        val everyNDays = alarm.copy(repeat = AlarmRepeat.EveryNDays(5, LocalDate.of(2026, 3, 10)))
        assertEquals(
            "a1|ALARM|true|7|30|||Despertar|EVERY_N:5:20522||",
            TriggerCodec.encode(listOf(everyNDays)),
        )
        assertEquals(
            listOf(everyNDays),
            TriggerCodec.decode(TriggerCodec.encode(listOf(everyNDays))),
        )
    }

    @Test
    fun `invalid repeat tokens drop only that line`() {
        val tokens = listOf(
            "",
            "FOO",
            "DAILY:1",
            "WEEKDAYS",
            "WEEKDAYS:",
            "WEEKDAYS:0",
            "WEEKDAYS:128",
            "WEEKDAYS:abc",
            "WEEKDAYS:21:1",
            "DATE",
            "DATE:",
            "DATE:abc",
            "DATE:999999999999999",
            "EVERY_N:1:20522",
            "EVERY_N:366:20522",
            "EVERY_N:5",
            "EVERY_N:5:",
            "EVERY_N:5:abc",
            "EVERY_N:5:999999999999999",
        ).map { token -> "x|ALARM|true|7|30|||etiqueta|$token||" }
        val raw = (tokens + TriggerCodec.encode(listOf(alarm))).joinToString("\n")

        assertEquals(listOf(alarm), TriggerCodec.decode(raw))
    }

    @Test
    fun `invalid per-fire numbers drop only that line`() {
        val withPerFire = alarm.copy(
            snoozedUntilEpochMs = 1_800_000_060_000,
            lastHandledOccurrenceEpochMs = 1_800_000_000_000,
        )
        val raw = listOf(
            "x1|ALARM|true|7|30|||etiqueta|DAILY|pronto|",
            "x2|ALARM|true|7|30|||etiqueta|DAILY||pronto",
            "x3|ALARM|true|7|30|||etiqueta|DAILY|1.5|",
            TriggerCodec.encode(listOf(withPerFire)),
        ).joinToString("\n")

        assertEquals(listOf(withPerFire), TriggerCodec.decode(raw))
    }

    @Test
    fun `past date alarms decode (structural)`() {
        val pastDate = alarm.copy(repeat = AlarmRepeat.Date(LocalDate.of(2020, 1, 1)))

        assertEquals(
            listOf(pastDate),
            TriggerCodec.decode(TriggerCodec.encode(listOf(pastDate))),
        )
        assertEquals(
            pastDate,
            TriggerCodec.decode("a1|ALARM|true|7|30|||Despertar|DATE:18262||").single(),
        )
    }

    @Test
    fun `timers ignore repeat and per-fire fields`() {
        assertEquals(
            listOf(timer),
            TriggerCodec.decode("t1|TIMER|true|||300|1800000000000|T%C3%A9|WEEKDAYS:0|pronto|x"),
        )
        assertEquals(
            listOf(timer),
            TriggerCodec.decode("t1|TIMER|true|||300|1800000000000|T%C3%A9|DATE:abc||"),
        )
        val decoratedTimer = timer.copy(
            repeat = AlarmRepeat.Date(LocalDate.of(2030, 1, 1)),
            snoozedUntilEpochMs = 1_800_000_060_000,
            lastHandledOccurrenceEpochMs = 1_800_000_000_000,
        )
        assertEquals(
            "t1|TIMER|true|||300|1800000000000|T%C3%A9|DAILY||",
            TriggerCodec.encode(listOf(decoratedTimer)),
        )
    }
}
