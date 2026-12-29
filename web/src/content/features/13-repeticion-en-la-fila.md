---
title: "Repetición a tu manera"
summary: "En el editor definís cómo se repite cada alarma: «Todos los días», «Días de la semana», «Cada N días» (entre 2 y 365) o «Una fecha». La fila de la lista muestra la regla debajo de la hora y la etiqueta: «Todos los días», «Lun, Mié, Vie», «Cada 5 días» o «31/12/2026». Cuando detenés una alarma que se repite, queda armada para la próxima vez."
order: 13
source: app/src/main/kotlin/com/bellseboss/alarma/ui/AlarmEditScreen.kt
---

Evidencia: AlarmEditScreen.kt (sección «Repetición» con las cuatro opciones; chips Lun..Dom, paso 2..365 con DEFAULT_INTERVAL_DAYS = 3, botón «Elegir fecha»); AppViewModel.saveAlarm(..., repeat) normaliza siete días a Daily, fija el ancla de EveryNDays y valida (al menos un día, intervalo 2..365 en Trigger.INTERVAL_RANGE, fecha estrictamente futura); AlarmRepeat.kt (Daily por defecto; los temporalizadores no tienen repetición); RepeatSummary.kt (repeatSummary: «Todos los días», «Lun, Mié, Vie», «Cada 5 días», «31/12/2026» en dd/MM/yyyy) y AlarmRow en AlarmsScreen.kt la muestra debajo de hora y etiqueta; TriggerCoordinator.dismiss → AlarmFirePolicy.userPlan → AlarmRepeatMath.nextOccurrence (una alarma de una fecha ya pasada queda deshabilitada).
