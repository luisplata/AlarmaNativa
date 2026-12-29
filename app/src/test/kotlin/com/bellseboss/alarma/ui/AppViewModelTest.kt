package com.bellseboss.alarma.ui

import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.AlarmScheduler
import com.bellseboss.alarma.alarm.PermissionChecker
import com.bellseboss.alarma.alarm.PermissionStatus
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerCoordinator
import com.bellseboss.alarma.alarm.TriggerError
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.data.TriggerStore
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {

    private val buenosAires = ZoneId.of("America/Argentina/Buenos_Aires")

    /** 10:00 del 2026-03-10 en Buenos Aires (UTC-3). */
    private val now = Instant.parse("2026-03-10T13:00:00Z")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun coordinatorOf(
        store: TriggerStore,
        scheduler: RecordingScheduler,
        now: Instant = this.now,
        zone: ZoneId = buenosAires,
    ): TriggerCoordinator =
        TriggerCoordinator(store, scheduler, clock = { now }, zone = { zone })

    private fun TestScope.newViewModel(
        store: TriggerStore,
        scheduler: RecordingScheduler,
        permissionChecker: PermissionChecker = FakePermissionChecker(),
        onDismissRinging: (String) -> Unit = {},
        onSnoozeRinging: (String) -> Unit = {},
        clock: () -> Instant = { now },
        zone: () -> ZoneId = { buenosAires },
    ): AppViewModel {
        val coordinator = TriggerCoordinator(store, scheduler, clock = clock, zone = zone)
        val viewModel = AppViewModel(
            store,
            coordinator,
            permissionChecker,
            onDismissRinging,
            onSnoozeRinging,
            clock,
            zone,
        )
        // Mantiene suscripto uiState (StateFlow con WhileSubscribed) durante todo el test.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect { } }
        return viewModel
    }

    /** Instante local en Buenos Aires (UTC-3, sin horario de verano) para los tests de repetición. */
    private fun atLocal(year: Int, month: Int, day: Int, hour: Int, minute: Int): Instant =
        LocalDate.of(year, month, day)
            .atTime(hour, minute)
            .atZone(buenosAires)
            .toInstant()

    // ---- estado inicial y navegación ----

    @Test
    fun `starts on home with every persisted trigger`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300)
        val viewModel = newViewModel(InMemoryTriggerStore(listOf(alarm, timer)), RecordingScheduler())
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(alarm, timer), state.triggers)
        assertEquals(Screen.Home(HomeTab.ALARMS), state.screen)
        assertNull(state.editError)
        assertTrue(state.unschedulableIds.isEmpty())
    }

    @Test
    fun `startNewAlarm opens a blank editor and editAlarm opens the existing one`() = runTest {
        val viewModel = newViewModel(InMemoryTriggerStore(), RecordingScheduler())

        viewModel.startNewAlarm()
        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)

        viewModel.editAlarm("a1")
        assertEquals(Screen.EditAlarm(alarmId = "a1"), viewModel.uiState.value.screen)
    }

    @Test
    fun `closeEditor returns home and clears the validation error`() = runTest {
        val viewModel = newViewModel(InMemoryTriggerStore(), RecordingScheduler())
        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "x".repeat(61))
        advanceUntilIdle()
        assertEquals(TriggerError.LABEL_TOO_LONG.message, viewModel.uiState.value.editError)

        viewModel.closeEditor()

        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertNull(viewModel.uiState.value.editError)
    }

    // ---- guardar alarma ----

    @Test
    fun `saveAlarm persists a new enabled alarm, schedules it and returns home`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 30, label = "  Levantarme  ")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(TriggerKind.ALARM, saved.kind)
        assertEquals(7, saved.hour)
        assertEquals(30, saved.minute)
        assertEquals("Levantarme", saved.label)
        assertTrue(saved.enabled)
        // 07:30 local ya pasó (son las 10:00) → mañana 07:30 en Buenos Aires = 10:30 UTC.
        assertEquals(
            mapOf(saved.id to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertNull(viewModel.uiState.value.editError)
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `saveAlarm accepts an empty label and stores it blank`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "   ")
        advanceUntilIdle()

        assertEquals("", store.current().single().label)
    }

    @Test
    fun `saveAlarm updates the edited alarm keeping its id and enabled state`() = runTest {
        val original = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, label = "Vieja")
        val store = InMemoryTriggerStore(listOf(original))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.saveAlarm(alarmId = "a1", hour = 8, minute = 15, label = "Nueva")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals("a1", saved.id)
        assertEquals(8, saved.hour)
        assertEquals(15, saved.minute)
        assertEquals("Nueva", saved.label)
        assertTrue(saved.enabled)
        // 08:15 local ya pasó (son las 10:00) → mañana 08:15 en Buenos Aires = 11:15 UTC.
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T11:15:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
    }

    @Test
    fun `saveAlarm of an alarm edited to a later time today schedules it for today`() = runTest {
        val original = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, label = "")
        val store = InMemoryTriggerStore(listOf(original))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.saveAlarm(alarmId = "a1", hour = 11, minute = 45, label = "")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals("a1", saved.id)
        // 11:45 local todavía no pasó (son las 10:00) → hoy 11:45 en Buenos Aires = 14:45 UTC.
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-10T14:45:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
    }

    @Test
    fun `saveAlarm of a disabled alarm keeps it disabled and only cancels its registration`() = runTest {
        val disabled = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(disabled))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.saveAlarm(alarmId = "a1", hour = 9, minute = 0, label = "")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(9, saved.hour)
        assertFalse(saved.enabled)
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
    }

    // ---- repetición ----

    @Test
    fun `saveAlarm persists new alarm with each repeat type and schedules rule's next occurrence`() =
        runTest {
            // Diaria a las 11:00: todavía no pasó (son las 10:00) → hoy 11:00 local.
            run {
                val store = InMemoryTriggerStore()
                val scheduler = RecordingScheduler()
                val viewModel = newViewModel(store, scheduler)

                viewModel.saveAlarm(null, 11, 0, "Diaria", AlarmRepeat.Daily)
                advanceUntilIdle()

                val saved = store.current().single()
                assertEquals(AlarmRepeat.Daily, saved.repeat)
                assertEquals(
                    mapOf(saved.id to atLocal(2026, 3, 10, 11, 0).toEpochMilli()),
                    scheduler.scheduled,
                )
                assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
            }
            // Lunes, miércoles y viernes a las 09:00: hoy es martes 10:00 → miércoles 09:00 local.
            run {
                val store = InMemoryTriggerStore()
                val scheduler = RecordingScheduler()
                val viewModel = newViewModel(store, scheduler)
                val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)

                viewModel.saveAlarm(null, 9, 0, "", AlarmRepeat.Weekdays(weekdays))
                advanceUntilIdle()

                val saved = store.current().single()
                assertEquals(AlarmRepeat.Weekdays(weekdays), saved.repeat)
                assertEquals(
                    mapOf(saved.id to atLocal(2026, 3, 11, 9, 0).toEpochMilli()),
                    scheduler.scheduled,
                )
                assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
            }
            // Cada 5 días a las 11:00: la hora está adelante → ancla hoy y suena hoy 11:00 local.
            run {
                val store = InMemoryTriggerStore()
                val scheduler = RecordingScheduler()
                val viewModel = newViewModel(store, scheduler)

                viewModel.saveAlarm(
                    null,
                    11,
                    0,
                    "",
                    AlarmRepeat.EveryNDays(5, LocalDate.of(2020, 1, 1)),
                )
                advanceUntilIdle()

                val saved = store.current().single()
                assertEquals(AlarmRepeat.EveryNDays(5, LocalDate.of(2026, 3, 10)), saved.repeat)
                assertEquals(
                    mapOf(saved.id to atLocal(2026, 3, 10, 11, 0).toEpochMilli()),
                    scheduler.scheduled,
                )
                assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
            }
            // Una fecha futura (12/03 a las 07:30) → ese día 07:30 local.
            run {
                val store = InMemoryTriggerStore()
                val scheduler = RecordingScheduler()
                val viewModel = newViewModel(store, scheduler)
                val date = LocalDate.of(2026, 3, 12)

                viewModel.saveAlarm(null, 7, 30, "Médico", AlarmRepeat.Date(date))
                advanceUntilIdle()

                val saved = store.current().single()
                assertEquals(AlarmRepeat.Date(date), saved.repeat)
                assertEquals(
                    mapOf(saved.id to atLocal(2026, 3, 12, 7, 30).toEpochMilli()),
                    scheduler.scheduled,
                )
                assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
            }
        }

    @Test
    fun `seven weekdays stored as daily`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.saveAlarm(null, 9, 0, "", AlarmRepeat.Weekdays(AlarmRepeat.ALL_DAYS))
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(AlarmRepeat.Daily, saved.repeat)
        // Las 09:00 ya pasaron (son las 10:00) → mañana 09:00 local.
        assertEquals(
            mapOf(saved.id to atLocal(2026, 3, 11, 9, 0).toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `anchors every n today when ahead`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.saveAlarm(null, 11, 0, "", AlarmRepeat.EveryNDays(3, LocalDate.of(2020, 1, 1)))
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(AlarmRepeat.EveryNDays(3, LocalDate.of(2026, 3, 10)), saved.repeat)
        assertEquals(
            mapOf(saved.id to atLocal(2026, 3, 10, 11, 0).toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `anchors tomorrow when passed`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        // Las 07:30 ya pasaron (son las 10:00) → ancla mañana 11/03 y suena mañana 07:30 local.
        viewModel.saveAlarm(null, 7, 30, "", AlarmRepeat.EveryNDays(4, LocalDate.of(2020, 1, 1)))
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(AlarmRepeat.EveryNDays(4, LocalDate.of(2026, 3, 11)), saved.repeat)
        assertEquals(
            mapOf(saved.id to atLocal(2026, 3, 11, 7, 30).toEpochMilli()),
            scheduler.scheduled,
        )

        // A las 10:00 en punto la hora no está estrictamente adelante → ancla mañana 11/03.
        val exactStore = InMemoryTriggerStore()
        val exactScheduler = RecordingScheduler()
        val exactViewModel = newViewModel(exactStore, exactScheduler)
        exactViewModel.saveAlarm(
            null,
            10,
            0,
            "",
            AlarmRepeat.EveryNDays(2, LocalDate.of(2020, 1, 1)),
        )
        advanceUntilIdle()

        val exactSaved = exactStore.current().single()
        assertEquals(AlarmRepeat.EveryNDays(2, LocalDate.of(2026, 3, 11)), exactSaved.repeat)
        assertEquals(
            mapOf(exactSaved.id to atLocal(2026, 3, 11, 10, 0).toEpochMilli()),
            exactScheduler.scheduled,
        )
    }

    @Test
    fun `re-anchors every n on every edit`() = runTest {
        val original = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.EveryNDays(4, LocalDate.of(2026, 1, 5)),
        )
        val store = InMemoryTriggerStore(listOf(original))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.saveAlarm("a1", 11, 0, "", AlarmRepeat.EveryNDays(4, LocalDate.of(2026, 1, 5)))
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals("a1", saved.id)
        // El ancla vieja (05/01) se reemplaza por hoy 10/03: las 11:00 están estrictamente adelante.
        assertEquals(AlarmRepeat.EveryNDays(4, LocalDate.of(2026, 3, 10)), saved.repeat)
        assertEquals(
            mapOf("a1" to atLocal(2026, 3, 10, 11, 0).toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `rejects empty weekdays without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(null, 7, 0, "", AlarmRepeat.Weekdays(emptySet()))
        advanceUntilIdle()

        assertEquals(TriggerError.NO_REPEAT_DAYS.message, viewModel.uiState.value.editError)
        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `rejects interval 1 and 366`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(null, 7, 0, "", AlarmRepeat.EveryNDays(1, LocalDate.of(2026, 3, 10)))
        advanceUntilIdle()
        assertEquals(
            TriggerError.INVALID_INTERVAL_DAYS.message,
            viewModel.uiState.value.editError,
        )

        viewModel.saveAlarm(null, 7, 0, "", AlarmRepeat.EveryNDays(366, LocalDate.of(2026, 3, 10)))
        advanceUntilIdle()
        assertEquals(
            TriggerError.INVALID_INTERVAL_DAYS.message,
            viewModel.uiState.value.editError,
        )

        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `rejects date at now and in past`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        // Hoy 10/03 a las 10:00 locales es exactamente ahora: no es estrictamente futuro.
        viewModel.saveAlarm(null, 10, 0, "", AlarmRepeat.Date(LocalDate.of(2026, 3, 10)))
        advanceUntilIdle()
        assertEquals(TriggerError.DATE_IN_PAST.message, viewModel.uiState.value.editError)

        // Ayer 09/03 a las 10:00 locales ya pasó.
        viewModel.saveAlarm(null, 10, 0, "", AlarmRepeat.Date(LocalDate.of(2026, 3, 9)))
        advanceUntilIdle()
        assertEquals(TriggerError.DATE_IN_PAST.message, viewModel.uiState.value.editError)

        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `accepts future date`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        val date = LocalDate.of(2026, 3, 12)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(null, 7, 30, "Médico", AlarmRepeat.Date(date))
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(AlarmRepeat.Date(date), saved.repeat)
        assertTrue(saved.enabled)
        assertEquals(
            mapOf(saved.id to atLocal(2026, 3, 12, 7, 30).toEpochMilli()),
            scheduler.scheduled,
        )
        assertNull(viewModel.uiState.value.editError)
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
    }

    @Test
    fun `editing a snoozed alarm clears snooze and arms next strict occurrence`() = runTest {
        val original = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = atLocal(2026, 3, 10, 10, 10).toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(original))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.saveAlarm("a1", 8, 0, "", AlarmRepeat.Daily)
        advanceUntilIdle()

        val saved = store.current().single()
        assertTrue(saved.enabled)
        assertNull(saved.snoozedUntilEpochMs)
        // Las 08:00 ya pasaron (son las 10:00): la ocurrencia de hoy queda atendida y suena mañana.
        assertEquals(atLocal(2026, 3, 10, 8, 0).toEpochMilli(), saved.lastHandledOccurrenceEpochMs)
        assertEquals(
            mapOf("a1" to atLocal(2026, 3, 11, 8, 0).toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `disabling clears snooze and cancels`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            snoozedUntilEpochMs = atLocal(2026, 3, 10, 10, 10).toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.setAlarmEnabled("a1", false)
        advanceUntilIdle()

        val saved = store.current().single()
        assertFalse(saved.enabled)
        assertNull(saved.snoozedUntilEpochMs)
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `enabling just-passed daily schedules tomorrow and reconcile within grace does not ring`() =
        runTest {
            val at0732 = atLocal(2026, 3, 10, 7, 32)
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30, enabled = false)
            val store = InMemoryTriggerStore(listOf(alarm))
            val scheduler = RecordingScheduler()
            val viewModel = newViewModel(store, scheduler, clock = { at0732 })

            viewModel.setAlarmEnabled("a1", true)
            advanceUntilIdle()

            val today = atLocal(2026, 3, 10, 7, 30).toEpochMilli()
            val tomorrow = atLocal(2026, 3, 11, 7, 30).toEpochMilli()
            assertEquals(mapOf("a1" to tomorrow), scheduler.scheduled)
            val saved = store.current().single()
            assertTrue(saved.enabled)
            assertEquals(today, saved.lastHandledOccurrenceEpochMs)

            // Reconciliación a las 07:34 (dentro de la ventana de gracia): no debe sonar ahora.
            scheduler.scheduled.clear()
            val unschedulable = coordinatorOf(
                store,
                scheduler,
                now = atLocal(2026, 3, 10, 7, 34),
            ).reconcile()

            assertTrue(unschedulable.isEmpty())
            assertEquals(mapOf("a1" to tomorrow), scheduler.scheduled)
            val afterReconcile = store.current().single()
            assertTrue(afterReconcile.enabled)
            assertEquals(today, afterReconcile.lastHandledOccurrenceEpochMs)
        }

    @Test
    fun `enabling expired date leaves disabled and not flagged`() = runTest {
        val expired = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 30,
            enabled = false,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 9)),
        )
        val store = InMemoryTriggerStore(listOf(expired))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.setAlarmEnabled("a1", true)
        advanceUntilIdle()

        val saved = store.current().single()
        assertFalse(saved.enabled)
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    // ---- validación ----

    @Test
    fun `saveAlarm rejects a label longer than 60 characters without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "x".repeat(61))
        advanceUntilIdle()

        assertEquals(TriggerError.LABEL_TOO_LONG.message, viewModel.uiState.value.editError)
        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `saveAlarm rejects an invalid minute without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 75, label = "Tarde")
        advanceUntilIdle()

        assertEquals(TriggerError.INVALID_MINUTE.message, viewModel.uiState.value.editError)
        assertEquals(Screen.EditAlarm(alarmId = null), viewModel.uiState.value.screen)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `saveAlarm rejects an invalid hour without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.saveAlarm(alarmId = null, hour = 24, minute = 0, label = "")

        assertEquals(TriggerError.INVALID_HOUR.message, viewModel.uiState.value.editError)
        assertTrue(store.current().isEmpty())
    }

    @Test
    fun `a valid save clears the previous validation error`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "x".repeat(61))
        advanceUntilIdle()
        assertEquals(TriggerError.LABEL_TOO_LONG.message, viewModel.uiState.value.editError)

        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "Corta")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.editError)
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertEquals("Corta", store.current().single().label)
    }

    @Test
    fun `saveAlarm for an alarm that no longer exists returns home without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.editAlarm("desaparecida")
        viewModel.saveAlarm(alarmId = "desaparecida", hour = 7, minute = 0, label = "Fantasma")
        advanceUntilIdle()

        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertNull(viewModel.uiState.value.editError)
        assertTrue(store.current().isEmpty())
    }

    // ---- guardado cuando el sistema no puede programar ----

    @Test
    fun `saveAlarm keeps the trigger and flags it when exact alarms are not allowed`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler(allowed = false)
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(setOf(saved.id), viewModel.uiState.value.unschedulableIds)
        assertNull(viewModel.uiState.value.editError)
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `saving a valid alarm clears its unschedulable flag`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler(allowed = false)
        val viewModel = newViewModel(store, scheduler)

        viewModel.startNewAlarm()
        viewModel.saveAlarm(alarmId = null, hour = 7, minute = 0, label = "Temprano")
        advanceUntilIdle()
        val id = store.current().single().id
        assertEquals(setOf(id), viewModel.uiState.value.unschedulableIds)

        scheduler.allowed = true
        viewModel.editAlarm(id)
        viewModel.saveAlarm(alarmId = id, hour = 8, minute = 0, label = "Temprano")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        assertEquals(
            Instant.parse("2026-03-11T11:00:00Z").toEpochMilli(),
            scheduler.scheduled[id],
        )
    }

    // ---- activar / desactivar ----

    @Test
    fun `setAlarmEnabled disables the alarm and cancels its registration`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.setAlarmEnabled("a1", false)
        advanceUntilIdle()

        assertFalse(store.current().single().enabled)
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `setAlarmEnabled enables the alarm and schedules its next fire`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.setAlarmEnabled("a1", true)
        advanceUntilIdle()

        assertTrue(store.current().single().enabled)
        // 07:00 local ya pasó → mañana 07:00 en Buenos Aires = 10:00 UTC.
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `setAlarmEnabled flags the alarm when the system cannot schedule it`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, enabled = false)
        val store = InMemoryTriggerStore(listOf(alarm))
        val viewModel = newViewModel(store, RecordingScheduler(allowed = false))

        viewModel.setAlarmEnabled("a1", true)
        advanceUntilIdle()

        assertTrue(store.current().single().enabled)
        assertEquals(setOf("a1"), viewModel.uiState.value.unschedulableIds)
    }

    @Test
    fun `setAlarmEnabled ignores an unknown id`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.setAlarmEnabled("no-existe", true)
        advanceUntilIdle()

        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    // ---- eliminar ----

    @Test
    fun `deleteAlarm removes the alarm, cancels its registration and leaves its editor`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.editAlarm("a1")
        viewModel.deleteAlarm("a1")
        advanceUntilIdle()

        assertTrue(store.current().isEmpty())
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `deleteAlarm keeps the editor open when another alarm is being edited`() = runTest {
        val first = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val second = Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 8, minute = 0)
        val store = InMemoryTriggerStore(listOf(first, second))
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.editAlarm("a1")
        viewModel.deleteAlarm("a2")
        advanceUntilIdle()

        assertEquals(listOf(first), store.current())
        assertEquals(Screen.EditAlarm(alarmId = "a1"), viewModel.uiState.value.screen)
    }

    // ---- timbre (ring / Detener / posponer) ----

    @Test
    fun `ring shows the ringing screen for an enabled trigger`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, label = "Levantarme")
        val viewModel = newViewModel(InMemoryTriggerStore(listOf(alarm)), RecordingScheduler())

        viewModel.ring("a1")
        advanceUntilIdle()

        assertEquals("a1", viewModel.uiState.value.ringingId)
        assertEquals(listOf(alarm), viewModel.uiState.value.triggers)
    }

    @Test
    fun `ring ignores unknown or disabled triggers`() = runTest {
        val disabled = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0, enabled = false)
        val viewModel = newViewModel(InMemoryTriggerStore(listOf(disabled)), RecordingScheduler())

        viewModel.ring("a1")
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.ringingId)

        viewModel.ring("no-existe")
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.ringingId)
    }

    @Test
    fun `ringing ends when dismissed outside UI`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        // Simula "Detener" desde la notificación: RingingService delega en el coordinador.
        coordinatorOf(store, scheduler).dismiss("a1")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(
            Instant.parse("2026-03-10T10:00:00Z").toEpochMilli(), // hoy 07:00 local, atendida
            stored.lastHandledOccurrenceEpochMs,
        )
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()), // mañana 07:00
            scheduler.scheduled,
        )
    }

    @Test
    fun `ringing ends when snoozed outside UI`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        // Simula "Posponer 10 min" desde la notificación: RingingService delega en el coordinador.
        coordinatorOf(store, scheduler).snooze("a1")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(now.toEpochMilli() + 600_000, stored.snoozedUntilEpochMs)
        assertEquals(mapOf("a1" to now.toEpochMilli() + 600_000), scheduler.scheduled)
    }

    @Test
    fun `ringing ends when ringing timer deleted outside UI`() = runTest {
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("t1")
        advanceUntilIdle()
        assertEquals("t1", viewModel.uiState.value.ringingId)

        coordinatorOf(store, scheduler).dismiss("t1")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.ringingId)
        assertTrue(store.current().isEmpty())
    }

    @Test
    fun `a dismissed ring does not come back when the same alarm is enabled again`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        coordinatorOf(store, scheduler).dismiss("a1")
        advanceUntilIdle()
        viewModel.setAlarmEnabled("a1", true)
        advanceUntilIdle()

        assertTrue(store.current().single().enabled)
        assertNull(viewModel.uiState.value.ringingId)
    }

    @Test
    fun `dismissRinging requests service, closes screen, keeps daily alarm enabled armed tomorrow`() =
        runTest {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
            val store = InMemoryTriggerStore(listOf(alarm))
            val scheduler = RecordingScheduler()
            val requestedDismissals = mutableListOf<String>()
            val viewModel = newViewModel(
                store = store,
                scheduler = scheduler,
                onDismissRinging = { id -> requestedDismissals += id },
            )
            viewModel.ring("a1")
            advanceUntilIdle()

            viewModel.dismissRinging()
            advanceUntilIdle()

            assertEquals(listOf("a1"), requestedDismissals)
            assertNull(viewModel.uiState.value.ringingId)
            val stored = store.current().single()
            assertTrue(stored.enabled)
            assertNull(stored.snoozedUntilEpochMs)
            assertEquals(
                Instant.parse("2026-03-10T10:00:00Z").toEpochMilli(), // hoy 07:00 local, atendida
                stored.lastHandledOccurrenceEpochMs,
            )
            assertEquals(
                mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()), // mañana 07:00
                scheduler.scheduled,
            )
            assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        }

    @Test
    fun `dismissRinging clears snooze`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            snoozedUntilEpochMs = now.toEpochMilli(),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        viewModel.dismissRinging()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `dismissRinging disables date alarm`() = runTest {
        val alarm = Trigger(
            id = "a1",
            kind = TriggerKind.ALARM,
            hour = 7,
            minute = 0,
            repeat = AlarmRepeat.Date(LocalDate.of(2026, 3, 10)),
        )
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        viewModel.dismissRinging()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertFalse(stored.enabled)
        assertNull(stored.snoozedUntilEpochMs)
        assertEquals(listOf("a1"), scheduler.cancelled)
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `dismissRinging flags alarm when re-arm fails`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)
        val requestedDismissals = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = scheduler,
            onDismissRinging = { id -> requestedDismissals += id },
        )
        viewModel.ring("a1")
        advanceUntilIdle()

        viewModel.dismissRinging()
        advanceUntilIdle()

        assertEquals(listOf("a1"), requestedDismissals)
        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(
            Instant.parse("2026-03-10T10:00:00Z").toEpochMilli(),
            stored.lastHandledOccurrenceEpochMs,
        )
        assertEquals(setOf("a1"), viewModel.uiState.value.unschedulableIds)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `dismissRinging removes a ringing timer`() = runTest {
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val requestedDismissals = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = scheduler,
            onDismissRinging = { id -> requestedDismissals += id },
        )
        viewModel.ring("t1")
        advanceUntilIdle()
        assertEquals("t1", viewModel.uiState.value.ringingId)

        viewModel.dismissRinging()
        advanceUntilIdle()

        assertEquals(listOf("t1"), requestedDismissals)
        assertNull(viewModel.uiState.value.ringingId)
        assertTrue(store.current().isEmpty())
        assertEquals(listOf("t1"), scheduler.cancelled)
    }

    @Test
    fun `dismissRinging without an active ring does nothing`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val requestedDismissals = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = RecordingScheduler(),
            onDismissRinging = { id -> requestedDismissals += id },
        )

        viewModel.dismissRinging()
        advanceUntilIdle()

        assertTrue(requestedDismissals.isEmpty())
        assertEquals(listOf(alarm), store.current())
    }

    @Test
    fun `dismissRinging twice only acts once`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val requestedDismissals = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = scheduler,
            onDismissRinging = { id -> requestedDismissals += id },
        )
        viewModel.ring("a1")
        advanceUntilIdle()

        viewModel.dismissRinging()
        viewModel.dismissRinging()
        advanceUntilIdle()

        assertEquals(listOf("a1"), requestedDismissals)
        assertNull(viewModel.uiState.value.ringingId)
        assertEquals(
            mapOf("a1" to Instant.parse("2026-03-11T10:00:00Z").toEpochMilli()),
            scheduler.scheduled,
        )
    }

    @Test
    fun `snoozeRinging requests service, closes screen, persists now+600000 and schedules`() =
        runTest {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
            val store = InMemoryTriggerStore(listOf(alarm))
            val scheduler = RecordingScheduler()
            val requestedSnoozes = mutableListOf<String>()
            val viewModel = newViewModel(
                store = store,
                scheduler = scheduler,
                onSnoozeRinging = { id -> requestedSnoozes += id },
            )
            viewModel.ring("a1")
            advanceUntilIdle()

            viewModel.snoozeRinging()
            advanceUntilIdle()

            assertEquals(listOf("a1"), requestedSnoozes)
            assertNull(viewModel.uiState.value.ringingId)
            val stored = store.current().single()
            assertTrue(stored.enabled)
            val expectedSnooze = now.toEpochMilli() + 600_000
            assertEquals(expectedSnooze, stored.snoozedUntilEpochMs)
            assertEquals(
                Instant.parse("2026-03-10T10:00:00Z").toEpochMilli(),
                stored.lastHandledOccurrenceEpochMs,
            )
            assertEquals(mapOf("a1" to expectedSnooze), scheduler.scheduled)
            assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        }

    @Test
    fun `snoozeRinging flags when snooze scheduling fails`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)
        val requestedSnoozes = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = scheduler,
            onSnoozeRinging = { id -> requestedSnoozes += id },
        )
        viewModel.ring("a1")
        advanceUntilIdle()

        viewModel.snoozeRinging()
        advanceUntilIdle()

        assertEquals(listOf("a1"), requestedSnoozes)
        assertNull(viewModel.uiState.value.ringingId)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(now.toEpochMilli() + 600_000, stored.snoozedUntilEpochMs)
        assertEquals(setOf("a1"), viewModel.uiState.value.unschedulableIds)
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `snoozeRinging on timer is NOT_APPLICABLE`() = runTest {
        val timer = Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300)
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val requestedSnoozes = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = scheduler,
            onSnoozeRinging = { id -> requestedSnoozes += id },
        )
        viewModel.ring("t1")
        advanceUntilIdle()
        assertEquals("t1", viewModel.uiState.value.ringingId)

        viewModel.snoozeRinging()
        advanceUntilIdle()

        assertEquals(listOf("t1"), requestedSnoozes)
        assertNull(viewModel.uiState.value.ringingId)
        assertEquals(listOf(timer), store.current())
        assertTrue(scheduler.scheduled.isEmpty())
        assertTrue(scheduler.cancelled.isEmpty())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `snoozeRinging without active ring does nothing`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val requestedSnoozes = mutableListOf<String>()
        val viewModel = newViewModel(
            store = store,
            scheduler = RecordingScheduler(),
            onSnoozeRinging = { id -> requestedSnoozes += id },
        )

        viewModel.snoozeRinging()
        advanceUntilIdle()

        assertTrue(requestedSnoozes.isEmpty())
        assertEquals(listOf(alarm), store.current())
    }

    // ---- permisos ----

    @Test
    fun `permissionStatus starts from the checker and refresh rereads it`() = runTest {
        val checker = FakePermissionChecker(PermissionStatus(notificationsGranted = false))
        val viewModel = newViewModel(
            store = InMemoryTriggerStore(),
            scheduler = RecordingScheduler(),
            permissionChecker = checker,
        )
        advanceUntilIdle()
        assertEquals(
            PermissionStatus(notificationsGranted = false),
            viewModel.uiState.value.permissionStatus,
        )
        assertTrue(viewModel.uiState.value.permissionStatus.hasMissing)

        checker.status = PermissionStatus()
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(PermissionStatus(), viewModel.uiState.value.permissionStatus)
        assertFalse(viewModel.uiState.value.permissionStatus.hasMissing)
    }

    @Test
    fun `permissionStatus defaults to granted when the checker has nothing missing`() = runTest {
        val viewModel = newViewModel(InMemoryTriggerStore(), RecordingScheduler())
        advanceUntilIdle()

        assertEquals(PermissionStatus(), viewModel.uiState.value.permissionStatus)
        assertFalse(viewModel.uiState.value.permissionStatus.hasMissing)
    }

    @Test
    fun `refresh flags persisted triggers when exact alarm access is missing`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler(allowed = false)
        val checker = FakePermissionChecker(PermissionStatus(exactAlarmGranted = false))
        val viewModel = newViewModel(store, scheduler, permissionChecker = checker)

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(setOf("a1"), viewModel.uiState.value.unschedulableIds)
        val permissions = viewModel.uiState.value.permissionStatus
        assertFalse(permissions.exactAlarmGranted)
        assertTrue(permissions.hasMissing)
        // El trigger sigue persistido para reintentar cuando se conceda el permiso.
        assertEquals(listOf(alarm), store.current())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `refresh reconciles overdue timers and reschedules and clears flags when access is granted`() =
        runTest {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
            val timer = Trigger(
                id = "t1",
                kind = TriggerKind.TIMER,
                durationSeconds = 300,
                endsAtEpochMs = now.toEpochMilli() + 300_000,
            )
            // Vencido hace 400 s: fuera de la ventana de catch-up de 300 s → se completa.
            val overdue = Trigger(
                id = "t2",
                kind = TriggerKind.TIMER,
                durationSeconds = 60,
                endsAtEpochMs = now.toEpochMilli() - 400_000,
            )
            val store = InMemoryTriggerStore(listOf(alarm, timer, overdue))
            val scheduler = RecordingScheduler(allowed = false)
            val checker = FakePermissionChecker(PermissionStatus(exactAlarmGranted = false))
            val viewModel = newViewModel(store, scheduler, permissionChecker = checker)

            viewModel.refresh()
            advanceUntilIdle()

            // Sin permiso: las habilitadas quedan marcadas y el temporalizador vencido se completa.
            assertEquals(setOf("a1", "t1"), viewModel.uiState.value.unschedulableIds)
            assertEquals(listOf(alarm, timer), store.current())
            assertTrue(scheduler.scheduled.isEmpty())

            checker.status = PermissionStatus()
            scheduler.allowed = true
            viewModel.refresh()
            advanceUntilIdle()

            // 07:30 local ya pasó (son las 10:00) → mañana 07:30 en Buenos Aires = 10:30 UTC.
            assertEquals(
                mapOf(
                    "a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli(),
                    "t1" to now.toEpochMilli() + 300_000,
                ),
                scheduler.scheduled,
            )
            assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
            assertEquals(PermissionStatus(), viewModel.uiState.value.permissionStatus)
        }

    @Test
    fun `refresh reconciles on every resume even without a capability change`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(setOf("a1"), scheduler.scheduled.keys)

        scheduler.scheduled.clear()
        store.upsert(Trigger(id = "a2", kind = TriggerKind.ALARM, hour = 9, minute = 0))
        viewModel.refresh()
        advanceUntilIdle()

        // El permiso de alarmas exactas no cambió, pero cada resume reconcilia lo persistido.
        // 07:30 y 09:00 locales ya pasaron → mañana en Buenos Aires = 10:30Z y 12:00Z.
        assertEquals(
            mapOf(
                "a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli(),
                "a2" to Instant.parse("2026-03-11T12:00:00Z").toEpochMilli(),
            ),
            scheduler.scheduled,
        )
    }

    @Test
    fun `refresh schedules an alarm that passed within the grace window at now`() = runTest {
        // Son las 10:00 local; la alarma de las 09:58 pasó hace 2 minutos → suena ahora.
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 9, minute = 58)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(mapOf("a1" to now.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(alarm), store.current())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `refresh catches up a timer that ended within the grace window`() = runTest {
        // Venció hace 2 minutos: dentro de la ventana de catch-up → se programa para ahora.
        val timer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli() - 120_000,
        )
        val store = InMemoryTriggerStore(listOf(timer))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(mapOf("t1" to now.toEpochMilli()), scheduler.scheduled)
        assertEquals(listOf(timer), store.current())
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `refresh while an alarm is ringing does not schedule its catch-up`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 9, minute = 58)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()
        assertEquals("a1", viewModel.uiState.value.ringingId)

        viewModel.refresh()
        advanceUntilIdle()

        // Mientras suena no se reconcilia: no se programa el catch-up ni se toca el trigger.
        assertEquals(listOf(alarm), store.current())
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals("a1", viewModel.uiState.value.ringingId)
    }

    @Test
    fun `refresh while a timer is ringing does not reconcile and retries after the ring ends`() =
        runTest {
            val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 30)
            val overdueTimer = Trigger(
                id = "t1",
                kind = TriggerKind.TIMER,
                durationSeconds = 300,
                endsAtEpochMs = now.toEpochMilli() - 1_000,
            )
            val store = InMemoryTriggerStore(listOf(alarm, overdueTimer))
            val scheduler = RecordingScheduler()
            val viewModel = newViewModel(store, scheduler)
            viewModel.ring("t1")
            advanceUntilIdle()
            assertEquals("t1", viewModel.uiState.value.ringingId)

            viewModel.refresh()
            advanceUntilIdle()

            // Mientras suena no se reconcilia: el temporalizador no se completa ni se programa nada.
            assertEquals(listOf(alarm, overdueTimer), store.current())
            assertTrue(scheduler.scheduled.isEmpty())

            viewModel.dismissRinging()
            advanceUntilIdle()
            viewModel.refresh()
            advanceUntilIdle()

            // Terminado el timbre, la reconciliación pendiente programa la alarma habilitada.
            assertEquals(listOf(alarm), store.current())
            assertEquals(
                mapOf("a1" to Instant.parse("2026-03-11T10:30:00Z").toEpochMilli()),
                scheduler.scheduled,
            )
            assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        }

    @Test
    fun `refresh after dismiss within grace keeps tomorrow`() = runTest {
        // Son las 10:00 local; la alarma de las 09:58 se detuvo a tiempo (ocurrencia atendida).
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 9, minute = 58)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.ring("a1")
        advanceUntilIdle()

        viewModel.dismissRinging()
        advanceUntilIdle()
        viewModel.refresh()
        advanceUntilIdle()

        val tomorrow = Instant.parse("2026-03-11T12:58:00Z").toEpochMilli() // mañana 09:58 local
        assertEquals(mapOf("a1" to tomorrow), scheduler.scheduled)
        val stored = store.current().single()
        assertTrue(stored.enabled)
        assertEquals(
            Instant.parse("2026-03-10T12:58:00Z").toEpochMilli(), // hoy 09:58 local, atendida
            stored.lastHandledOccurrenceEpochMs,
        )
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
    }

    @Test
    fun `refresh before the ringing trigger is verified does not reconcile it away`() = runTest {
        val overdueTimer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 300,
            endsAtEpochMs = now.toEpochMilli() - 1_000,
        )
        val gate = CompletableDeferred<Unit>()
        val store = InMemoryTriggerStore(listOf(overdueTimer), getGate = gate)
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        // La Activity llama a ring() en onCreate y a refresh() en onResume, antes de que termine
        // la lectura del trigger: el timbre pedido todavía no se pudo verificar.
        viewModel.ring("t1")
        viewModel.refresh()
        advanceUntilIdle()

        assertEquals(listOf(overdueTimer), store.current())
        assertTrue(scheduler.scheduled.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("t1", viewModel.uiState.value.ringingId)
        assertEquals(listOf(overdueTimer), store.current())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    // ---- temporalizador ----

    @Test
    fun `selectTab switches between alarm and timer tabs and clears the edit error`() = runTest {
        val viewModel = newViewModel(InMemoryTriggerStore(), RecordingScheduler())
        viewModel.selectTab(HomeTab.TIMER)
        advanceUntilIdle()
        assertEquals(Screen.Home(HomeTab.TIMER), viewModel.uiState.value.screen)

        viewModel.startTimer(durationSeconds = 0, label = "Cero")
        advanceUntilIdle()
        assertEquals(TriggerError.INVALID_DURATION.message, viewModel.uiState.value.editError)

        viewModel.selectTab(HomeTab.ALARMS)
        advanceUntilIdle()

        assertEquals(Screen.Home(HomeTab.ALARMS), viewModel.uiState.value.screen)
        assertNull(viewModel.uiState.value.editError)
    }

    @Test
    fun `startTimer persists an enabled timer ending after its duration and schedules it`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.selectTab(HomeTab.TIMER)

        viewModel.startTimer(durationSeconds = 300, label = "  Té  ")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(TriggerKind.TIMER, saved.kind)
        assertEquals(300L, saved.durationSeconds)
        assertEquals("Té", saved.label)
        assertTrue(saved.enabled)
        // El coordinador calcula y persiste el vencimiento: ahora (10:00) + 5 minutos.
        val expectedEnd = now.plusSeconds(300).toEpochMilli()
        assertEquals(expectedEnd, saved.endsAtEpochMs)
        assertEquals(mapOf(saved.id to expectedEnd), scheduler.scheduled)
        assertEquals(Screen.Home(HomeTab.TIMER), viewModel.uiState.value.screen)
        assertNull(viewModel.uiState.value.editError)
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        assertEquals(saved, viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `startTimer accepts a blank label and stores it empty`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.startTimer(durationSeconds = 60, label = "   ")
        advanceUntilIdle()

        assertEquals("", store.current().single().label)
    }

    @Test
    fun `startTimer accepts the maximum duration of 24 hours`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = Trigger.MAX_DURATION_SECONDS, label = "")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(86_400L, saved.durationSeconds)
        val expectedEnd = now.plusSeconds(86_400).toEpochMilli()
        assertEquals(expectedEnd, saved.endsAtEpochMs)
        assertEquals(mapOf(saved.id to expectedEnd), scheduler.scheduled)
    }

    @Test
    fun `startTimer rejects a zero or negative duration without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = 0, label = "Cero")
        advanceUntilIdle()
        assertEquals(TriggerError.INVALID_DURATION.message, viewModel.uiState.value.editError)

        viewModel.startTimer(durationSeconds = -5, label = "Negativo")
        advanceUntilIdle()
        assertEquals(TriggerError.INVALID_DURATION.message, viewModel.uiState.value.editError)

        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
        assertNull(viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `startTimer rejects a duration longer than 24 hours without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = Trigger.MAX_DURATION_SECONDS + 1, label = "")
        advanceUntilIdle()

        assertEquals(TriggerError.INVALID_DURATION.message, viewModel.uiState.value.editError)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `startTimer rejects a label longer than 60 characters without persisting`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = 300, label = "x".repeat(61))
        advanceUntilIdle()

        assertEquals(TriggerError.LABEL_TOO_LONG.message, viewModel.uiState.value.editError)
        assertTrue(store.current().isEmpty())
        assertTrue(scheduler.scheduled.isEmpty())
    }

    @Test
    fun `a valid startTimer clears the previous validation error`() = runTest {
        val store = InMemoryTriggerStore()
        val viewModel = newViewModel(store, RecordingScheduler())

        viewModel.startTimer(durationSeconds = 0, label = "")
        advanceUntilIdle()
        assertEquals(TriggerError.INVALID_DURATION.message, viewModel.uiState.value.editError)

        viewModel.startTimer(durationSeconds = 90, label = "Arroz")
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.editError)
        assertEquals("Arroz", store.current().single().label)
    }

    @Test
    fun `startTimer keeps the timer and flags it when exact alarms are not allowed`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler(allowed = false)
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = 120, label = "")
        advanceUntilIdle()

        val saved = store.current().single()
        assertEquals(TriggerKind.TIMER, saved.kind)
        assertEquals(now.plusSeconds(120).toEpochMilli(), saved.endsAtEpochMs)
        assertEquals(setOf(saved.id), viewModel.uiState.value.unschedulableIds)
        assertNull(viewModel.uiState.value.editError)
        assertTrue(scheduler.scheduled.isEmpty())
        assertEquals(saved, viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `startTimer leaves existing alarms untouched`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.startTimer(durationSeconds = 300, label = "")
        advanceUntilIdle()

        val triggers = store.current()
        assertEquals(2, triggers.size)
        assertEquals(listOf(alarm), triggers.filter { it.kind == TriggerKind.ALARM })
        assertEquals(1, scheduler.scheduled.size)
        assertFalse(scheduler.scheduled.containsKey("a1"))
    }

    @Test
    fun `activeTimer is the enabled timer that ends first`() = runTest {
        val nowMs = now.toEpochMilli()
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val later = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 600,
            endsAtEpochMs = nowMs + 600_000,
        )
        val sooner = Trigger(
            id = "t2",
            kind = TriggerKind.TIMER,
            durationSeconds = 120,
            endsAtEpochMs = nowMs + 120_000,
        )
        val store = InMemoryTriggerStore(listOf(alarm, later, sooner))
        val viewModel = newViewModel(store, RecordingScheduler())
        advanceUntilIdle()

        assertEquals(sooner, viewModel.uiState.value.activeTimer)
        assertEquals(listOf(alarm, later, sooner), viewModel.uiState.value.triggers)

        viewModel.cancelTimer("t2")
        advanceUntilIdle()
        assertEquals(later, viewModel.uiState.value.activeTimer)

        store.delete("t1")
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `activeTimer ignores disabled timers and is null without timers`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val disabledTimer = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 60,
            enabled = false,
            endsAtEpochMs = now.toEpochMilli() + 60_000,
        )
        val viewModel = newViewModel(InMemoryTriggerStore(listOf(alarm, disabledTimer)), RecordingScheduler())
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `cancelTimer removes the timer, cancels its registration and clears its flag`() = runTest {
        val store = InMemoryTriggerStore()
        val scheduler = RecordingScheduler(allowed = false)
        val viewModel = newViewModel(store, scheduler)
        viewModel.startTimer(durationSeconds = 300, label = "Sopa")
        advanceUntilIdle()
        val id = store.current().single().id
        assertEquals(setOf(id), viewModel.uiState.value.unschedulableIds)
        assertEquals(id, viewModel.uiState.value.activeTimer?.id)

        viewModel.cancelTimer(id)
        advanceUntilIdle()

        assertTrue(store.current().isEmpty())
        assertEquals(listOf(id), scheduler.cancelled)
        assertTrue(viewModel.uiState.value.unschedulableIds.isEmpty())
        assertNull(viewModel.uiState.value.activeTimer)
    }

    @Test
    fun `cancelTimer ignores unknown ids and alarms`() = runTest {
        val alarm = Trigger(id = "a1", kind = TriggerKind.ALARM, hour = 7, minute = 0)
        val store = InMemoryTriggerStore(listOf(alarm))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)

        viewModel.cancelTimer("a1")
        viewModel.cancelTimer("no-existe")
        advanceUntilIdle()

        assertEquals(listOf(alarm), store.current())
        assertTrue(scheduler.cancelled.isEmpty())
    }

    @Test
    fun `startTimer keeps an already active timer and shows the one that ends first`() = runTest {
        val existing = Trigger(
            id = "t1",
            kind = TriggerKind.TIMER,
            durationSeconds = 600,
            endsAtEpochMs = now.toEpochMilli() + 600_000,
        )
        val store = InMemoryTriggerStore(listOf(existing))
        val scheduler = RecordingScheduler()
        val viewModel = newViewModel(store, scheduler)
        viewModel.selectTab(HomeTab.TIMER)

        viewModel.startTimer(durationSeconds = 60, label = "Nuevo")
        advanceUntilIdle()

        assertEquals(2, store.current().size)
        assertTrue(store.current().any { it.id == "t1" })
        val created = store.current().single { it.id != "t1" }
        assertEquals(
            mapOf(created.id to now.plusSeconds(60).toEpochMilli()),
            scheduler.scheduled,
        )
        // El nuevo vence a los 60 s y el existente a los 600 s: la UI muestra el nuevo.
        assertEquals(created, viewModel.uiState.value.activeTimer)
    }

    // ---- fakes ----

    private class FakePermissionChecker(
        var status: PermissionStatus = PermissionStatus(),
    ) : PermissionChecker {
        override fun current(): PermissionStatus = status
    }

    private class InMemoryTriggerStore(
        initial: List<Trigger> = emptyList(),
        private val getGate: CompletableDeferred<Unit>? = null,
    ) : TriggerStore {
        private val state = MutableStateFlow(initial)

        override val triggers: Flow<List<Trigger>> = state

        override suspend fun upsert(trigger: Trigger) {
            if (trigger.validate() != null) return
            state.update { list ->
                if (list.any { it.id == trigger.id }) {
                    list.map { if (it.id == trigger.id) trigger else it }
                } else {
                    list + trigger
                }
            }
        }

        override suspend fun delete(id: String) {
            state.update { list -> list.filterNot { it.id == id } }
        }

        override suspend fun setEnabled(id: String, enabled: Boolean) {
            state.update { list ->
                list.map { trigger ->
                    if (trigger.id == id) {
                        // Como el store real: deshabilitar limpia el posponer.
                        trigger.copy(
                            enabled = enabled,
                            snoozedUntilEpochMs = if (enabled) trigger.snoozedUntilEpochMs else null,
                        )
                    } else {
                        trigger
                    }
                }
            }
        }

        override suspend fun get(id: String): Trigger? {
            getGate?.await()
            return state.value.firstOrNull { it.id == id }
        }

        override suspend fun update(id: String, transform: (Trigger) -> Trigger): Trigger? {
            val existing = state.value.firstOrNull { it.id == id } ?: return null
            val transformed = transform(existing)
            if (transformed.id != id || transformed.validate() != null) return null
            state.update { list -> list.map { if (it.id == id) transformed else it } }
            return transformed
        }

        fun current(): List<Trigger> = state.value
    }

    private class RecordingScheduler(var allowed: Boolean = true) : AlarmScheduler {
        val scheduled = mutableMapOf<String, Long>()
        val cancelled = mutableListOf<String>()

        override fun canScheduleExact(): Boolean = allowed

        override fun schedule(triggerId: String, fireAtEpochMs: Long): Boolean {
            if (!allowed) return false
            scheduled[triggerId] = fireAtEpochMs
            return true
        }

        override fun cancel(triggerId: String) {
            cancelled += triggerId
            scheduled.remove(triggerId)
        }
    }
}
