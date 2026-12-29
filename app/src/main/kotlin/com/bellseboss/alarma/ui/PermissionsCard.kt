package com.bellseboss.alarma.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bellseboss.alarma.R
import com.bellseboss.alarma.alarm.PermissionStatus
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme

/**
 * Tarjeta con los permisos que faltan para que la alarma suene completa: alarma exacta
 * ("Alarmas y recordatorios", API 31-32), notificaciones (aviso emergente, pantalla completa y
 * descarte desde la notificación) y alarma a pantalla completa sobre el bloqueo. Muestra sólo
 * los permisos faltantes, cada uno con su acción para resolverlo; si no falta ninguno no dibuja
 * nada. El estado se relee al volver a la app (`onResume` → `AppViewModel.refresh`).
 */
@Composable
fun PermissionsCard(
    status: PermissionStatus,
    onPermissionResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!status.hasMissing) return
    val context = LocalContext.current
    val requestNotifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { onPermissionResult() }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.permissions_card_title),
                style = MaterialTheme.typography.titleMedium,
            )
            if (!status.exactAlarmGranted) {
                PermissionRow(
                    body = stringResource(R.string.permissions_exact_alarm_body),
                    actionLabel = stringResource(R.string.permissions_exact_alarm_action),
                    onAction = { openExactAlarmSettings(context) },
                )
            }
            if (!status.notificationsGranted) {
                PermissionRow(
                    body = stringResource(R.string.permissions_notifications_body),
                    actionLabel = stringResource(R.string.permissions_notifications_action),
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
            if (!status.fullScreenIntentGranted) {
                PermissionRow(
                    body = stringResource(R.string.permissions_fullscreen_body),
                    actionLabel = stringResource(R.string.permissions_fullscreen_action),
                    onAction = { openFullScreenIntentSettings(context) },
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    body: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = onAction,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(actionLabel)
        }
    }
}

/**
 * Abre los ajustes del sistema para permitir las alarmas exactas (API 31+, "Alarmas y
 * recordatorios"). Al volver, `onResume` relee el permiso y re-programa lo que haya quedado
 * pendiente.
 */
private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}"),
    )
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // Sin pantalla de ajustes disponible: la tarjeta sigue mostrando el aviso.
    }
}

/** Abre los ajustes del sistema para permitir la alarma a pantalla completa (API 34+). */
private fun openFullScreenIntentSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    val intent = Intent(
        Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
        Uri.parse("package:${context.packageName}"),
    )
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // Sin pantalla de ajustes disponible: la tarjeta sigue mostrando el aviso.
    }
}

@Preview(showBackground = true)
@Composable
private fun PermissionsCardPreview() {
    AlarmaNativaTheme {
        PermissionsCard(
            status = PermissionStatus(
                notificationsGranted = false,
                fullScreenIntentGranted = false,
                exactAlarmGranted = false,
            ),
            onPermissionResult = {},
        )
    }
}
