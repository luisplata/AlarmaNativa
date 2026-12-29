---
title: "Sin internet y sin cuentas"
summary: "No pide permiso de internet, no tiene cuentas ni analytics. Tus alarmas y temporalizadores se guardan en tu teléfono y la app no los envía a ningún servidor."
order: 8
source: app/src/main/AndroidManifest.xml
---

Evidencia: AndroidManifest.xml sin permiso INTERNET; app/build.gradle.kts solo con AndroidX/Compose/DataStore; TriggerRepository.kt guarda en DataStore local; sin trabajo de fondo (el conteo del temporalizador es cosmético y se pausa al salir).
