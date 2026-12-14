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

