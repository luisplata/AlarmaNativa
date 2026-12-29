package com.alarmanativa.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alarmanativa.app.alarm.Trigger
import com.alarmanativa.app.alarm.TriggerCoordinator
import com.alarmanativa.app.alarm.TriggerKind
import com.alarmanativa.app.data.TriggerStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Pantalla visible de la app. No hay librería de navegación: el estado decide qué se muestra y
 * [androidx.activity.compose.BackHandler] vuelve al inicio.
 */
sealed interface Screen {
    /** Lista de alarmas. */
    data object Home : Screen

    /** Editor de alarma; [alarmId] nulo significa una alarma nueva. */
    data class EditAlarm(val alarmId: String? = null) : Screen
}

/** Estado completo de la UI, derivado del store persistido y del estado efímero del editor. */
data class UiState(
    /** Todos los triggers persistidos (alarmas y, en slices futuras, temporalizadores). */
    val triggers: List<Trigger> = emptyList(),
    val screen: Screen = Screen.Home,
    /** Mensaje de validación del editor; `null` si no hay error. */
    val editError: String? = null,
    /** Ids de triggers persistidos que el sistema no aceptó programar (sin permiso exacto o error). */
    val unschedulableIds: Set<String> = emptySet(),
)

/**
 * Único ViewModel de la app: expone [uiState] y ejecuta las acciones del usuario sobre el
 * [TriggerStore] y el [TriggerCoordinator]. No hace trabajo en segundo plano: sólo reacciona a
 * acciones puntuales y al flujo de triggers persistidos.
 */
class AppViewModel(
    private val store: TriggerStore,
    private val coordinator: TriggerCoordinator,
) : ViewModel() {

    private val screen = MutableStateFlow<Screen>(Screen.Home)
    private val editError = MutableStateFlow<String?>(null)
    private val unschedulableIds = MutableStateFlow<Set<String>>(emptySet())

    val uiState: StateFlow<UiState> = combine(
        store.triggers,
        screen,
        editError,
        unschedulableIds,
    ) { triggers, currentScreen, error, unschedulable ->
        UiState(
            triggers = triggers,
            screen = currentScreen,
            editError = error,
            unschedulableIds = unschedulable,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState(),
    )

    /** Abre el editor para una alarma nueva. */
    fun startNewAlarm() {
        editError.value = null
        screen.value = Screen.EditAlarm(alarmId = null)
    }

    /** Abre el editor para la alarma existente [id]. */
    fun editAlarm(id: String) {
        editError.value = null
        screen.value = Screen.EditAlarm(alarmId = id)
    }

    /** Cierra el editor sin guardar y vuelve a la lista. */
    fun closeEditor() {
        editError.value = null
        screen.value = Screen.Home
    }

    /**
     * Guarda una alarma nueva ([alarmId] nulo) o la edición de una existente.
     *
     * Si la validación falla no persiste nada y deja el mensaje en [UiState.editError] (la
     * pantalla queda en el editor). Si es válida, persiste el trigger, lo programa en el sistema
     * y vuelve al inicio; si el sistema no pudo programarlo, el trigger igual queda guardado y su
     * id pasa a [UiState.unschedulableIds].
     */
    fun saveAlarm(alarmId: String?, hour: Int, minute: Int, label: String) {
        viewModelScope.launch {
            val existing = alarmId?.let { id ->
                store.get(id)?.takeIf { it.kind == TriggerKind.ALARM }
            }
            if (alarmId != null && existing == null) {
                // La alarma a editar ya no existe (por ejemplo, se eliminó): no hay nada que guardar.
                editError.value = null
                screen.value = Screen.Home
                return@launch
            }
            val candidate = if (existing != null) {
                existing.copy(hour = hour, minute = minute, label = label.trim())
            } else {
                Trigger.newAlarm(hour = hour, minute = minute, label = label)
            }
            val validationError = candidate.validate()
            if (validationError != null) {
                editError.value = validationError.message
                return@launch
            }
            store.upsert(candidate)
            val scheduled = coordinator.apply(candidate)
            unschedulableIds.update { ids ->
                if (scheduled) ids - candidate.id else ids + candidate.id
            }
            editError.value = null
            screen.value = Screen.Home
        }
    }

    /** Activa o desactiva una alarma; persiste el cambio y registra o cancela su disparo. */
    fun setAlarmEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            store.setEnabled(id, enabled)
            val updated = store.get(id) ?: return@launch
            val scheduled = coordinator.apply(updated)
            unschedulableIds.update { ids -> if (scheduled) ids - id else ids + id }
        }
    }

    /** Elimina una alarma y cancela su disparo pendiente. */
    fun deleteAlarm(id: String) {
        viewModelScope.launch {
            val existing = store.get(id) ?: return@launch
            store.delete(id)
            coordinator.apply(existing.copy(enabled = false))
            unschedulableIds.update { it - id }
            if (screen.value == Screen.EditAlarm(alarmId = id)) {
                editError.value = null
                screen.value = Screen.Home
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
