---
title: "Posponer 10 minutos"
summary: "Cuando suena una alarma, tocá «Posponer 10 min» en la pantalla del timbre o en la notificación: se calla y vuelve a sonar 10 minutos después. La fila te dice hasta qué hora («Pospuesta hasta 07:41»). Solo las alarmas se posponen."
order: 12
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/TriggerCoordinator.kt
---

Evidencia: RingingScreen.kt (botón «Posponer 10 min» solo si isAlarm, arriba de «Detener»); AlarmNotifications.kt (acción «Posponer 10 min» solo para TriggerKind.ALARM); RingingService.ACTION_SNOOZE → AppViewModel.snoozeRinging → TriggerCoordinator.snooze (SNOOZE_MS = 600_000L: ahora + 10 min, sobrescribe y marca lastHandled; persiste con TriggerCodec v2); RepeatSummary.snoozeSummary («Pospuesta hasta HH:mm» en AlarmRow, AlarmsScreen.kt).
