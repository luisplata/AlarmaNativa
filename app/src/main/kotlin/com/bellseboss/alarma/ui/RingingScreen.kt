package com.bellseboss.alarma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.bellseboss.alarma.R
import com.bellseboss.alarma.ui.theme.AlarmaNativaTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/** Hora actual en formato de 24 h `HH:mm`. */
private val CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

/**
 * Pantalla de timbre a pantalla completa: reloj actual, etiqueta del trigger y botones de
 * acción. Si [isAlarm] (alarma) muestra "Posponer 10 min" (secundario) arriba de "Detener"
 * (primario); un temporalizador muestra sólo "Detener". Mantiene la pantalla encendida mientras
 * está compuesta; el botón Atrás también detiene (lo intercepta [AppContent]).
 */
@Composable
fun RingingScreen(
    label: String,
    isAlarm: Boolean,
    onDismiss: () -> Unit,
    onSnooze: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val clock by produceState(initialValue = currentClockText()) {
        while (true) {
            value = currentClockText()
            delay(1_000L)
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = clock,
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isAlarm) {
                    FilledTonalButton(
                        onClick = onSnooze,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ringing_snooze),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.ringing_dismiss),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
        }
    }
}

private fun currentClockText(): String = LocalTime.now().format(CLOCK_FORMAT)

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun RingingScreenAlarmPreview() {
    AlarmaNativaTheme {
        RingingScreen(label = "Levantarme", isAlarm = true, onDismiss = {}, onSnooze = {})
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun RingingScreenTimerPreview() {
    AlarmaNativaTheme {
        RingingScreen(label = "Pizza", isAlarm = false, onDismiss = {}, onSnooze = {})
    }
}
