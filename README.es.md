# GlanceNative

[English](README.md) · **Español**

GlanceNative es una app Android compañera para gafas inteligentes: lleva a tu campo de visión notificaciones contextuales, un HUD personalizable y filtros a tu medida. Se está preparando para publicarse como código abierto. Hoy funciona con las **Even G2**, junto con el plugin **GlanceNative for Even G2**, que se ejecuta dentro de Even App.

> **Proyecto independiente.** GlanceNative no está desarrollado, patrocinado ni avalado por Even Realities, ni afiliado a ella. «Even», «Even Realities», «Even G2», «Even App» y «Even Hub» son de sus titulares y se citan solo para indicar compatibilidad.

> **Estado: candidata Beta 0.9.2, sin publicar.** Código actual: Android 0.9.2 y plugin 0.1.17 ([notas de versión](docs/release-notes-0.9.2.es.md)). Todavía no hay descargas públicas y **no se ha concedido ninguna licencia** (ver [Licencia](#licencia)). El proyecto se llamaba antes «Even Intelligence».

## Qué hace

- **Tú eliges qué llega a las gafas.** Ninguna app está autorizada por defecto. Cada una tiene su nivel: L0 nada, L1 solo que hay un aviso, L2 título, L3 título y texto, L4 campos estándar.
- **Presentación contextual** para transporte, navegación, entrenamiento y descansos, temporizadores, mensajes, llamadas y multimedia. Muestra solo lo que dice el aviso; nunca inventa lo que falta.
- **HUD personalizable.** Mueve el título, el reloj, las baterías, el icono y el texto. Una distribución General se hereda en todas las categorías, salvo en las que tengan la suya. Los iconos se pueden redibujar en pixel-art.
- **Reglas de filtros y filtros propios.** Enséñale que «esperando línea» es un autobús, para todas las apps o solo para algunas. Prueba la regla antes de guardarla y valora después si funcionó.
- **Tarjetas fijadas y avisos temporales**, con prioridad por app.
- **Tema claro, oscuro o del sistema.** Fotos opcionales de tus propias gafas. Sin anuncios, cuentas ni funciones de pago.

## Compatibilidad

| | |
| --- | --- |
| Teléfono | Android 8.0 (API 26) o posterior |
| Gafas | Even G2, configuradas en Even App |
| Even App | 2.2.10 o posterior, con plugins de Even Hub |
| Idioma de la interfaz | Español |
| Probado de verdad | Un teléfono Android físico con Even G2 reales, y emuladores Android (API 36 y 37) |

No se han probado otros teléfonos. No se promete compatibilidad con todas las apps ni con todos los fabricantes.

## Instalar y configurar

- [Guía de instalación](docs/installation.es.md), sin conocimientos de programación: instalar, dar acceso, vincular la app con el plugin, comprobar la conexión y recibir el primer aviso.
- [Compilarlo tú](docs/building.md) (en inglés).

En breve: instala la app y el plugin, permite el acceso a notificaciones en Android, elige una app y su nivel, crea el vínculo privado en **Sesión**, pégalo una vez en el plugin y activa la conexión. La tarjeta **Primeros pasos** indica el siguiente paso.

## Personalizar

- **HUD:** botón de lápiz en Sesión → *Personalización del HUD*.
- **Filtros y reglas:** botón de lápiz → *Reglas de filtros*. Las reglas solo leen apps en L3 o L4. Una regla elige el filtro; nunca añade datos.

## Privacidad y funcionamiento local

Los avisos se procesan en tu teléfono y su texto se guarda **solo en memoria**. No se han encontrado conexiones salientes en el código de la app Android: entrega el contenido autorizado al plugin por un canal autenticado dentro del teléfono (`127.0.0.1:4179`). Lo que muestran las gafas **sí pasa por Even App** y por su conexión con ellas, según las condiciones de Even Realities. Este proyecto no añade telemetría. Detalle: [PRIVACY.es.md](PRIVACY.es.md).

## Limitaciones conocidas

- La interfaz está solo en español.
- Hasta 8 apps configuradas a la vez.
- Desde L1, Even App puede recibir el nombre de paquete de cada app autorizada ([PRIVACY.es.md](PRIVACY.es.md)).
- Las gafas no confirman lo que dibujan; «enviado» significa que el plugin lo recibió.
- Tus filtros propios comparten la distribución de *Notificaciones*.
- En L4, las reglas no inspeccionan mensajes con estilo de chat, llamadas ni multimedia.
- Solo una app instalada puede usar a la vez el puerto local 4179.
- Con los ajustes por defecto, al bloquear el teléfono se detiene la recepción y se pide al SDK vaciar las gafas; normalmente continúa al volver. En la 0.9.2 no se ha verificado físicamente. Se puede cambiar en el plugin, hasta donde Even App y Android lo mantengan en marcha.
- En Android 15 o posterior, el propio Android oculta los avisos en los que detecta códigos de un solo uso.
- Algunos fabricantes detienen las apps en segundo plano y eso puede cortar la conexión. No se ha medido la autonomía.

La compatibilidad con otras plataformas (por ejemplo, MentraOS) **no está disponible**. Es solo una posible línea futura.

## Ayuda

- **Solución de problemas:** Ajustes → Diagnóstico → *Solución de problemas*, y la [guía de instalación](docs/installation.es.md#si-algo-no-funciona).
- **Reportar un problema:** [formulario externo](https://docs.google.com/forms/d/e/1FAIpQLScm2mD9zT83xO_x-bN5mTavqEZsrNEkXUIpwGjGo9g6tmKu7A/viewform?usp=header) (el mantenedor aún lo está preparando). No incluyas nunca el contenido de avisos, códigos de vínculo, contraseñas ni registros sin revisar.
- **Seguridad:** [SECURITY.es.md](SECURITY.es.md).
- **Apoyar el proyecto:** GlanceNative es y seguirá siendo gratuita. Aportaciones voluntarias: [Ko-fi](https://ko-fi.com/coda31641yt) (el mantenedor aún lo está preparando).

## Desarrollo

[Arquitectura](docs/architecture.md) · [Compilar y probar](docs/building.md) · [Contribuir](CONTRIBUTING.md) · [Publicación](docs/releasing.md) · [Notas de la 0.9.2](docs/release-notes-0.9.2.es.md) · [Cambios](CHANGELOG.es.md)

## Licencia

**Pendiente.** Mientras no exista un archivo `LICENSE`, este código no se ofrece bajo ninguna licencia de código abierto. Lo que falta por decidir está en [LICENSE-STATUS.md](LICENSE-STATUS.md). Los componentes de terceros conservan sus licencias: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
