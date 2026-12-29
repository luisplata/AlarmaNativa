package com.bellseboss.alarma.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bellseboss.alarma.R
import com.bellseboss.alarma.alarm.AlarmRepeat
import com.bellseboss.alarma.alarm.PermissionStatus
import com.bellseboss.alarma.alarm.Trigger
import com.bellseboss.alarma.alarm.TriggerKind
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** Formatea la hora de una alarma en 24 h: `07:05`. */
internal fun formatAlarmTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", hour, minute)

/**
 * Lista de alarmas: hora y etiqueta de cada una, resumen de repetición y de posponer, interruptor
 * para activarla/desactivarla, toque en la fila para editarla y botón para crear una nueva. Tocar
 * una alarma abre el editor; el interruptor sólo la activa o desactiva. Arriba se muestra
 * [PermissionsCard] si falta algún permiso para que la alarma suene completa, y debajo del título
 * las pestañas de inicio ([HomeTabs]) para cambiar al temporalizador. Las alarmas cuyo id está en
 * [unschedulableIds] (el sistema no aceptó programarlas) muestran el aviso de que no van a sonar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmsScreen(
    alarms: List<Trigger>,
    permissionStatus: PermissionStatus,
    unschedulableIds: Set<String>,
    onPermissionResult: () -> Unit,
    onAddAlarm: () -> Unit,
    onEditAlarm: (String) -> Unit,
    onToggleAlarm: (String, Boolean) -> Unit,
    onSelectTab: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(title = { Text(stringResource(R.string.app_name)) })
                HomeTabs(selectedTab = HomeTab.ALARMS, onSelectTab = onSelectTab)
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAddAlarm) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = null,
                )
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.alarms_new_alarm))
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            if (permissionStatus.hasMissing) {
                PermissionsCard(
                    status = permissionStatus,
                    onPermissionResult = onPermissionResult,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
                )
            }
            if (alarms.isEmpty()) {
                EmptyAlarms(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        // Espacio extra para que el botón flotante no tape la última alarma.
                        bottom = innerPadding.calculateBottomPadding() + 96.dp,
                    ),
                ) {
                    items(items = alarms, key = { it.id }) { alarm ->
                        AlarmRow(
                            alarm = alarm,
                            unschedulable = alarm.id in unschedulableIds,
                            onEdit = { onEditAlarm(alarm.id) },
                            onToggle = { enabled -> onToggleAlarm(alarm.id, enabled) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/**
 * Etiquetas de [RepeatSummaryLabels] tomadas de `strings.xml`: resumen diario, intervalo cada N
 * días, posponer y los siete días abreviados en orden de [DayOfWeek] (lunes a domingo).
 */
@Composable
private fun repeatSummaryLabels(): RepeatSummaryLabels = RepeatSummaryLabels(
    daily = stringResource(R.string.repeat_summary_daily),
    everyNDays = stringResource(R.string.repeat_summary_every_n),
    weekdayShort = listOf(
        stringResource(R.string.weekday_mon),
        stringResource(R.string.weekday_mar),
        stringResource(R.string.weekday_wed),
        stringResource(R.string.weekday_thu),
        stringResource(R.string.weekday_fri),
        stringResource(R.string.weekday_sat),
        stringResource(R.string.weekday_sun),
    ),
    snoozedUntil = stringResource(R.string.repeat_summary_snoozed),
)

@Composable
private fun AlarmRow(
    alarm: Trigger,
    unschedulable: Boolean,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val time = formatAlarmTime(alarm.hour ?: 0, alarm.minute ?: 0)
    val defaultLabel = stringResource(R.string.alarms_default_label)
    val label = alarm.label.ifBlank { defaultLabel }
    val editAction = stringResource(R.string.alarms_edit_action)
    val toggleDescription = stringResource(R.string.alarms_toggle_description, label)
    val summaryLabels = repeatSummaryLabels()
    // Los temporalizadores no tienen repetición ni posponer: nunca muestran resumen (la lista de
    // alarmas sólo recibe alarmas, pero se resguarda igual).
    val repeatText = if (alarm.kind == TriggerKind.ALARM) {
        repeatSummary(alarm.repeat, summaryLabels)
    } else {
        null
    }
    val snoozeText = if (alarm.kind == TriggerKind.ALARM) {
        snoozeSummary(alarm.snoozedUntilEpochMs, ZoneId.systemDefault(), summaryLabels)
    } else {
        null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = editAction, role = Role.Button, onClick = onEdit)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = time,
                style = MaterialTheme.typography.displaySmall,
                color = if (alarm.enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (repeatText != null) {
                // El texto visible ya se anuncia en accesibilidad (la fila es un solo botón).
                Text(
                    text = repeatText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (snoozeText != null) {
                Text(
                    text = snoozeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (unschedulable) {
                // El trigger sigue guardado y activo, pero el sistema no lo programó: avisar que
                // no va a sonar (la acción para resolverlo está en la tarjeta de permisos).
                Text(
                    text = stringResource(R.string.trigger_unschedulable_badge),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Switch(
            checked = alarm.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = toggleDescription },
        )
    }
}

@Composable
private fun EmptyAlarms(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_alarm),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.alarms_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.alarms_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmsScreenPreview() {
    AlarmaNativaTheme {
        AlarmsScreen(
            alarms = listOf(
                Trigger(id = "1", kind = TriggerKind.ALARM, hour = 7, minute = 30, label = "Levantarme"),
                Trigger(
                    id = "2",
                    kind = TriggerKind.ALARM,
                    hour = 9,
                    minute = 0,
                    enabled = false,
                    repeat = AlarmRepeat.Weekdays(
                        setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
                    ),
                ),
                Trigger(
                    id = "3",
                    kind = TriggerKind.ALARM,
                    hour = 6,
                    minute = 45,
                    label = "Gimnasio",
                    repeat = AlarmRepeat.EveryNDays(days = 5, anchor = LocalDate.of(2026, 1, 1)),
                    snoozedUntilEpochMs = System.currentTimeMillis() + 600_000L,
                ),
                Trigger(
                    id = "4",
                    kind = TriggerKind.ALARM,
                    hour = 11,
                    minute = 15,
                    label = "Turno",
                    repeat = AlarmRepeat.Date(LocalDate.of(2026, 12, 31)),
                ),
            ),
            permissionStatus = PermissionStatus(),
            unschedulableIds = emptySet(),
            onPermissionResult = {},
            onAddAlarm = {},
            onEditAlarm = {},
            onToggleAlarm = { _, _ -> },
            onSelectTab = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmsScreenEmptyPreview() {
    AlarmaNativaTheme {
        AlarmsScreen(
            alarms = emptyList(),
            permissionStatus = PermissionStatus(),
            unschedulableIds = emptySet(),
            onPermissionResult = {},
            onAddAlarm = {},
            onEditAlarm = {},
            onToggleAlarm = { _, _ -> },
            onSelectTab = {},
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun AlarmsScreenMissingPermissionsPreview() {
    AlarmaNativaTheme {
        AlarmsScreen(
            alarms = listOf(
                Trigger(id = "1", kind = TriggerKind.ALARM, hour = 7, minute = 30, label = "Levantarme"),
            ),
            permissionStatus = PermissionStatus(
                notificationsGranted = false,
                fullScreenIntentGranted = false,
                exactAlarmGranted = false,
            ),
            unschedulableIds = setOf("1"),
            onPermissionResult = {},
            onAddAlarm = {},
            onEditAlarm = {},
            onToggleAlarm = { _, _ -> },
            onSelectTab = {},
        )
    }
}
