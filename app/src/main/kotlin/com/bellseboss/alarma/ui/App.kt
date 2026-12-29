package com.bellseboss.alarma.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bellseboss.alarma.R
import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme

/**
 * Raíz de la UI: conecta [AppViewModel] con [AppContent]. Sin librería de navegación: el campo
 * [UiState.screen] decide qué pantalla se muestra y [UiState.ringingId] tiene prioridad (pantalla
 * de timbre).
 *
 * [onRingingChange] avisa a la Activity cuándo hay un timbre visible, para dejar la ventana
 * sobre el bloqueo y con la pantalla encendida sólo en ese caso.
 */
@Composable
fun App(
    viewModel: AppViewModel,
    modifier: Modifier = Modifier,
    onRingingChange: (Boolean) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ringing = state.ringingId != null
    // Avisa cuando el timbre pasa a verse y cuando termina; el estado inicial (sin timbre
    // todavía derivado) no se reporta para no pisar el intent que abrió la Activity.
    var ringingSeen by remember { mutableStateOf(false) }
    LaunchedEffect(ringing) {
        if (ringing) {
            ringingSeen = true
            onRingingChange(true)
        } else if (ringingSeen) {
            ringingSeen = false
            onRingingChange(false)
        }
    }
    AppContent(
        state = state,
        onAddAlarm = viewModel::startNewAlarm,
        onEditAlarm = viewModel::editAlarm,
        onToggleAlarm = viewModel::setAlarmEnabled,
        onSaveAlarm = viewModel::saveAlarm,
        onDeleteAlarm = viewModel::deleteAlarm,
        onCloseEditor = viewModel::closeEditor,
        onSelectTab = viewModel::selectTab,
        onStartTimer = viewModel::startTimer,
        onCancelTimer = viewModel::cancelTimer,
        onDismissRinging = viewModel::dismissRinging,
        onSnoozeRinging = viewModel::snoozeRinging,
        onPermissionResult = viewModel::refresh,
        modifier = modifier,
    )
}

/**
 * Theme, cambio de pantalla por estado, overlay del timbre y manejo del botón Atrás.
 * Composable sin estado propio.
 */
@Composable
fun AppContent(
    state: UiState,
    onAddAlarm: () -> Unit,
    onEditAlarm: (String) -> Unit,
    onToggleAlarm: (String, Boolean) -> Unit,
    onSaveAlarm: (
        alarmId: String?,
        hour: Int,
        minute: Int,
        label: String,
        repeat: AlarmRepeat,
    ) -> Unit,
    onDeleteAlarm: (String) -> Unit,
    onCloseEditor: () -> Unit,
    onSelectTab: (HomeTab) -> Unit,
    onStartTimer: (durationSeconds: Long, label: String) -> Unit,
    onCancelTimer: (String) -> Unit,
    onDismissRinging: () -> Unit,
    onSnoozeRinging: () -> Unit,
    onPermissionResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlarmaNativaTheme {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ringingTrigger = state.ringingId?.let { id ->
                state.triggers.firstOrNull { it.id == id }
            }
            if (ringingTrigger != null) {
                // El timbre tapa cualquier pantalla; Atrás también detiene ("Detener").
                BackHandler(onBack = onDismissRinging)
                val isAlarm = ringingTrigger.kind == TriggerKind.ALARM
                val defaultLabel = stringResource(
                    if (ringingTrigger.kind == TriggerKind.TIMER) {
                        R.string.timer_default_label
                    } else {
                        R.string.alarms_default_label
                    },
                )
                key(ringingTrigger.id) {
                    RingingScreen(
                        label = ringingTrigger.label.ifBlank { defaultLabel },
                        isAlarm = isAlarm,
                        onDismiss = onDismissRinging,
                        onSnooze = onSnoozeRinging,
                    )
                }
            } else {
                when (val screen = state.screen) {
                    is Screen.Home -> when (screen.tab) {
                        HomeTab.ALARMS -> AlarmsScreen(
                            alarms = state.triggers.filter { it.kind == TriggerKind.ALARM },
                            permissionStatus = state.permissionStatus,
                            unschedulableIds = state.unschedulableIds,
                            onPermissionResult = onPermissionResult,
                            onAddAlarm = onAddAlarm,
                            onEditAlarm = onEditAlarm,
                            onToggleAlarm = onToggleAlarm,
                            onSelectTab = onSelectTab,
                        )

                        HomeTab.TIMER -> TimerScreen(
                            activeTimer = state.activeTimer,
                            error = state.editError,
                            unschedulableIds = state.unschedulableIds,
                            onStartTimer = onStartTimer,
                            onCancelTimer = onCancelTimer,
                            onSelectTab = onSelectTab,
                        )
                    }

                    is Screen.EditAlarm -> {
                        val existing = screen.alarmId?.let { id ->
                            state.triggers.firstOrNull { it.kind == TriggerKind.ALARM && it.id == id }
                        }
                        if (screen.alarmId == null || existing != null) {
                            BackHandler(onBack = onCloseEditor)
                            key(screen.alarmId) {
                                AlarmEditScreen(
                                    alarmId = screen.alarmId,
                                    initialHour = existing?.hour ?: DEFAULT_ALARM_HOUR,
                                    initialMinute = existing?.minute ?: DEFAULT_ALARM_MINUTE,
                                    initialLabel = existing?.label.orEmpty(),
                                    initialRepeat = existing?.repeat ?: AlarmRepeat.Daily,
                                    error = state.editError,
                                    onSave = { hour, minute, label, repeat ->
                                        onSaveAlarm(screen.alarmId, hour, minute, label, repeat)
                                    },
                                    onBack = onCloseEditor,
                                    onDelete = existing?.let { alarm -> { onDeleteAlarm(alarm.id) } },
                                )
                            }
                        } else {
                            // La alarma a editar ya no está en el store: volver al inicio.
                            LaunchedEffect(screen.alarmId) { onCloseEditor() }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AppPreview() {
    AppContent(
        state = UiState(
            triggers = listOf(
                Trigger(id = "1", kind = TriggerKind.ALARM, hour = 7, minute = 30, label = "Levantarme"),
                Trigger(id = "2", kind = TriggerKind.ALARM, hour = 9, minute = 0, enabled = false),
            ),
        ),
        onAddAlarm = {},
        onEditAlarm = {},
        onToggleAlarm = { _, _ -> },
        onSaveAlarm = { _, _, _, _, _ -> },
        onDeleteAlarm = {},
        onCloseEditor = {},
        onSelectTab = {},
        onStartTimer = { _, _ -> },
        onCancelTimer = {},
        onDismissRinging = {},
        onSnoozeRinging = {},
        onPermissionResult = {},
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AppTimerPreview() {
    val timer = Trigger(
        id = "t1",
        kind = TriggerKind.TIMER,
        label = "Pizza",
        durationSeconds = 900,
        endsAtEpochMs = System.currentTimeMillis() + 900_000L,
    )
    AppContent(
        state = UiState(
            triggers = listOf(timer),
            screen = Screen.Home(HomeTab.TIMER),
            activeTimer = timer,
        ),
        onAddAlarm = {},
        onEditAlarm = {},
        onToggleAlarm = { _, _ -> },
        onSaveAlarm = { _, _, _, _, _ -> },
        onDeleteAlarm = {},
        onCloseEditor = {},
        onSelectTab = {},
        onStartTimer = { _, _ -> },
        onCancelTimer = {},
        onDismissRinging = {},
        onSnoozeRinging = {},
        onPermissionResult = {},
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AppRingingPreview() {
    AppContent(
        state = UiState(
            triggers = listOf(
                Trigger(id = "1", kind = TriggerKind.ALARM, hour = 7, minute = 30, label = "Levantarme"),
            ),
            ringingId = "1",
        ),
        onAddAlarm = {},
        onEditAlarm = {},
        onToggleAlarm = { _, _ -> },
        onSaveAlarm = { _, _, _, _, _ -> },
        onDeleteAlarm = {},
        onCloseEditor = {},
        onSelectTab = {},
        onStartTimer = { _, _ -> },
        onCancelTimer = {},
        onDismissRinging = {},
        onSnoozeRinging = {},
        onPermissionResult = {},
    )
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AppRingingTimerPreview() {
    AppContent(
        state = UiState(
            triggers = listOf(
                Trigger(id = "t1", kind = TriggerKind.TIMER, durationSeconds = 300, label = "Pizza"),
            ),
            ringingId = "t1",
        ),
        onAddAlarm = {},
        onEditAlarm = {},
        onToggleAlarm = { _, _ -> },
        onSaveAlarm = { _, _, _, _, _ -> },
        onDeleteAlarm = {},
        onCloseEditor = {},
        onSelectTab = {},
        onStartTimer = { _, _ -> },
        onCancelTimer = {},
        onDismissRinging = {},
        onSnoozeRinging = {},
        onPermissionResult = {},
    )
}
