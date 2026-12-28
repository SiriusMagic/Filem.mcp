# Filem (administrador de archivos MCP): reglas para agentes

- Lee `ARQUITECTURA.md` y abre solo los archivos que necesites.
- Pruebas: `cd android && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` (debe pasar todo).
  Nunca desactives ni saltes una prueba. Lint sin avisos nuevos.
- Motor en Rust (`android/motor`): lo compila Gradle con `cargo ndk` y sus pruebas corren con las de la app (con `7z` y `zstd` instalados prueban
  también esos formatos). Kotlin comprueba cada ruta antes de dársela; el motor no abre red y sus fallos salen como `FileFailure`.
- Cada versión: sube `versionCode` y `versionName`, copia el APK a `android/Filem-<versión>.apk` (borra el anterior)
  y anótalo en `CHANGELOG.md`.
- Seguridad de rutas: todo pasa por `FileStore.file()` / `FileRules.cleanPath()`. Nada fuera del almacenamiento ni dentro
  de `.filem/` (papelera). Borrar siempre va a la papelera; nada se elimina para siempre sin que el usuario lo pida.
- Privacidad: los archivos no salen del teléfono salvo a Arka por IPC firmado (`familia` › hub, `FAMILIA.md` §3) con el interruptor que la persona enciende; sin permiso de internet (`NearbyTest` lo vigila). «Enviar a otro teléfono» lo hace Stone Drop, con su firma comprobada y solo con lo que la persona eligió (`Nearby.kt`).
- Cada herramienta MCP nueva lleva su prueba en `McpTest`: lista de herramientas, llamada correcta, argumentos malos y
  «no encontrado».
- Prohibido: `eval`, motores de scripts, SQL concatenado.
- Firma: la de depuración del entorno, igual que el resto de la familia.
- Cada función nueva llega con **su herramienta MCP y su intención en Arka** (o el motivo de no tenerla), y se anota en el mapa: `laucher-mcp/MCP-MAPA.md` (`FAMILIA.md` §13; `python3 tools/mcp_map.py`).
