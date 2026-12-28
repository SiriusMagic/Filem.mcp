# Pendiente

- Probar «Enviar a otro teléfono» (1.2.0) con dos teléfonos: una carpeta con miles de fotos, y que Stone Drop siga leyendo con Filem cerrado.
- Probar en un teléfono real el motor en Rust de la 1.1.0 (velocidad y archivos grandes) y lo de 1.0.1: las notificaciones de lo que pide Arka, su confirmación con carpetas grandes y la conexión que caduca.
- Carpeta segura (como la Bóveda de Luma, con el bloqueo del teléfono).
- Miniaturas de video y PDF; tema claro.
- Tarjeta SD y USB en «Todo el almacenamiento».
- Archivos con contraseña, y RAR: el lector libre que hay (`rarchive`) se hizo mirando el código de UnRAR, con licencia propia; falta decidir si se usa.
- Copiar y mover con el motor en Rust.
- Abrir un ZIP que llega desde otra app («Abrir con» Filem): habría que copiarlo antes a la caché.
- Marca «instalada» en los APK: sin `QUERY_ALL_PACKAGES` Android no deja ver qué apps hay; no se pedirá ese permiso.
- Papelera en cada volumen (SD/USB), con la tarjeta SD.
- Guardar estados de apps de mensajería: lee una carpeta oculta de otra app; queda fuera por privacidad.
- Arrastrar y soltar entre ventanas; widget de recientes (hoy, la tarjeta de Inicio).
- Limpieza de «basura», sonido al borrar y conexión con el PC: dependen de servicios del fabricante; sin alternativa local.
- Guía para insertar la tarjeta SD: va con la tarjeta SD (hoy Filem solo ve el almacenamiento interno).
- Rechazar archivos de más de 4 GB hacia una memoria FAT32: solo hace falta con SD o USB; el almacenamiento interno no es FAT32.
- Renombrar «.ogg1» a «.ogg» al pegar: es un archivo temporal de la grabadora de otro fabricante; sin un caso real en Filem, no se toca el nombre de nada al pegar.
