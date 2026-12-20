# Privacidad

[English](PRIVACY.md) · **Español**

> Se aplica a la app Android 1.0.0 y al plugin 1.0.0 (ID de Even Hub `com.glancenative.hub`); el modo demostración del plugin solo usa datos inventados incluidos en el propio plugin. Describe el comportamiento verificado de este código. No ha tenido revisión jurídica.
>
> **Responsable:** el mantenedor de GlanceNative, un desarrollador voluntario particular que publica con el nombre del proyecto. **Contacto de privacidad:** glancenative@gmail.com.

## Quién trata qué

GlanceNative tiene una app Android y un plugin que se ejecuta dentro de Even App, en el mismo teléfono. El proyecto no tiene servidores y no recibe datos de los usuarios. Even App, Even Hub, el SDK y las gafas son de Even Realities y siguen sus propias condiciones.

## Flujos de datos

| De → a | Qué | Cómo |
| --- | --- | --- |
| Android → GlanceNative | Todos los avisos, mientras el acceso esté activado. Los de apps no autorizadas se descartan por su nombre de paquete, antes de leer sus campos | Servicio de escucha del sistema |
| Android → GlanceNative | Nombres e iconos de las apps instaladas que aparecen en el lanzador, para que elijas | Lista de paquetes del sistema; no se envía |
| GlanceNative → plugin | Solo lo que permite el nivel de cada app (ver *Qué sale de la app Android*) | HTTP firmado en `127.0.0.1:4179`, dentro del teléfono |
| Plugin → Even App y gafas | El texto y los iconos que se muestran | SDK de Even Hub, según las condiciones de Even Realities |
| Even App → plugin | Modelo, número de serie, conexión y batería de las gafas y del anillo, cómo se abrió el plugin, gestos y eventos de menú o de salida, y el código de vínculo y las preferencias que el plugin guardó allí. Se usan en memoria | SDK de Even Hub |
| GlanceNative → portapapeles | El código de vínculo, solo cuando pulsas para copiarlo. Se marca como sensible y la app **no** lo borra: otro software que pueda leer tu portapapeles, o su sincronización, podría obtenerlo. *Desvincular* lo revoca | Portapapeles del sistema |
| GlanceNative → navegador | Una dirección fija, solo cuando la pulsas (formulario o Ko-fi). Sin datos adjuntos | Tu navegador |
| Tú → mantenedor | Solo lo que decidas enviar: el correo de tu cuenta de Even para pedir acceso al plugin, y los reportes que escribas | Correo o GitHub, por ti |

No se ha encontrado en el código otro flujo que salga de la app Android. Las bibliotecas y el SDK cerrado de Even Hub no se han auditado línea a línea.

## Acceso a notificaciones

Android solo deja leer notificaciones a una app si **tú** la activas en los ajustes del sistema. Mientras está activada, Android entrega todos los avisos al servicio de escucha; GlanceNative descarta los de apps no autorizadas antes de leer su contenido. Puedes retirar el acceso cuando quieras. En Android 15 o posterior, Android oculta el contenido de los avisos en los que detecta códigos de un solo uso; GlanceNative no intenta obtenerlo.

| Nivel | Qué se lee y puede enviarse a las gafas |
| --- | --- |
| L0 (por defecto) | Nada: se descarta antes de leer sus campos |
| L1 | Que hay un aviso y de qué app: nombre del paquete, nombre visible, si es nuevo, actualizado o retirado, su versión y su hora de recepción. Ningún campo de texto |
| L2 | Además, el título y el título ampliado, y lo que GlanceNative interpreta a partir de ellos y del ritmo al que llegan (por ejemplo, el tipo de aviso o un ejercicio) |
| L3 | Además, el texto y lo que se interpreta de él |
| L4 | Además, los demás campos estándar (texto ampliado, líneas, subtexto, resumen, información) y datos técnicos: categoría, alias del canal, importancia, si es continuo, temporizadores, marcas, antigüedad, y número y tipo de acciones (no su texto); y la plantilla y el estado deducidos de ellos (mensaje, llamada, multimedia). Con *Lectura ampliada* activada para esa app, además el texto público que se describe abajo |

**Límites.** Al leer: hasta 4096 caracteres por campo y 8 líneas de 512. Al enviar: hasta 256 caracteres de texto y texto ampliado, 128 de los demás campos, y 4 líneas. Los valores interpretados se envían aparte (hasta 160 caracteres cada uno; 120 en los campos del HUD) y pueden proceder de cualquier parte del texto leído, incluida la *Lectura ampliada*.

***Lectura ampliada*** (solo en L4, opcional por app, Android 11 o posterior) lee además el mensaje más reciente y el título de la conversación en los avisos de tipo chat (Android puede descodificar en memoria datos del remitente y de adjuntos al hacerlo) y, cuando el texto estándar no basta o en rutas, el texto que dibujan las vistas públicas del aviso en un proceso aparte. Límites: 6 textos de 256 caracteres y 1024 en total al dibujar; se envían hasta 4 textos de 192 caracteres.

Para gestionar los avisos de una app autorizada, GlanceNative usa también en memoria datos técnicos como su clave, grupo, tiempos, marcas, clasificación, estilo y progreso.

## Permisos

`INTERNET`, que Android exige para abrir el servidor local. Solo escucha en `127.0.0.1` y no se han encontrado conexiones salientes en el código de la app. No se pide permiso de almacenamiento, ubicación, contactos ni cámara. AndroidX añade un permiso interno que mantiene privados sus receptores.

**Permiso del plugin (Even Hub).** El plugin declara un único permiso en su `app.json`: `network`, con una sola dirección permitida, `http://127.0.0.1:4179`, el servidor local de la app GlanceNative del mismo teléfono. Se usa solo para hablar con esa app por esta conexión local. En el código del plugin las únicas peticiones de red van a esa dirección; ninguna va a internet. El plugin no declara ningún otro permiso (ni ubicación, ni micrófono, ni cámara, ni álbum). Esto describe el código del propio plugin: Even App y el SDK de Even Hub son cerrados y no se han auditado (véase *Even App y las gafas*). El plugin también muestra como texto la dirección de la página de descarga de este proyecto; no la abre ni la solicita.

## Qué se guarda en el teléfono

| Dato | Almacenamiento | Contiene texto de avisos |
| --- | --- | --- |
| Contenido de los avisos | Solo en memoria, con límites (la sesión y un tope de avisos recordados, no un temporizador: mientras la notificación de origen sigue activa se conserva su última indicación); se descarta al detener la conexión, retirar el acceso, bajar el nivel o desvincular | Sí, solo mientras está en memoria |
| Ajustes por app, vínculo con el plugin y su origen | Privado y cifrado (AES-GCM, Android Keystore). No va cifrada una marca de un byte que indica que la conexión debe continuar | No |
| Reglas y filtros propios | Privado | Solo las expresiones y nombres que escribes; también las apps que seleccionas |
| Estadísticas de reglas | Privado | No: id de la regla, versiones, número de coincidencias, día aproximado, tu respuesta y hasta cuándo se aplaza |
| Diseños e iconos del HUD (con los nombres que les das), tema, guía oculta o no, protección de pantalla | Privado | No |
| Imágenes de tus gafas | Copia privada de los archivos que eliges | Lo que contengan tus imágenes |

Las copias de seguridad y la transferencia entre dispositivos están desactivadas para todo ello. *Probar regla* usa solo el texto que escribes y no lo escribe en los archivos de la app; Android puede conservarlo temporalmente como estado de la pantalla.

## Qué sale de la app Android

Solo hacia el plugin, dentro del teléfono, por un canal local autenticado: los campos que permite el nivel de cada app, **el nombre de paquete de la app autorizada**, su nombre visible, alias en lugar de los identificadores nativos de avisos y canales, el icono, la plantilla, tu diseño del HUD y, si la activas, la batería del teléfono. No se envían reglas, nombres de filtros ni estadísticas.

**El nombre de paquete llega a Even App.** El plugin se ejecuta dentro de Even App, así que Even App puede recibir el nombre de paquete (por ejemplo, `com.whatsapp`) de cada app autorizada desde L1, aunque no se envíe ningún texto. Es una limitación conocida de la versión 1.0. Sustituirlo por un alias opaco por app está previsto para la 1.1, sin fecha comprometida.

## Even App y las gafas

**El texto que muestran las gafas pasa por Even App, por su SDK y por su conexión con ellas.** El SDK se distribuye ofuscado, así que GlanceNative no puede verificar ni garantizar qué hacen con él. Mediante el SDK, el plugin guarda en Even App su código de vínculo y sus preferencias. GlanceNative no controla cómo protege Even App ese almacenamiento.

Por defecto, cuando Even App se oculta o se bloquea el teléfono, el plugin se detiene y pide al SDK que vacíe las gafas, salvo si constan desconectadas o su menú está abierto. No puede garantizar que se vacíen. Si activas la recepción oculta, **el texto autorizado puede seguir visible en las gafas con el teléfono bloqueado**.

## Diagnósticos y enlaces externos

Los diagnósticos muestran estados, códigos fijos y contadores, sin texto de avisos, y no se envían. El formulario de reportes (Google Forms) y Ko-fi se abren en tu navegador solo si los pulsas; la app no adjunta nada. Esos servicios tratan lo que introduzcas según sus condiciones.

## Tus opciones y eliminación

- Bajar el nivel de una app, quitarla, detener la conexión o retirar el acceso descarta su contenido en memoria.
- *Desvincular* revoca el código de vínculo. Se conservan los ajustes de tus apps. La copia del código en Even App se borra aparte, con *Olvidar* en el plugin.
- Eliminar una regla elimina sus estadísticas. Eliminar un filtro conserva sus reglas, inactivas, hasta que las elimines. Las respuestas sobre reglas se pueden restablecer.
- *Quitar* elimina una imagen de tus gafas.
- Desinstalar elimina todos los datos de la app. Los del plugin siguen en Even App hasta que los quites allí.

## Contacto con el proyecto y acceso al plugin

Mientras el plugin esté pendiente de la revisión de Even Hub y solo disponible en una Beta privada, lo consigues escribiendo a glancenative@gmail.com con el correo de tu cuenta de Even. El mantenedor lo usa solo para añadirte a la Beta del plugin en Even Hub (donde lo trata Even Realities según sus condiciones) y, si lo pides, para avisarte de versiones nuevas. No se publica, no se vende ni se comparte con nadie más, y nunca se guarda en este repositorio. Pide en esa misma dirección que se borre; eso también retira tu acceso a la Beta. Cuando el plugin esté en el catálogo público, no hará falta ningún correo para conseguirlo; esa dirección queda solo para contacto, avisos de seguridad y, si lo pides, novedades de versiones. No publiques tu dirección en un Issue público.

Los Issues de GitHub son públicos y se rigen por las condiciones de GitHub. El formulario *Reportar un problema* (Google Forms) lo trata Google según sus condiciones; el mantenedor lee las respuestas.

## Sin seguimiento

Este proyecto no añade telemetría, analíticas ni publicidad, y no vende datos. Entre sus dependencias declaradas no hay bibliotecas de analítica. Esto no dice nada de Even App, Even Hub, Android ni de tu navegador.
