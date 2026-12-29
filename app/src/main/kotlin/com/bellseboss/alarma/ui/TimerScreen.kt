package com.bellseboss.alarma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bellseboss.alarma.R
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.alarm.TriggerMath
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme
import kotlinx.coroutines.delay

/** Duraciones rápidas ofrecidas como atajos, en minutos. */
private val PRESET_MINUTES = listOf(1, 5, 10, 15, 30, 60)

/** Dígitos máximos aceptados en el campo de minutos (la duración máxima son 1440 minutos). */
private const val MAX_MINUTES_DIGITS = 4

/** Dígitos máximos aceptados en el campo de segundos. */
private const val MAX_SECONDS_DIGITS = 3

/**
 * Pestaña del temporalizador. Si hay un temporalizador activo muestra su cuenta regresiva y el
 * botón para cancelarlo; si no, ofrece duraciones rápidas, minutos y segundos a mano, una
 * etiqueta opcional y el botón para iniciarlo. Si el activo está en [unschedulableIds] (el
 * sistema no aceptó programarlo) muestra el aviso de que no va a sonar.
 *
 * Es un composable sin estado propio más allá del formulario: el temporalizador activo, el
 * error de validación y las acciones los maneja [AppViewModel]. El temporalizador es el mismo
 * [Trigger] que las alarmas (kind `TIMER`) y usa el mismo disparo exacto, timbre y pantalla de
 * timbre; esta pantalla sólo muestra la cuenta regresiva y lo crea o cancela.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimerScreen(
    activeTimer: Trigger?,
    error: String?,
    unschedulableIds: Set<String>,
    onStartTimer: (durationSeconds: Long, label: String) -> Unit,
    onCancelTimer: (String) -> Unit,
    onSelectTab: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(title = { Text(stringResource(R.string.app_name)) })
                HomeTabs(selectedTab = HomeTab.TIMER, onSelectTab = onSelectTab)
            }
        },
    ) { innerPadding ->
        if (activeTimer != null) {
            ActiveTimer(
                timer = activeTimer,
                unschedulable = activeTimer.id in unschedulableIds,
                onCancel = { onCancelTimer(activeTimer.id) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            )
        } else {
            TimerSetup(
                error = error,
                onStart = onStartTimer,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }
    }
}

/**
 * Cuenta regresiva del temporalizador activo: etiqueta, tiempo restante y botón para cancelar.
 *
 * El texto se recalcula una vez por segundo con [produceState], sólo mientras la pantalla está
 * compuesta y visible (`repeatOnLifecycle` hasta `STARTED`). Al pasar la app a segundo plano el
 * conteo se pausa y al volver se recalcula desde el reloj: la cuenta es cosmética y no hace
 * trabajo de fondo; el disparo real lo hace la alarma exacta ya programada.
 */
@Composable
private fun ActiveTimer(
    timer: Trigger,
    unschedulable: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val endsAtEpochMs = timer.endsAtEpochMs ?: 0L
    val lifecycleOwner = LocalLifecycleOwner.current
    val remainingText by produceState(
        TriggerMath.formatCountdown(endsAtEpochMs, System.currentTimeMillis()),
        timer.id,
        endsAtEpochMs,
        lifecycleOwner,
    ) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                val remaining = TriggerMath.remainingMs(endsAtEpochMs, now)
                value = TriggerMath.formatCountdown(endsAtEpochMs, now)
                if (remaining == 0L) break
                // Duerme justo hasta que cambia el segundo mostrado (redondeo hacia arriba).
                delay(((remaining - 1L) % 1_000L) + 1L)
            }
        }
    }
    val defaultLabel = stringResource(R.string.timer_default_label)
    val label = timer.label.ifBlank { defaultLabel }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = remainingText,
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (unschedulable) {
            // El temporalizador sigue activo en la app pero el sistema no lo programó: avisar
            // que no va a sonar (la acción para resolverlo está en la tarjeta de permisos).
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.trigger_unschedulable_badge),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(32.dp))
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.error,
            ),
        ) {
            Text(stringResource(R.string.timer_cancel))
        }
    }
}

/**
 * Formulario para iniciar un temporalizador: atajos de duración, campos de minutos y segundos
 * (sólo dígitos), etiqueta opcional, error de validación y botón "Iniciar". Tocar un atajo
 * completa los campos; "Iniciar" envía la duración total en segundos y la etiqueta al
 * ViewModel, que valida y persiste.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TimerSetup(
    error: String?,
    onStart: (durationSeconds: Long, label: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var minutesText by rememberSaveable { mutableStateOf("") }
    var secondsText by rememberSaveable { mutableStateOf("") }
    var label by rememberSaveable { mutableStateOf("") }
    val totalSeconds = (minutesText.toLongOrNull() ?: 0L) * 60L + (secondsText.toLongOrNull() ?: 0L)
    val start = { onStart(totalSeconds, label) }

    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.timer_presets_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val secondsEmpty = secondsText.isEmpty() || secondsText == "0"
            PRESET_MINUTES.forEach { minutes ->
                FilterChip(
                    selected = secondsEmpty && minutesText == minutes.toString(),
                    onClick = {
                        minutesText = minutes.toString()
                        secondsText = ""
                    },
                    label = {
                        Text(
                            if (minutes == 60) {
                                stringResource(R.string.timer_preset_one_hour)
                            } else {
                                stringResource(R.string.timer_preset_minutes, minutes)
                            },
                        )
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = minutesText,
                onValueChange = { input ->
                    minutesText = input.filter { it.isDigit() }.take(MAX_MINUTES_DIGITS)
                },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.timer_minutes)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
            )
            OutlinedTextField(
                value = secondsText,
                onValueChange = { input ->
                    secondsText = input.filter { it.isDigit() }.take(MAX_SECONDS_DIGITS)
                },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.timer_seconds)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { start() }),
            )
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.timer_label_field)) },
            placeholder = { Text(stringResource(R.string.timer_label_placeholder)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { start() }),
        )
        if (error != null) {
            Text(
                text = error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { start() },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.timer_start))
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun TimerScreenSetupPreview() {
    AlarmaNativaTheme {
        TimerScreen(
            activeTimer = null,
            error = null,
            unschedulableIds = emptySet(),
            onStartTimer = { _, _ -> },
            onCancelTimer = {},
            onSelectTab = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun TimerScreenErrorPreview() {
    AlarmaNativaTheme {
        TimerScreen(
            activeTimer = null,
            error = "La duración debe estar entre 1 segundo y 24 horas.",
            unschedulableIds = emptySet(),
            onStartTimer = { _, _ -> },
            onCancelTimer = {},
            onSelectTab = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun TimerScreenActivePreview() {
    AlarmaNativaTheme {
        TimerScreen(
            activeTimer = Trigger(
                id = "t1",
                kind = TriggerKind.TIMER,
                label = "Pizza",
                durationSeconds = 900,
                endsAtEpochMs = System.currentTimeMillis() + 900_000L,
            ),
            error = null,
            unschedulableIds = setOf("t1"),
            onStartTimer = { _, _ -> },
            onCancelTimer = {},
            onSelectTab = {},
        )
    }
}
