---
title: "Disparo a la hora exacta"
summary: "La alarma se registra con setAlarmClock: el sistema la trata como su próxima alarma y no la demora en modo reposo."
order: 4
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/AlarmScheduler.kt
---

Evidencia: AndroidAlarmScheduler usa AlarmManager.setAlarmClock con AlarmClockInfo y un PendingIntent por trigger; devuelve false si falta el permiso o el sistema rechaza el registro.
