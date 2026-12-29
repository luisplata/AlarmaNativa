---
title: "Timbre a pantalla completa sobre el bloqueo"
summary: "Cuando llega la hora, la alarma aparece aunque el teléfono esté bloqueado: reloj, etiqueta y un botón grande Descartar. Atrás también descarta."
order: 5
source: app/src/main/kotlin/com/bellseboss/alarma/ui/RingingScreen.kt
---

Evidencia: RingingScreen.kt (reloj, etiqueta, Descartar, pantalla encendida); MainActivity.kt (setShowWhenLocked/setTurnScreenOn solo con el timbre visible); AlarmNotifications.kt (notificación de alarma con acción Descartar y fullScreenIntent cuando el sistema lo permite).
