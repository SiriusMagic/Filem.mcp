# Filem

Administrador de archivos para Android con servidor MCP, de la familia de Stone, Luma, Calculadora y Notas.

- **Navegador:** Archivos locales (espacio usado y total), categorías (Imágenes, Videos, Documentos, Audio, APKs, Zips,
  Recibido, Descargas) y Ubicación (Mi teléfono, Recientemente eliminado, Favoritos). Barra inferior con «Reciente»,
  «Navegador» y el botón de búsqueda.
- **Reciente:** archivos de los últimos 30 días agrupados en Hoy, Ayer, Últimos 7 días y Últimos 30 días, con filtro.
  Se actualiza solo cuando llega un archivo nuevo (una descarga, una foto), sin cerrar la app y sin gastar batería en segundo plano.
- **Carpetas:** lista o cuadrícula, ordenar por nombre/fecha/tamaño/tipo, carpeta nueva, cambiar nombre (avisa si cambia la
  extensión), copiar y mover («Pegar aquí», con progreso y «Cancelar»; nunca sobrescribe), compartir, favoritos,
  información y papelera (30 días, con búsqueda; restaurar nunca reemplaza un archivo).
- **Archivos comprimidos:** comprimir en ZIP, y ver por dentro sin extraer o extraer a una carpeta nueva ZIP, 7z y TAR (también
  `.tar.gz`, `.tar.bz2`, `.tar.xz`, `.tar.zst` y un archivo suelto en `.gz`, `.bz2`, `.xz` o `.zst`). Nunca sobrescribe; rechaza
  rutas que salen de la carpeta («..», absolutas), enlaces y bombas. Sin contraseña y sin RAR.
- **Motor en Rust** (`android/motor`): listar, buscar, repetidos, comprimir y extraer usan todos los núcleos y casi no dejan
  basura en memoria. Kotlin hace las pantallas y los permisos.
- **Almacenamiento y «Liberar espacio»:** qué ocupa cada tipo y listas de archivos grandes, antiguos y duplicados (por
  contenido, SHA-256). Lo que marques va a la Papelera; en duplicados siempre queda una copia.
- **Buscar:** por nombre, sin importar acentos y perdonando una falta si no hay nada igual, con filtros de tipo, fecha y orden, campo abajo e historial (20). La lupa de una carpeta busca solo dentro de ella. Atajo
  «Buscar archivos» en el icono. «Recibido» se filtra por WhatsApp, Telegram, Bluetooth o Descargas.
- **Abrir:** «Abrir con…» ofrece primero nuestras apps según el tipo (Stone Video, Stone, Luma, Notas); los APK muestran
  su icono y se instalan al tocarlos.
- **Enviar a otro teléfono:** archivos y carpetas enteras, por Wi‑Fi y sin internet, con Stone Drop (hace falta en los dos teléfonos).
  Filem no gana permiso de red: comprueba la firma de Stone Drop y le deja leer solo lo que elegiste.
- **Resumen para Inicio:** tus documentos recientes en la tarjeta «Documentos» de «Hoy».
- **Elegir archivo:** otras apps (Reloj › Añadir nuevo) abren Filem para escoger un archivo, que se les entrega al tocarlo
  (o varios, si la app los pide).
- **Herramientas para Arka (IPC firmado):** Claude, ChatGPT o Gateway Hub pueden listar, buscar, leer textos pequeños, mirar
  dentro de un archivo comprimido y ver archivos grandes, antiguos y duplicados, crear
  carpetas y marcar favoritos. **Renombrar, copiar, mover, comprimir, extraer y todo lo de la papelera solo lo proponen:** lo
  lees completo y lo confirmas dentro de Filem; sin notificaciones, no pasa nada. Los códigos y claves de los textos salen
  tapados. Solo tú enciendes la conexión, por 1, 7 o 30 días. Herramientas `files_*`.
- **La 1.1.0, la 1.2.0 y la 1.2.1 aún no se han probado en un teléfono real**, solo con pruebas unitarias y de pantalla.
- Sin permiso de internet, sin anuncios, sin cuentas ni nube. Licencia Apache 2.0 (`LICENSE`).
- APK: `android/Filem-<versión>.apk` (en Git LFS).

## Actualizar desde 0.11.3

La 1.0.0 está firmada con otra clave, así que **hay que desinstalar Filem 0.11.3 una vez** antes de instalarla. Al
desinstalar se pierden los ajustes de Filem (favoritos, vista, orden, historial de búsqueda) y debes contar con perder
también la Papelera: restaura antes lo que quieras conservar. Tus demás archivos no se tocan.
