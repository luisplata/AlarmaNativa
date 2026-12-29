---
title: "Se re-programa al reiniciar o cambiar el permiso"
summary: "Si reiniciás el teléfono o concedés el permiso de alarmas exactas, la app vuelve a programar tus alarmas y temporalizadores habilitados en milisegundos."
order: 9
source: app/src/main/kotlin/com/bellseboss/alarma/alarm/BootReceiver.kt
---

Evidencia: BootReceiver.kt (exported=false) atiende BOOT_COMPLETED y SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED; TriggerCoordinator.reconcile() reprograma alarmas y temporalizadores futuros y completa los vencidos, sin servicios ni UI.
