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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bellseboss.alarma.R
import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Hora propuesta al crear una alarma nueva. */
const val DEFAULT_ALARM_HOUR = 7

/** Minuto propuesto al crear una alarma nueva. */
const val DEFAULT_ALARM_MINUTE = 0

/** Intervalo propuesto al elegir "Cada N días" en una alarma nueva. */
private const val DEFAULT_INTERVAL_DAYS = 3

/** Límites del intervalo de "Cada N días" (los mismos que valida la repetición del trigger). */
private const val MIN_INTERVAL_DAYS = 2
private const val MAX_INTERVAL_DAYS = 365

/** Opciones de repetición del editor, en el orden en que se muestran. */
private enum class RepeatMode {
    DAILY,
    WEEKDAYS,
    EVERY_N,
    DATE,
}

/** Días de la semana en el orden en que se ofrecen (lunes a domingo) con su etiqueta corta. */
private val WEEKDAY_OPTIONS: List<Pair<DayOfWeek, Int>> = listOf(
    DayOfWeek.MONDAY to R.string.weekday_mon,
    DayOfWeek.TUESDAY to R.string.weekday_mar,
    DayOfWeek.WEDNESDAY to R.string.weekday_wed,
    DayOfWeek.THURSDAY to R.string.weekday_thu,
    DayOfWeek.FRIDAY to R.string.weekday_fri,
    DayOfWeek.SATURDAY to R.string.weekday_sat,
    DayOfWeek.SUNDAY to R.string.weekday_sun,
)

/** Etiqueta del chip de cada modo de repetición. */
private fun RepeatMode.labelRes(): Int = when (this) {
    RepeatMode.DAILY -> R.string.alarm_edit_repeat_daily
    RepeatMode.WEEKDAYS -> R.string.alarm_edit_repeat_weekdays
    RepeatMode.EVERY_N -> R.string.alarm_edit_repeat_every_n
    RepeatMode.DATE -> R.string.alarm_edit_repeat_date
}

/** Modo del editor que corresponde a la regla [repeat] de la alarma editada. */
private fun repeatModeOf(repeat: AlarmRepeat): RepeatMode = when (repeat) {
    AlarmRepeat.Daily -> RepeatMode.DAILY
    is AlarmRepeat.Weekdays -> RepeatMode.WEEKDAYS
    is AlarmRepeat.EveryNDays -> RepeatMode.EVERY_N
    is AlarmRepeat.Date -> RepeatMode.DATE
}

/** Bit del día [day] en la máscara de días de la semana (lunes = bit 0, como en el codec). */
private fun weekdayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

/** Máscara de días de la semana con los días [days] encendidos. */
private fun weekdayMaskOf(days: Set<DayOfWeek>): Int =
    days.fold(0) { mask, day -> mask or weekdayBit(day) }

/** Días de la semana encendidos en la máscara [mask]. */
private fun daysOfMask(mask: Int): Set<DayOfWeek> =
    DayOfWeek.values().filter { day -> mask and weekdayBit(day) != 0 }.toSet()

/**
 * Editor de una alarma: reloj de Material 3 en formato de 24 h, sección "Repetición" (todos los
 * días, días de la semana, cada N días o una fecha), etiqueta opcional, mensaje de error de
 * validación y acciones de guardar (y eliminar si la alarma ya existe).
 *
 * Es un composable con estado propio sólo para el formulario (texto en edición, reloj y la
 * repetición elegida, inicializada desde [initialRepeat]); el error y el guardado los maneja
 * [AppViewModel]. [alarmId] nulo indica una alarma nueva.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditScreen(
    alarmId: String?,
    initialHour: Int,
    initialMinute: Int,
    initialLabel: String,
    initialRepeat: AlarmRepeat,
    error: String?,
    onSave: (hour: Int, minute: Int, label: String, repeat: AlarmRepeat) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    var label by rememberSaveable { mutableStateOf(initialLabel) }
    var repeatMode by rememberSaveable { mutableStateOf(repeatModeOf(initialRepeat)) }
    var weekdayMask by rememberSaveable {
        mutableStateOf(weekdayMaskOf((initialRepeat as? AlarmRepeat.Weekdays)?.days.orEmpty()))
    }
    var intervalDays by rememberSaveable {
        mutableStateOf((initialRepeat as? AlarmRepeat.EveryNDays)?.days ?: DEFAULT_INTERVAL_DAYS)
    }
    var selectedEpochDay by rememberSaveable {
        mutableStateOf<Long?>((initialRepeat as? AlarmRepeat.Date)?.date?.toEpochDay())
    }
    // "Una fecha" arranca con hoy seleccionado; el ViewModel rechaza guardar si ya no es futura.
    val selectedDate = selectedEpochDay?.let { LocalDate.ofEpochDay(it) } ?: LocalDate.now()
    val save = {
        val repeat = when (repeatMode) {
            RepeatMode.DAILY -> AlarmRepeat.Daily
            RepeatMode.WEEKDAYS -> AlarmRepeat.Weekdays(daysOfMask(weekdayMask))
            RepeatMode.EVERY_N -> AlarmRepeat.EveryNDays(intervalDays, LocalDate.now())
            RepeatMode.DATE -> AlarmRepeat.Date(selectedDate)
        }
        onSave(timePickerState.hour, timePickerState.minute, label, repeat)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (alarmId == null) {
                                R.string.alarm_edit_title_new
                            } else {
                                R.string.alarm_edit_title_edit
                            },
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.alarm_edit_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TimePicker(state = timePickerState)
            Spacer(Modifier.height(16.dp))
            RepeatSection(
                mode = repeatMode,
                onModeChange = { mode -> repeatMode = mode },
                weekdayMask = weekdayMask,
                onWeekdayToggle = { day -> weekdayMask = weekdayMask xor weekdayBit(day) },
                intervalDays = intervalDays,
                onIntervalDecrease = {
                    if (intervalDays > MIN_INTERVAL_DAYS) intervalDays -= 1
                },
                onIntervalIncrease = {
                    if (intervalDays < MAX_INTERVAL_DAYS) intervalDays += 1
                },
                selectedDate = selectedDate,
                onDateSelected = { date -> selectedEpochDay = date.toEpochDay() },
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.alarm_edit_label_field)) },
                placeholder = { Text(stringResource(R.string.alarm_edit_label_placeholder)) },
                singleLine = true,
                isError = error != null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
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
                onClick = { save() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.alarm_edit_save))
            }
            if (onDelete != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.alarm_edit_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/**
 * Sección "Repetición" del editor: chips para elegir el modo y, según el modo, los días de la
 * semana, el intervalo de "Cada N días" o la fecha. No valida: envía la selección tal cual al
 * [AppViewModel], que muestra el error correspondiente si no es válida.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RepeatSection(
    mode: RepeatMode,
    onModeChange: (RepeatMode) -> Unit,
    weekdayMask: Int,
    onWeekdayToggle: (DayOfWeek) -> Unit,
    intervalDays: Int,
    onIntervalDecrease: () -> Unit,
    onIntervalIncrease: () -> Unit,
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.alarm_edit_repeat_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RepeatMode.entries.forEach { option ->
                FilterChip(
                    selected = mode == option,
                    onClick = { onModeChange(option) },
                    label = { Text(stringResource(option.labelRes())) },
                )
            }
        }
        when (mode) {
            RepeatMode.DAILY -> Unit
            RepeatMode.WEEKDAYS -> FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WEEKDAY_OPTIONS.forEach { (day, labelRes) ->
                    FilterChip(
                        selected = weekdayMask and weekdayBit(day) != 0,
                        onClick = { onWeekdayToggle(day) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }

            RepeatMode.EVERY_N -> Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onIntervalDecrease,
                    enabled = intervalDays > MIN_INTERVAL_DAYS,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_remove),
                        contentDescription = stringResource(R.string.alarm_edit_every_n_decrease),
                    )
                }
                Text(
                    text = stringResource(R.string.alarm_edit_every_n_value, intervalDays),
                    style = MaterialTheme.typography.bodyLarge,
                )
                IconButton(
                    onClick = onIntervalIncrease,
                    enabled = intervalDays < MAX_INTERVAL_DAYS,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(R.string.alarm_edit_every_n_increase),
                    )
                }
            }

            RepeatMode.DATE -> DateRepeatControl(
                selectedDate = selectedDate,
                onDateSelected = onDateSelected,
            )
        }
    }
}

/** Botón "Elegir fecha" con la fecha elegida y el diálogo de calendario de Material 3. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRepeatControl(
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
) {
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = { showDatePicker = true },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.alarm_edit_date_pick))
        }
        Text(
            text = formatShortDate(selectedDate),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
    if (showDatePicker) {
        // El DatePicker de Material 3 usa milisegundos UTC a la medianoche del día elegido.
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            onDateSelected(
                                Instant.ofEpochMilli(millis)
                                    .atZone(ZoneOffset.UTC)
                                    .toLocalDate(),
                            )
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.alarm_edit_date_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.alarm_edit_date_dialog_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmEditScreenNewPreview() {
    AlarmaNativaTheme {
        AlarmEditScreen(
            alarmId = null,
            initialHour = DEFAULT_ALARM_HOUR,
            initialMinute = DEFAULT_ALARM_MINUTE,
            initialLabel = "",
            initialRepeat = AlarmRepeat.Daily,
            error = null,
            onSave = { _, _, _, _ -> },
            onBack = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmEditScreenEditPreview() {
    AlarmaNativaTheme {
        AlarmEditScreen(
            alarmId = "a1",
            initialHour = 6,
            initialMinute = 45,
            initialLabel = "Levantarme",
            initialRepeat = AlarmRepeat.Daily,
            error = "La etiqueta no puede superar los 60 caracteres.",
            onSave = { _, _, _, _ -> },
            onBack = {},
            onDelete = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmEditScreenWeekdaysPreview() {
    AlarmaNativaTheme {
        AlarmEditScreen(
            alarmId = "a2",
            initialHour = 6,
            initialMinute = 30,
            initialLabel = "Gimnasio",
            initialRepeat = AlarmRepeat.Weekdays(
                setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            ),
            error = null,
            onSave = { _, _, _, _ -> },
            onBack = {},
            onDelete = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmEditScreenEveryNDaysPreview() {
    AlarmaNativaTheme {
        AlarmEditScreen(
            alarmId = "a3",
            initialHour = 8,
            initialMinute = 0,
            initialLabel = "",
            initialRepeat = AlarmRepeat.EveryNDays(5, LocalDate.of(2026, 3, 10)),
            error = null,
            onSave = { _, _, _, _ -> },
            onBack = {},
            onDelete = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmEditScreenDatePreview() {
    AlarmaNativaTheme {
        AlarmEditScreen(
            alarmId = "a4",
            initialHour = 7,
            initialMinute = 0,
            initialLabel = "Médico",
            initialRepeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31)),
            error = "La fecha y la hora deben ser posteriores a ahora.",
            onSave = { _, _, _, _ -> },
            onBack = {},
            onDelete = {},
        )
    }
}
