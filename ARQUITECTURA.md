# Arquitectura de Filem

Carpeta = package (`android/app/src/main/java/com/zirakusa/filem/`):

| Carpeta | Qué hay |
|---|---|
| `data/` | `FileItem`, `Category` (por extensión, o «lugares» con carpetas: Descargas y Recibido) y `Sort` (modelos); `FileRules` (reglas puras: nombres válidos, rutas que no salen del almacenamiento, orden natural con carpetas primero, búsqueda sin acentos, «foto (1).jpg», tamaños «1,2 GB», carpetas de «Recibido», historial de búsqueda; con pruebas); `RecentRules` (grupos de «Reciente» por días del calendario; con pruebas); `Freshness` (cuándo volver a leer tras un aviso de MediaStore: nunca en segundo plano, como mucho cada 2 s; con pruebas); `Openers` (orden de «Abrir con…»: nuestras apps primero según el tipo; con pruebas); `FileStore` (archivos reales bajo la raíz: listar, buscar, categorías, crear carpeta, renombrar, copiar/mover, papelera en `.filem/trash` con restaurar y 30 días); `Prefs` (favoritos, vista, orden, ocultos, historial de búsqueda, umbrales de limpieza); `ZipRules` (puras: entradas seguras contra zip-slip, límites contra bombas ZIP, nombres propuestos, niveles de «Ver contenido»; con pruebas); `Archives` (comprimir, listar y extraer ZIP con `java.util.zip`, nunca sobrescribe); `Progress` (avance y «Cancelar» de copiar, mover, comprimir y extraer); `Cleanup` y `CleanupRules` (archivos grandes, antiguos y duplicados por SHA-256; un grupo nunca se marca entero; con pruebas). |
| `ui/` | `FilesState` (único dueño del estado: pestañas y pila de atrás, lista, selección, «Pegar aquí», Reciente con filtro y grupos abiertos, historial, mensajes), `Actions` (abrir, instalar y compartir, lo hace `MainActivity`) y `FilemApp` (la pantalla activa y la barra inferior en las dos pestañas). |
| `ui/screens/` | `StorageScreen` (barra por tipo y «Liberar espacio»), `CleanScreen` (grandes, antiguos, duplicados → Papelera), `ArchiveScreen` (dentro de un ZIP y «Extraer»), `JobDialog` (progreso y «Cancelar»), `NavigatorScreen` (Archivos locales, 8 categorías, Ubicación y ⋮), `RecentScreen` (grupos Hoy/Ayer/7/30 días), `Tabs` (barra inferior, botón redondo y título grande), `ApkIcon` (icono, nombre y versión de los APK, en segundo plano y en caché), `OpenWithDialog` («Abrir con…»), `BrowserScreen` (carpeta: lista o cuadrícula, ⋮ Seleccionar todo / Ordenar por / Agregar carpeta nueva, ruta verde, botón de carpeta nueva, barra de selección), `Listing` (filas, mosaicos y el ⋮ de cada archivo), `SearchScreen` (filtros de tipo, fecha y orden, historial y campo abajo), `TrashScreen`, `SettingsScreen`, `PermissionScreen`, `Dialogs` y `Chrome`. Solo pintan y avisan. |
| `ui/theme/` | `FilemColors` y `FilemTheme` (oscuro, verde suave). |
| `mcp/` | Herramientas para Arka por IPC firmado (`HubLinkProvider` sobre `familia` › hub, `FAMILIA.md` §3; `McpMode` las responde): `Tokens`, `FileTools` y `MoreTools` (herramientas `files_*`), `Phone` (favoritos y preguntar; `Confirm`, `PendingAsks`: preguntas en la carpeta privada, 15 min, un solo uso), `ConfirmAsk` y `ConfirmReceiver` (notificación «Arka quiere…» con «Confirmar»: receptor no exportado y PendingIntent inmutable; `files_trash`, `files_move` y `files_trash_empty` solo preguntan, `CANNOT_ASK` sin notificaciones), `McpHandler`, `McpMode` y `HubLinkProvider`. |
| `Summary.kt` | `SummaryLines` (pura, con prueba) y `SummaryProvider`: los documentos recientes para «Hoy» de Inicio (solo nombre y tamaño, nunca la papelera), solo para apps con la misma firma. |
| `MainActivity.kt` | `PickActivity` («Elegir archivo» para otras apps: la misma app, y tocar un archivo del tipo pedido lo devuelve con `Openers.matches`; con varios pedidos, «Elegir» los devuelve). Pide «Acceso a todos los archivos» y, una vez, las notificaciones (Android 13+), abre («Abrir con…» con nuestras apps primero; un ZIP abre «Ver contenido»; el atajo «Buscar archivos» abre Buscar), instala APKs (pide «Instalar apps desconocidas» si hace falta) y comparte con `FileProvider`, prepara las herramientas para Arka (`McpMode`) y vacía lo de la papelera con más de 30 días. |

`res/xml/shortcuts.xml`: el atajo «Buscar archivos» del icono. `assets/familia/`: la política de privacidad y las licencias
propias de Filem (sustituyen a las del módulo `familia`).

Reglas:
- Texto visible en `res/values/strings.xml` (español) y `values-en`.
- Colores siempre de `FilemColors`.
- Archivos de pantalla de unas 150 líneas como mucho; si crece, se divide.

## Ajustes compartidos (módulo `familia/`)
`android/familia` trae los Ajustes que toda la familia copia de Stone: Temas y personalización (`LookPage`: vista previa,
tema, acento con «Mío», tamaño de letra, icono), Pantalla inmersiva, Idioma, Conexión IPC con Gateway Hub, Opiniones y sugerencias (con
«Agitar para reportar» y captura) y «Sobre Filem». El tema de la app lo envuelve con `FamiliaHost` y le pasa sus colores;
Ajustes pinta `FamiliaSettingsRows` y abre `FamiliaPageScreen`. **No se edita aquí**: el original vive en Inicio
(`laucher-mcp/android/familia`) y se copia con `python3 tools/sync_familia.py`. Sus pruebas corren con
`:app:testDebugUnitTest`.
