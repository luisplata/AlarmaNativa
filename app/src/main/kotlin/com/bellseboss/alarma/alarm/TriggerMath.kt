package com.bellseboss.alarma.alarm

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Cálculos puros de disparo y cuenta regresiva de [Trigger]. No dependen de Android. */
object TriggerMath {

    /**
     * Próximo disparo de una alarma en [hour]:[minute] (hora local de [zone]) estrictamente
     * posterior a [now]: hoy si todavía no pasó, si no mañana. Con exactitud al segundo, en el
     * instante local dado; en cambios de horario de verano se resuelve como lo hace
     * [java.time.ZonedDateTime].
     */
    fun nextAlarmAt(hour: Int, minute: Int, now: Instant, zone: ZoneId): Instant {
        val candidate = now.atZone(zone)
            .withHour(hour)
            .withMinute(minute)
            .withSecond(0)
            .withNano(0)
        return if (candidate.toInstant().isAfter(now)) {
            candidate.toInstant()
        } else {
            candidate.plusDays(1).toInstant()
        }
    }

    /**
     * Ocurrencia más reciente de una alarma en [hour]:[minute] (hora local de [zone]) que no es
     * posterior a [now]: hoy si ya llegó, si no ayer. El día se resta sobre el instante local
     * ([java.time.ZonedDateTime.minusDays]) antes de fijar la hora, para que en un cambio de
     * horario de verano la ocurrencia de ayer se resuelva con la hora local de ayer, igual que
     * [nextAlarmAt].
     */
    fun previousAlarmAt(hour: Int, minute: Int, now: Instant, zone: ZoneId): Instant {
        val localNow = now.atZone(zone)
        val today = localNow
            .withHour(hour)
            .withMinute(minute)
            .withSecond(0)
            .withNano(0)
        return if (!today.toInstant().isAfter(now)) {
            today.toInstant()
        } else {
            localNow.minusDays(1)
                .withHour(hour)
                .withMinute(minute)
                .withSecond(0)
                .withNano(0)
                .toInstant()
        }
    }

    /**
     * `true` si un disparo que terminó en [endedAtMs] ocurrió hace a lo sumo [graceMs]
     * milisegundos respecto de [nowMs] (ventana `0..graceMs`, ambos extremos inclusive). Un
     * instante futuro (`endedAtMs > nowMs`) nunca está dentro de la ventana.
     */
    fun isWithinCatchUpGrace(endedAtMs: Long, nowMs: Long, graceMs: Long): Boolean {
        val elapsedMs = nowMs - endedAtMs
        return elapsedMs in 0..graceMs
    }

    /**
     * Instante de disparo de una alarma en [hour]:[minute] al reconciliar: [now] si su última
     * ocurrencia ([previousAlarmAt]) está dentro de la ventana de catch-up de [graceMs]
     * milisegundos, si no el próximo [nextAlarmAt]. Un disparo al instante exacto de la alarma
     * también se recupera (`previousAlarmAt` es [now]).
     */
    fun reconcileAlarmAt(
        hour: Int,
        minute: Int,
        now: Instant,
        zone: ZoneId,
        graceMs: Long,
    ): Instant {
        val previous = previousAlarmAt(hour, minute, now, zone)
        return if (isWithinCatchUpGrace(previous.toEpochMilli(), now.toEpochMilli(), graceMs)) {
            now
        } else {
            nextAlarmAt(hour, minute, now, zone)
        }
    }

    /** Instante de disparo de un temporalizador que empieza en [now] y dura [durationSeconds]. */
    fun timerEndsAt(now: Instant, durationSeconds: Long): Instant = now.plusSeconds(durationSeconds)

    /** Milisegundos que faltan para [endsAtEpochMs]; nunca negativo. */
    fun remainingMs(endsAtEpochMs: Long, nowEpochMs: Long): Long =
        (endsAtEpochMs - nowEpochMs).coerceAtLeast(0L)

    /**
     * Formatea una cuenta regresiva: `MM:SS` por debajo de una hora y `H:MM:SS` a partir de una
     * hora. Los valores negativos se muestran como `00:00`.
     */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = remainingMs.coerceAtLeast(0L) / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
        } else {
            "%02d:%02d".format(Locale.ROOT, minutes, seconds)
        }
    }

    /**
     * Texto de cuenta regresiva para la pantalla del temporalizador: como [formatRemaining],
     * pero redondea el tiempo restante hacia arriba al segundo. Así un temporalizador recién
     * iniciado muestra su duración completa (`05:00`, no `04:59`) y llega a `00:00` recién al
     * vencer. Un instante vencido (o el mismo instante de vencimiento) también da `00:00`.
     */
    fun formatCountdown(endsAtEpochMs: Long, nowEpochMs: Long): String {
        val remaining = remainingMs(endsAtEpochMs, nowEpochMs)
        return formatRemaining(if (remaining == 0L) 0L else remaining + LAST_MS_OF_SECOND)
    }

    /** Milisegundos que faltan para completar el segundo en curso (redondeo hacia arriba). */
    private const val LAST_MS_OF_SECOND = 999L
}
