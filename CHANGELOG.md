# Filem 1.2.1: buscar dentro de la carpeta

> **No probado en un teléfono real.**

- **Lupa en cada carpeta,** arriba. Busca solo dentro de esa carpeta y sus subcarpetas; el campo lo dice («Buscar en «Fotos»»).
- Con un toque cambias entre «Solo en «Fotos»» y «Todo el teléfono», sin salir ni volver a escribir. Si ahí no hay nada, también lo ofrece.
- Desde el inicio o el atajo del icono se sigue buscando en todo el teléfono. Al volver, regresas a la carpeta donde estabas.
- **Arka:** la herramienta `files_search` ya aceptaba una carpeta (`under`). Desde Arka 2.3.10 basta con decir «busca el archivo factura en
  descargas».

# Filem 1.2.0: enviar a otro teléfono

> **No probado en un teléfono real.**

- **«Enviar a otro teléfono»:** marca archivos o carpetas enteras, toca Compartir y elígela (también está en ⋮). Se abre Stone Drop con
  todo elegido y los pasa por Wi‑Fi al teléfono de al lado, sin internet.
- **Filem sigue sin permiso de internet.** Quien envía es Stone Drop. Filem comprueba que lleve nuestra firma, y solo le deja leer lo que
  elegiste; con otra firma no le entrega nada. Si falta, lo explica y abre la Tienda.
- Lo oculto que haya dentro de una carpeta también va; la Papelera y los enlaces, no. Dos archivos que se llaman igual llegan como «foto.jpg» y «foto (1).jpg».
- Si Android no deja leer una carpeta, no se envía nada y se avisa, en vez de mandarla a medias.
- Tope: 500 cosas elegidas una por una, o 100 000 contando lo que hay dentro de las carpetas.
- **Arka no puede enviar archivos a otro teléfono:** no hay herramienta para eso, a propósito. Solo lo haces tú.

# Filem 1.1.1: buscar aunque te equivoques en una letra

> **No probado en un teléfono real.**

- **Si nada se llama como escribiste, Filem enseña lo que se parece:** «fatcura» encuentra «Factura». Perdona una letra de más, de
  menos, cambiada o dos al revés, en palabras de cuatro letras o más y sin números. Lo avisa: «Nada se llama… Esto se parece».
  Cuando hay resultados exactos, todo sigue igual.
- Herramienta `files_search`: hace lo mismo y lo dice con `approximate: true`.
- El filtro de fecha ya no se queda corto cuando hay más de 500 archivos con ese nombre.

# Filem 1.1.0: motor en Rust, y también 7z y TAR

> **No probado en un teléfono real.** Los tiempos de abajo son de un ordenador, con archivos inventados; un teléfono irá más lento.

**Más rápido y con menos memoria**
- Listar, buscar, sumar por categoría, encontrar repetidos, comprimir y extraer los hace un motor nuevo en Rust, con todos los
  núcleos. Las ideas y la compresión por bloques vienen de rustyfiles (MIT). Kotlin sigue con las pantallas y los permisos.
- Con 35 000 archivos en el ordenador, antes y ahora: buscar 134 → 7 ms; carpeta de 5000 fotos 50 → 6 ms; categorías 109 → 12 ms;
  repetidos 1542 → 95 ms; comprimir un texto de 40 MB 282 → 46 ms; extraerlo 68 → 50 ms.
- La memoria que Kotlin pedía y tiraba en cada búsqueda baja de 91 MB a menos de 0,1 MB.
- Los resultados son los mismos: se compararon uno a uno con los de la versión anterior.
- Las fotos, los vídeos, la música y lo que ya viene comprimido entran en el ZIP tal cual: es más rápido y casi no cambia el tamaño.

**Nuevo**
- «Ver contenido» y «Extraer» abren también **7z, TAR, `.tar.gz`, `.tar.bz2`, `.tar.xz`, `.tar.zst`** y un archivo suelto en `.gz`,
  `.bz2`, `.xz` o `.zst`. Arka también, con `files_archive_list` y `files_extract` (que sigue pidiendo tu permiso).
- Un archivo dentro de un ZIP que llega dañado se detecta por su suma de control, y no queda nada a medias.

**Seguridad:** los mismos topes de antes para todos los formatos (10 000 entradas, 4 GB, crecer 200 veces), más uno de memoria. No se
crean los enlaces que traiga un TAR. Se probó con miles de archivos dañados al azar: ninguno cerró la app ni salió de su carpeta.

**Lo que no hace:** RAR, ni archivos con contraseña. Copiar y mover siguen como estaban. La app ocupa más, por el motor.

# Filem 1.0.1: Arka propone, tú confirmas dentro de Filem

> **No probado en un teléfono real.** Pasa las pruebas en el ordenador, con archivos inventados y ataques simulados.
>
> **Reduce el riesgo, no lo elimina.** Los códigos en los textos se reconocen por patrones: uno escrito de una forma no
> prevista (o codificado) puede verse, y **los nombres de los archivos salen tal cual**, porque hacen falta para
> encontrarlos. Una app con permiso de **accesibilidad** puede leer la pantalla y tocar por ti, y otra con «Acceso a todos
> los archivos» puede cambiarlos sin pasar por aquí: contra eso Filem no puede hacer nada.

**Lo que pide la IA**
- **Renombrar, copiar, mover, comprimir, extraer, mandar a la Papelera, restaurar y vaciarla: todo se confirma dentro de
  Filem.** Antes, renombrar, copiar, comprimir, extraer y restaurar pasaban solos, y lo demás se confirmaba con un botón
  en la notificación, que otra app con acceso a notificaciones podía pulsar. Ese botón ya no existe.
- Ves las rutas completas, cuántos archivos son y cuánto ocupan, el destino, y el nombre nuevo si el suyo está ocupado
  (nada se sobrescribe). Avisa si cambia el tipo de archivo; los caracteres invisibles de un nombre se ven como «�».
- Si algo cambia después de verlo (un archivo, lo que hay en una carpeta, la petición), no se hace nada. Vaciar la
  Papelera borra solo lo que viste.
- La notificación no lleva rutas. Como mucho 3 peticiones esperando y 5 cada diez minutos (`TOO_MANY`); caducan en 15 minutos.
- Crear una carpeta sigue siendo inmediato, porque no pisa nada (no puede ser oculta: una «.nomedia» escondería tus fotos), y
  marcar favoritos también. La IA no puede compartir archivos ni instalar APK: no hay herramienta.

**Lo que puede leer**
- **El texto que se lee para Arka pasa por el detector de códigos de SMS:** claves, códigos, tarjetas y cuentas salen
  como `••••••`, y la respuesta lo dice (`hidden`). En un archivo llamado «claves» se tapa más. También puede tapar algún
  número que no era secreto; en Filem lo sigues viendo entero.
- Ninguna ruta sale del almacenamiento ni entra en la carpeta propia de Filem o en las privadas de otras apps
  (`Android/data`, `Android/obb`), ni puede mover o copiar la carpeta `Android` entera: se rechazan `..`, rutas absolutas, `content://`, enlaces simbólicos y las mismas
  carpetas escritas con mayúsculas o caracteres invisibles, que el teléfono toma por iguales.
- `files_duplicates` ya no da el SHA-256: con él se podía adivinar el contenido de un texto muy corto.
- La lista de la Papelera está en el almacenamiento compartido: una falsificada por otra app ya no puede hacer que Filem
  borre o mueva algo de fuera de la Papelera.

**Conexión con Arka**
- **Solo tú la enciendes, dentro de Filem** (Ajustes › Conexión IPC con Gateway Hub). Arka solo puede pedirlo con una
  notificación que abre esa pantalla.
- **Dura 1, 7 o 30 días** (7 de fábrica). **Al actualizar queda apagada** y la app lo explica una vez.
- **Toda petición va firmada**, siempre. Las versiones de Arka que no firman (0.8.3 y anteriores) dejan de funcionar.

**Lo que pierdes:** un toque más para cada cambio que pida la IA, y encender de nuevo la conexión cada cierto tiempo. Si usas
una app que pinta sobre la pantalla (un filtro de luz azul), esos toques no cuentan mientras esté encima.

# Filem 1.0.0: comprimir, liberar espacio y Arka pregunta antes

> **Actualizar desde 0.11.3 pide desinstalar una vez.** La clave de firma cambió, así que Android no deja instalar
> 1.0.0 encima de 0.11.3. Al desinstalar se pierden los ajustes de Filem (favoritos, vista, orden, historial de
> búsqueda) y debes contar con perder también la Papelera: restaura antes lo que quieras conservar. Tus demás archivos
> no se tocan.

- **Comprimir en ZIP** (⋮ de un archivo o carpeta, o el icono de ZIP con varios seleccionados): nombre propuesto y
  editable («Fotos.zip», «Archivos.zip» si son varios), junto al primero, nivel bajo (rápido). Nunca sobrescribe: un nombre
  ocupado recibe « (1)». Si falla o lo cancelas, se borra el ZIP a medias.
- **Ver contenido y Extraer:** tocar un .zip lo abre dentro de Filem (carpetas y archivos, sin extraer). «Extraer» o
  «Extraer aquí» crean siempre una carpeta nueva con el nombre del ZIP, numerada si ya existe; dentro, una entrada repetida
  se numera. Es seguro: se rechazan las entradas con «..» o rutas absolutas (con comprobación de la ruta canónica), y se
  para en 10 000 entradas, 4 GB, el espacio libre o una entrada que crece más de 200 veces (bombas ZIP). Si algo falla, se
  borra solo la carpeta nueva. Solo ZIP sin contraseña (los cifrados dicen que no se pueden abrir).
- **Copiar, mover, comprimir y extraer con progreso:** cuántos van, bytes y «Cancelar» (lo hecho se queda). Antes de
  copiar se comprueba el espacio libre; mover a otra carpeta copia cada archivo (conservando su fecha) y borra el original
  solo cuando su copia está completa.
- **Almacenamiento y «Liberar espacio»** (Navegador › Ubicación): barra con lo que ocupa cada tipo, «Apps, sistema y otros»
  y lo libre; y tres listas que **solo leen**: **Archivos grandes** (50 MB por defecto; 10/50/100/500), **Archivos antiguos**
  (sin cambios en 45 días por defecto; 30/45/90/180/365; fotos, videos, audio, documentos y APK) y **Duplicados** (mismo
  tamaño y mismo SHA-256: compara el contenido, nunca solo el nombre; a propósito incluye también las fotos, que es donde
  más copias suele haber). Lo que marques va **a la Papelera** tras confirmar,
  nunca se borra directamente. En Duplicados, «Marcar copias extra» deja la más nueva de cada grupo y no se puede marcar la
  última copia.
- **Papelera:** buscar dentro, y cuántos días le quedan a cada elemento. Restaurar nunca reemplaza: si el nombre está
  ocupado vuelve como «nombre (1)» y te lo dice.
- **Recibido por app:** Todo, WhatsApp, Telegram, Bluetooth o Descargas.
- **Cambiar nombre:** pide confirmación si cambia la extensión; avisa de que un nombre con punto delante queda oculto.
- **Buscar:** el historial guarda 20 búsquedas (antes 10). **Atajo «Buscar archivos»** con pulsación larga en el icono.
- **Elegir archivo para otras apps:** si la app pide varios, se marcan con pulsación larga y «Elegir» los devuelve.
- **Permiso nuevo: notificaciones** (Android 13+, se pide una vez). Solo para las preguntas de Arka; sin él, Arka recibe
  `CANNOT_ASK` y no pasa nada. No hay permisos amplios nuevos (el acceso a todos los archivos ya lo tenía Filem) ni internet.
- **Nombres de hasta 255 bytes** (no letras): una «é» cuenta dos y un emoji cuatro, como cuenta el almacenamiento.
- **Mover a la papelera desde ⋮** ahora pregunta antes, igual que la barra de selección.
- **Licencia** Apache 2.0 (`LICENSE`), y política de privacidad y licencias propias de Filem en `assets/familia`.

**Herramientas para Arka (MCP):**
- Nuevas de solo lectura: `files_trash_list` (con búsqueda y días restantes), `files_archive_list`, `files_large`,
  `files_old`, `files_duplicates`, `files_favorites`. `files_storage` añade usado, «otros» y Papelera; `files_search` añade
  `source` para Recibido.
- Nuevas de escritura (nunca sobrescriben): `files_compress`, `files_extract`, `files_trash_restore`, `files_favorite_set`.
- **Preguntan en el teléfono:** `files_trash` (ahora también `paths`, hasta 50), `files_move` y la nueva `files_trash_empty`
  solo publican una notificación «Arka quiere…» con «Confirmar» (receptor no exportado, PendingIntent inmutable; la
  pregunta caduca a los 15 minutos y se usa una vez). La notificación muestra la ruta de cada elemento (acortada por el
  principio), así dos archivos con el mismo nombre se distinguen. Antes `files_trash` y `files_move` actuaban solos.
- El límite de 120 llamadas por minuto ahora también vale por IPC: antes cada llamada de Arka creaba un manejador nuevo y
  el contador empezaba de cero; ahora hay uno solo.
- Intenciones en Arka: «comprime…» (`files_compress`), «descomprime…» (`files_extract`), «qué hay en este zip»
  (`files_archive_list`), «archivos grandes» (`files_large`), «archivos viejos» (`files_old`), «duplicados»
  (`files_duplicates`), «qué ocupa espacio» (`files_storage`), «qué hay en la papelera» / «recupera de la papelera»
  (`files_trash_list`, `files_trash_restore`), «vacía la papelera» (`files_trash_empty`), «mis favoritos»
  (`files_favorites`, `files_favorite_set`), «lo que me llegó por WhatsApp» (`files_search` con `source`).
  Sin herramienta: el progreso, el aviso de extensión y el atajo son solo pantalla.

**Probado** con pruebas de unidad y de pantalla (Robolectric). **No probado en un teléfono real:** la notificación de
confirmación y su botón, el atajo «Buscar archivos», elegir varios archivos desde otra app, el permiso de notificaciones y
la velocidad de comprimir, extraer y buscar duplicados con muchos archivos.

# Filem 0.11.3: estados y errores

- **Pantallas vacías que dicen qué hacer:** carpeta vacía (con «Carpeta nueva»), tipo sin archivos, Favoritos sin nada (cómo añadir), búsqueda sin resultados (con «Quitar filtros»), Reciente sin archivos o sin archivos de ese tipo (con «Todos los tipos») y Papelera vacía.
- **Silueta de carga:** al abrir una carpeta, un tipo, Reciente o la Papelera por primera vez se ve la forma de la lista mientras carga (la barra de segmentos sigue arriba).
- **Carpeta que ya no existe o no se puede leer:** «No se pudo abrir esta carpeta» con «Volver» y «Reintentar» (antes, «Esta carpeta está vacía» y un aviso en inglés que se iba solo). Igual en Reciente y en Buscar.
- **Carpeta nueva y Cambiar nombre:** el motivo sale bajo el campo («Ya hay algo con ese nombre en esta carpeta.», nombre vacío, demasiado largo, «/» o «\\», «.» y «..»); antes el botón solo se apagaba.
- Sin herramienta MCP ni intención en Arka: son estados de la pantalla; las herramientas `files_*` ya responden sus errores.

# Filem 0.11.2

- **Barra de carga nueva** al abrir una carpeta y en Recientes: segmentos que se van fijando con un pulso por delante;
  se llena despacio y no pasa del 90 % hasta que termina de cargar.
- Sin herramienta MCP nueva: es solo dibujo.

# Filem 0.11.1

- **Seleccionar se ve más claro:** al seleccionar, cada icono muestra un círculo arriba a la derecha; al marcarlo, la
  esquina del icono se curva alrededor del check con un borde del color de acento (con una animación corta). Igual en
  lista y en cuadrícula.
- Sin herramienta MCP ni intención en Arka: es solo dibujo, no cambia qué se puede hacer.

# Filem 0.11.0

- **Recargar con barra de carga:** al tocar «Recargar» en Reciente aparece una barra que avisa que se está cargando,
  también cuando ya hay archivos en la lista, y desaparece al terminar.

# Filem 0.10.0: conexión IPC con Gateway Hub

- **Sin Modo MCP, relay ni tokens:** las herramientas de Filem solo llegan a **Arka (Gateway Hub)** por IPC nativo de
  Android firmado (`FAMILIA.md` §3): solo el paquete oficial de Arka con la misma firma, cada petición firmada con
  HMAC-SHA256 por sesión y sin puertos ni enlace público.
- **Ajustes › «Conexión IPC con Gateway Hub»:** un interruptor (apagado de fábrica), «Ir al Hub» y las últimas llamadas
  (cuándo, qué herramienta, resultado; nunca argumentos ni respuestas). Si Arka deja de llegar a Filem, enciéndelo.
- Se borran del teléfono el token y la clave del relay que guardaba la versión anterior.
- **Sin permiso de internet:** Filem ya no lo necesita.

# Filem 0.9.0

- **Nuevo: «Recargar» en Reciente** (junto a Filtrar): vuelve a leer los archivos de los últimos 30 días, así aparece
  al momento uno que otra app acaba de guardar.
- **Historial de accesos del Modo MCP:** cada petición que llega por el enlace público, o desde otra app del
  teléfono, queda anotada: cuándo, desde qué dirección, la respuesta (401 token equivocado, 429 demasiadas…) y qué
  herramienta se pidió; nunca el token ni los argumentos. Las últimas 200, solo en el teléfono y fuera de copias.
  Solo Arka (misma firma) lo lee y lo muestra en MCP › Puertos, con aviso si alguien insiste. Esta app no abre
  ningún puerto: solo el hub, con su token, llega a ella por el relay.

# Filem 0.8.0

- **Ajustes de Stone, compartidos por toda la familia** (módulo `familia`, el mismo código en todas las apps): Ajustes
  suma **Personalización** (Temas y personalización, **Pantalla inmersiva**, Idioma), **Sistema** (Modo MCP, que abre Arka) y **Ayuda y
  acerca de Filem** (**Opiniones y sugerencias**, **Sobre Filem**).
- **Temas y personalización** en su propia página, como en Stone: vista previa en vivo, tema, color de acento con la
  paleta y el mezclador **«Mío»** (cualquier color), **tamaño de letra**, icono de la app y «Restablecer personalización».
- **Nueva: Pantalla inmersiva**: oculta las barras del sistema en toda la app (apagada de fábrica). Android las muestra
  un instante al deslizar desde el borde.
- **Nuevo: Idioma** dentro de la app (Español o English); se abre de nuevo en el elegido.
- **Nueva: Opiniones y sugerencias** (de Stone): reportar error (con categoría), sugerir función o enviar opinión, hasta
  4 capturas y, si quieres, versión, Android y pantalla. Nada se envía solo: eliges la app para compartirlo.
- **Nuevo: Agitar para reportar** (encendido de fábrica, se apaga en Opiniones y sugerencias): una sacudida deliberada
  abre «Reportar error» con la captura de lo que estabas viendo ya adjunta (queda en la memoria temporal de la app).
- **Nueva: Sobre Filem**: icono, versión, Calificarnos (GitHub), Política de privacidad, Términos de servicio y Licencias
  de código abierto.

