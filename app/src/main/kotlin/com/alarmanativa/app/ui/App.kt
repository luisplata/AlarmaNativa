package com.alarmanativa.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alarmanativa.app.alarm.Trigger
import com.alarmanativa.app.alarm.TriggerKind
import com.alarmanativa.app.ui.theme.AlarmaNativaTheme

/**
 * Raíz de la UI: conecta [AppViewModel] con [AppContent]. Sin librería de navegación: el campo
 * [UiState.screen] decide qué pantalla se muestra.
 */
@Composable
fun App(viewModel: AppViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    AppContent(
        state = state,
        onAddAlarm = viewModel::startNewAlarm,
        onEditAlarm = viewModel::editAlarm,
        onToggleAlarm = viewModel::setAlarmEnabled,
        onSaveAlarm = viewModel::saveAlarm,
        onDeleteAlarm = viewModel::deleteAlarm,
        onCloseEditor = viewModel::closeEditor,
        modifier = modifier,
    )
}

/** Theme, cambio de pantalla por estado y manejo del botón Atrás. Composable sin estado propio. */
@Composable
fun AppContent(
    state: UiState,
    onAddAlarm: () -> Unit,
    onEditAlarm: (String) -> Unit,
    onToggleAlarm: (String, Boolean) -> Unit,
    onSaveAlarm: (alarmId: String?, hour: Int, minute: Int, label: String) -> Unit,
    onDeleteAlarm: (String) -> Unit,
    onCloseEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlarmaNativaTheme {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val screen = state.screen) {
                is Screen.Home -> AlarmsScreen(
                    alarms = state.triggers.filter { it.kind == TriggerKind.ALARM },
                    onAddAlarm = onAddAlarm,
                    onEditAlarm = onEditAlarm,
                    onToggleAlarm = onToggleAlarm,
                )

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
                                error = state.editError,
                                onSave = { hour, minute, label ->
                                    onSaveAlarm(screen.alarmId, hour, minute, label)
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
        onSaveAlarm = { _, _, _, _ -> },
        onDeleteAlarm = {},
        onCloseEditor = {},
    )
}
