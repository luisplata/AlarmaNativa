---
title: "Permisos guiados"
summary: "La app te muestra solo los permisos que faltan para que la alarma suene completa, cada uno con su botón para activarlo en Ajustes."
order: 7
source: app/src/main/kotlin/com/bellseboss/alarma/ui/PermissionsCard.kt
---

Evidencia: PermissionsCard.kt muestra alarma exacta, notificaciones y pantalla completa solo si faltan; al volver a la app se releen los permisos (MainActivity.onResume → AppViewModel.refresh).
