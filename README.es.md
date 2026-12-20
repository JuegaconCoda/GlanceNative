# GlanceNative

<p align="center"><img src="docs/assets/banner-es.png" alt="GlanceNative: tus notificaciones de Android, filtradas por ti, en verde en las gafas Even G2" width="100%"></p>

[English](README.md) · **Español**

![Version 1.0.0](https://img.shields.io/badge/version-1.0.0-2ea44f) ![License GPL-3.0](https://img.shields.io/badge/license-GPL--3.0--only-blue) ![Android and Even G2](https://img.shields.io/badge/platform-Android%20%2B%20Even%20G2-0a7a2f)

**Tus notificaciones de Android, filtradas por ti, en tus gafas Even G2.**

<p align="center"><a href="https://github.com/JuegaconCoda/GlanceNative/releases/latest"><b>⬇ Descargar</b></a> &nbsp;·&nbsp; <a href="https://juegaconcoda.github.io/GlanceNative/"><b>Web</b></a></p>

<p align="center">
  <img src="docs/assets/hud-navigation-1152.png" width="32%" alt="Vista de las gafas: una indicación de navegación, gira a la derecha en 150 metros">
  <img src="docs/assets/hud-workout-1152.png" width="32%" alt="Vista de las gafas: una serie de entrenamiento, serie 2 de 4">
  <img src="docs/assets/hud-message-1152.png" width="32%" alt="Vista de las gafas: un mensaje de un contacto llamado Alex">
</p>

GlanceNative muestra en tus gafas **Even G2** las notificaciones que elijas de tu teléfono Android, filtradas en el propio teléfono con las reglas que tú pongas. Tiene dos partes que funcionan juntas: la app Android **GlanceNative** y el plugin de Even Hub **GlanceNative**, que se ejecuta dentro de Even App.

> **Proyecto independiente.** GlanceNative no es una app oficial de Even Realities. No está desarrollada, patrocinada ni avalada por Even Realities, ni afiliada a ella. «Even», «Even Realities», «Even G2», «Even App» y «Even Hub» son de sus titulares y se citan solo para indicar compatibilidad.

> **Versión 1.0.0.** Primera versión estable de la app Android, que funciona con el plugin 1.0.0 ([cambios](CHANGELOG.es.md)). Es software libre mantenido por una sola persona: aún puede fallar en teléfonos distintos de los probados, así que no dependas solo de lo que muestran las gafas para nada importante. Si tenías una versión anterior a la 0.9.6, tienes que [desinstalarla antes](#cambio-de-certificado-de-firma), en **todos** los usuarios y perfiles del teléfono. El proyecto se llamaba antes «Even Intelligence».

<!-- RELEASE-PENDING:start -->
> **Estado de la publicación.** La versión 1.0.0 se publicará en la página Releases cuando Even Hub apruebe el plugin. Hasta entonces, la descarga más reciente es la **0.9.6**, que tiene el mismo certificado y funciona con el mismo plugin; la 1.0.0 la actualiza después encima. El SHA-256 de `GlanceNative-0.9.6.apk` es `4256a6c3554663ff6ceb9ba9394d6e3967064ca42a69647a14abc375ee2b213d`; el valor de la 1.0.0 de más abajo solo vale cuando la 1.0.0 esté publicada.
<!-- RELEASE-PENDING:end -->

## Qué hace

- **Tú eliges qué llega a las gafas.** Ninguna app está autorizada por defecto. Cada una tiene su nivel: L0 nada, L1 solo que hay un aviso, L2 título, L3 título y texto, L4 campos estándar.
- **Presentación contextual** para transporte, navegación, entrenamiento y descansos, temporizadores, mensajes, llamadas y multimedia. Muestra solo lo que dice el aviso; nunca inventa lo que falta.
- **HUD personalizable.** Mueve el título, el reloj, las baterías, el icono y el texto. Una distribución General se hereda en todas las categorías, salvo en las que tengan la suya. Los iconos se pueden redibujar en pixel-art.
- **Reglas de filtros y filtros propios.** Enséñale que «esperando línea» es un autobús, para todas las apps o solo para algunas. Prueba la regla antes de guardarla y valora después si funcionó.
- **Tarjetas fijadas y avisos temporales**, con prioridad por app.
- **Tema claro, oscuro o del sistema.** Fotos opcionales de tus propias gafas. Sin anuncios, cuentas ni funciones de pago.

## Capturas

Maquetas con datos de ejemplo: el texto es inventado y el fondo es una ilustración desenfocada. Fondos de las ilustraciones generados con IA. En las gafas reales ves el texto verde sobre lo que tienes delante. Los nombres de las apps son solo ejemplos de fuentes de avisos; no implican ninguna afiliación.

<table>
<tr>
<td align="center"><img src="docs/assets/hud-navigation.webp" width="400" alt="Maqueta de la pantalla de las gafas: Organic Maps indica girar a la derecha en 150 m, sobre una calle desenfocada"><br><sub>Navegación</sub></td>
<td align="center"><img src="docs/assets/hud-workout.webp" width="400" alt="Maqueta de la pantalla de las gafas: tarjeta de Hevy, sentadilla, serie 2 de 4, 8 a 10 repeticiones con 20 kg, sobre un gimnasio desenfocado"><br><sub>Entrenamiento</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/assets/hud-message.webp" width="400" alt="Maqueta de la pantalla de las gafas: un mensaje de WhatsApp de Alex que dice que ya está en la entrada, sobre un salón desenfocado"><br><sub>Mensaje en nivel L3</sub></td>
<td align="center"><img src="docs/assets/hud-bus.webp" width="400" alt="Maqueta de la pantalla de las gafas: tarjeta de Moovit, línea B12, subir en Plaza del Parque, destino Museo del Río, sobre una parada de autobús desenfocada"><br><sub>Autobús</sub></td>
</tr>
</table>

## Demostración del plugin

Capturas del modo demostración del plugin, tomadas en el simulador de Even Hub con datos inventados. Todas las pantallas dicen DEMO. El fondo oscuro es solo para la imagen: en las gafas reales ves el texto verde sobre lo que tienes delante.

<p align="center">
  <img src="docs/assets/demo-es-message.png" width="32%" alt="Pantalla simulada de las gafas, modo demostración: un mensaje de Laura que propone quedar a las 7 en la plaza">
  <img src="docs/assets/demo-es-roundabout.png" width="32%" alt="Pantalla simulada de las gafas, modo demostración: en la rotonda, toma la segunda salida, con el icono de rotonda">
  <img src="docs/assets/demo-es-rest.png" width="32%" alt="Pantalla simulada de las gafas, modo demostración: un descanso entre series con cuenta atrás">
</p>

## Requisitos

| | |
| --- | --- |
| Teléfono | Android 8.0 (API 26) o posterior |
| Gafas | Even G2, configuradas en Even App |
| Even App | 2.2.10 o posterior, con plugins de Even Hub |
| Idioma de la interfaz | Inglés y español |
| Probado de verdad | **Dos teléfonos: un Google Pixel 9 y un Nothing Phone (2)**, con Even G2 reales; y emuladores Android (API 36 y 37) |

No se han probado otros teléfonos, y algunos fabricantes restringen las apps en segundo plano. No se promete compatibilidad con todos los teléfonos, apps ni fabricantes.

## Instalar

**[⬇ Descargar la última versión](https://github.com/JuegaconCoda/GlanceNative/releases/latest)** (página de Releases de este repositorio).

La [guía de instalación](docs/installation.es.md) completa, paso a paso, no exige saber programar y da el nombre de cada botón en español y en inglés. En breve:

1. **Descarga el APK** `GlanceNative-1.0.0.apk` desde la página [Releases](../../releases) de este repositorio. Descárgalo solo de ahí.
2. **Comprueba su SHA-256** antes de abrirlo (sección siguiente). Si no coincide, no lo instales.
3. **Instálalo.** Android te pedirá permitir la instalación desde el navegador o el gestor de archivos; puedes retirar ese permiso después. No desactives Play Protect ni otras protecciones.
4. **Permite el acceso a notificaciones:** GlanceNative → **Inicio** (*Home*) → *Abrir acceso de Android* (*Open Android access*). En **Android 13 o posterior** este ajuste puede aparecer como *restringido*, porque la app no viene de una tienda: Ajustes → Aplicaciones → GlanceNative → Más (⋮) → *Permitir ajustes restringidos*, y vuelve a intentarlo. Hazlo solo si el SHA-256 coincidió. El texto y el lugar cambian según el fabricante ([detalles](docs/installation.es.md#3-permite-el-acceso-a-notificaciones)).
5. **Consigue el plugin** (ver [Acceso al plugin](#acceso-al-plugin)) y vincula la app con el plugin como explica la guía.

**¿Tenías una versión anterior a la 0.9.6?** [Desinstálala antes](docs/installation.es.md#si-tenías-una-versión-anterior-a-la-096-desinstálala-de-todos-los-usuarios-y-perfiles), en **todos** los usuarios y perfiles del teléfono (usuario principal, otros usuarios, Espacio privado y perfil de trabajo).

### Comprobar el SHA-256

El valor esperado está en las notas de la versión de la página Releases y en `SHA256SUMS.txt`, adjunto a la misma versión. Compara todos los caracteres.

- **Windows** (PowerShell, en la carpeta donde lo descargaste):
  ```powershell
  Get-FileHash .\GlanceNative-1.0.0.apk -Algorithm SHA256
  ```
- **macOS** (Terminal):
  ```sh
  shasum -a 256 GlanceNative-1.0.0.apk
  ```
- **Linux:** `sha256sum GlanceNative-1.0.0.apk`
- **Android:** no trae ninguna herramienta. Compruébalo en un ordenador o con un gestor de archivos que muestre sumas SHA-256.

SHA-256 de `GlanceNative-1.0.0.apk`:

`6d6fb8376e74fdfc488a53a26aef11e1dcff3b9a6601faf4660d03fb28a82bf3`

El APK oficial va firmado con el certificado cuyo SHA-256 es `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99` (compruébalo con `apksigner verify --print-certs`: [SECURITY.es.md](SECURITY.es.md#verificar-un-apk-oficial)). También puedes [compilarlo tú](docs/building.md) y compararlo: el APK sin firmar compilado desde este repositorio es idéntico byte a byte al del mantenedor ([cómo](docs/releasing.md#verifying-against-this-source), en inglés).

### Cambio de certificado de firma

Desde la **0.9.6** (19 de diciembre de 2026) el APK oficial va firmado con un certificado nuevo, porque la clave del antiguo ya no se podía usar. El nombre del paquete sigue siendo `com.glancenative`. La versión 1.0.0 usa el mismo certificado que la 0.9.6, así que **actualiza la 0.9.6 encima**, sin desinstalar.

- SHA-256 del certificado actual (0.9.6 y posteriores): `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`
- SHA-256 del certificado antiguo (0.9.0 a 0.9.5; solo se publicó la 0.9.2): `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. Un APK firmado con él y posterior a la 0.9.5 no es oficial.

Android no actualiza una app firmada con otra clave. Si tienes la 0.9.2 (o cualquier compilación anterior a la 0.9.6), **desinstálala antes de instalar**, [en todos los usuarios y perfiles](docs/installation.es.md#si-tenías-una-versión-anterior-a-la-096-desinstálala-de-todos-los-usuarios-y-perfiles) del teléfono: se pierde su configuración, así que después vuelve a vincular la app y el plugin.

## Acceso al plugin

El plugin **GlanceNative** (identificador de Even Hub `com.glancenative.hub`, versión 1.0.0) es la parte que se ejecuta dentro de Even App. Es una app nueva de Even Hub: la anterior ya no se usa, así que el vínculo se crea de nuevo.

<!-- EVEN-HUB-REVIEW:start -->
**Estado: pendiente de la revisión de Even Hub.** Todavía no está en el catálogo público. Hasta que lo aprueben, se consigue en una Beta privada, por invitación:

1. Escribe a **glancenative@gmail.com**, desde cualquier dirección, indicando **el correo de tu cuenta de Even** (el que usas en Even App).
2. El mantenedor añade esa cuenta a la Beta del plugin a mano. No hay un plazo fijo: puede tardar unos días.
3. Cuando te añada, acepta la invitación en Even App e instala el plugin desde ahí.

**No publiques tu correo en un Issue**: los Issues son públicos. Tu dirección solo se usa para darte acceso a la Beta, y puedes pedir que se borre en esa misma dirección ([PRIVACY.es.md](PRIVACY.es.md)).
<!-- EVEN-HUB-REVIEW:end -->

Sin vínculo con la app Android, el plugin ofrece **Ver demostración**: un recorrido por sus pantallas principales con datos inventados, marcado DEMO, sin red y sin notificaciones.

## Privacidad

Las notificaciones se procesan en tu teléfono y su texto se guarda **solo en memoria**; el proyecto no tiene servidores ni telemetría. Pero lo que muestran las gafas **pasa por Even App**, que es de Even Realities y sigue sus propias condiciones. Detalles: [PRIVACY.es.md](PRIVACY.es.md).

## Limitaciones conocidas

- La interfaz está **en inglés y en español** (app y plugin). Los diagnósticos técnicos de las compilaciones de desarrollo solo están en español.
- **Hasta 8 apps** configuradas a la vez.
- **El nombre de paquete llega a Even App.** Desde L1, Even App puede recibir el nombre de paquete (por ejemplo, `com.whatsapp`) de cada app autorizada, aunque no se envíe texto. Sustituirlo por un alias opaco está previsto para la 1.1, sin fecha comprometida ([PRIVACY.es.md](PRIVACY.es.md)).
- **La conexión es local.** La app y el plugin hablan por `127.0.0.1`, puerto 4179, dentro del teléfono; la app no envía nada a Internet. Solo una app instalada puede usar ese puerto a la vez.
- **Teléfono bloqueado: sin verificar del todo.** Con los ajustes por defecto, el plugin deja de recibir al bloquear el teléfono y pide borrar las gafas, y normalmente se reanuda al volver. No se ha verificado del todo con hardware real.
- **Probada en dos modelos de teléfono** (Pixel 9 y Nothing Phone (2)). Otros fabricantes pueden detener apps en segundo plano y cortar la conexión. No se ha medido el consumo de batería.
- **Tope de tarjetas:** la app conserva hasta 8 notificaciones a la vez. Si llega una nueva con el tope lleno, se descarta la más antigua que no esté fijada, ni sea la tarjeta principal ni el aviso que se está leyendo.
- Las gafas no confirman lo que dibujan: «enviado» significa que el plugin lo recibió.
- Tus filtros propios comparten la distribución de *Notificaciones*. Las reglas no inspeccionan mensajes de chat, llamadas ni multimedia en L4.
- En Android 15 o posterior, el propio Android oculta los avisos en los que detecta códigos de un solo uso.

La compatibilidad con otras gafas o plataformas (por ejemplo, MentraOS) **no está disponible**. Es solo una posible línea de trabajo futura.

## Reportar un problema

- **Fallos e ideas:** abre un [Issue](../../issues/new/choose) con el formulario. No incluyas nunca el contenido de avisos, nombres de contactos, códigos de vínculo (`EIO.…`), contraseñas, claves ni capturas con datos personales. El botón *Reportar un problema* de la app abre un formulario aparte (Google Forms) que gestiona el mantenedor; el canal principal son los Issues.
- **Problemas de seguridad:** nunca en un Issue. Lee [SECURITY.es.md](SECURITY.es.md) y escribe a glancenative@gmail.com.
- **Solución de problemas:** Ajustes → Diagnóstico → *Solución de problemas*, y la [guía de instalación](docs/installation.es.md#si-algo-no-funciona).

La ayuda es voluntaria y sin plazos de respuesta garantizados.

## Apoyar el proyecto (opcional)

GlanceNative es y seguirá siendo gratuita, sin funciones de pago. Si quieres, puedes hacer una aportación voluntaria en [Ko-fi](https://ko-fi.com/coda31641yt). No da funciones ni prioridad extra.

## Desarrollo

[Arquitectura](docs/architecture.md) · [Compilar y probar](docs/building.md) · [Contribuir](CONTRIBUTING.es.md) · [Publicar versiones](docs/releasing.md) · [Cambios](CHANGELOG.es.md)

Los documentos técnicos están en inglés.

## Licencia

© 2026 Coda

GlanceNative es software libre, con licencia **GNU General Public License, versión 3 únicamente** (`GPL-3.0-only`). Puedes usarlo, estudiarlo, compartirlo y modificarlo con las condiciones de [LICENSE](LICENSE) (texto oficial, en inglés). Se ofrece **sin ninguna garantía**.

Los componentes de terceros conservan sus licencias: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). El plugin compilado contiene además el SDK de Even Hub de Even Realities (MIT), que Even Realities distribuye solo en forma minificada, sin su código fuente; no forma parte de este repositorio.

---

Creado por Coda · github.com/JuegaconCoda
