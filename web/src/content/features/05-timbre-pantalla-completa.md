---
title: "Timbre a pantalla completa sobre el bloqueo"
summary: "Cuando llega la hora, la alarma aparece aunque el teléfono esté bloqueado: reloj, etiqueta y botones grandes para Detener o Posponer 10 min. Atrás también detiene."
order: 5
source: app/src/main/kotlin/com/bellseboss/alarma/ui/RingingScreen.kt
---

Evidencia: RingingScreen.kt (reloj, etiqueta, botones Detener y Posponer 10 min — este último solo si isAlarm —, pantalla encendida); MainActivity.kt (setShowWhenLocked/setTurnScreenOn solo con el timbre visible); AlarmNotifications.kt (notificación de alarma con acciones Detener y Posponer 10 min, la de posponer solo para alarmas, y fullScreenIntent cuando el sistema lo permite).
