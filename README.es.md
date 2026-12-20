# GlanceNative

<p align="center"><img src="docs/assets/banner-es.png" alt="GlanceNative: tus notificaciones de Android, filtradas por ti, en verde en las gafas Even G2" width="100%"></p>

[English](README.md) · **Español**

![Version 0.9.6](https://img.shields.io/badge/version-0.9.6-2ea44f) ![License GPL-3.0](https://img.shields.io/badge/license-GPL--3.0--only-blue) ![Android and Even G2](https://img.shields.io/badge/platform-Android%20%2B%20Even%20G2-0a7a2f) ![Public Beta](https://img.shields.io/badge/status-public%20beta-orange)

**Tus notificaciones de Android, filtradas por ti, en tus gafas Even G2.**

<p align="center"><a href="https://github.com/JuegaconCoda/GlanceNative/releases/latest"><b>⬇ Descargar la Beta</b></a> &nbsp;·&nbsp; <a href="https://juegaconcoda.github.io/GlanceNative/"><b>Web</b></a></p>

<p align="center">
  <img src="docs/assets/hud-navigation-1152.png" width="32%" alt="Vista de las gafas: una indicación de navegación, gira a la derecha en 150 metros">
  <img src="docs/assets/hud-workout-1152.png" width="32%" alt="Vista de las gafas: una serie de entrenamiento, serie 2 de 4">
  <img src="docs/assets/hud-message-1152.png" width="32%" alt="Vista de las gafas: un mensaje de un contacto llamado Alex">
</p>

GlanceNative muestra en tus gafas **Even G2** las notificaciones que elijas de tu teléfono Android, filtradas en el propio teléfono con las reglas que tú pongas. Tiene dos partes que funcionan juntas: la app Android **GlanceNative** y el plugin de Even Hub **GlanceNative**, que se ejecuta dentro de Even App.

> **Proyecto independiente.** GlanceNative no es una app oficial de Even Realities. No está desarrollada, patrocinada ni avalada por Even Realities, ni afiliada a ella. «Even», «Even Realities», «Even G2», «Even App» y «Even Hub» son de sus titulares y se citan solo para indicar compatibilidad.

> **Versión 0.9.6.** Sigue siendo software en pruebas: puede fallar y solo se ha probado en un modelo de teléfono. No dependas solo de lo que muestran las gafas para nada importante. Versiones actuales: app Android 0.9.6 y plugin 1.0.0 ([cambios](CHANGELOG.es.md)). La 0.9.6 tiene un certificado de firma nuevo: [desinstala antes las versiones anteriores](#cambio-de-certificado-de-firma). El proyecto se llamaba antes «Even Intelligence».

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

## Requisitos

| | |
| --- | --- |
| Teléfono | Android 8.0 (API 26) o posterior |
| Gafas | Even G2, configuradas en Even App |
| Even App | 2.2.10 o posterior, con plugins de Even Hub |
| Idioma de la interfaz | Inglés y español |
| Probado de verdad | **Un solo teléfono: un Nothing Phone (2)**, con Even G2 reales; y emuladores Android (API 36 y 37) |

No se han probado otros teléfonos. No se promete compatibilidad con todas las apps ni con todos los fabricantes.

## Instalar

**[⬇ Descargar la última Beta](https://github.com/JuegaconCoda/GlanceNative/releases/latest)** (página de Releases de este repositorio).

La [guía de instalación](docs/installation.es.md) completa, paso a paso, no exige saber programar. En breve:

1. **Descarga el APK** `GlanceNative-0.9.6.apk` desde la página [Releases](../../releases) de este repositorio. Descárgalo solo de ahí.
2. **Comprueba su SHA-256** antes de abrirlo (sección siguiente). Si no coincide, no lo instales.
3. **Instálalo.** Android te pedirá permitir la instalación desde el navegador o el gestor de archivos; puedes retirar ese permiso después. No desactives Play Protect ni otras protecciones.
4. **Permite el acceso a notificaciones:** GlanceNative → **Inicio** → *Abrir acceso de Android*. En **Android 13 o posterior** este ajuste puede aparecer como *restringido*, porque la app no viene de una tienda: Ajustes → Aplicaciones → GlanceNative → Más (⋮) → *Permitir ajustes restringidos*, y vuelve a intentarlo. Hazlo solo si el SHA-256 coincidió. El texto y el lugar cambian según el fabricante ([detalles](docs/installation.es.md#3-permite-el-acceso-a-notificaciones)).
5. **Consigue el plugin** (ver [Acceso al plugin](#acceso-al-plugin)) y vincula la app con el plugin como explica la guía.

### Comprobar el SHA-256

El valor esperado está en las notas de la versión de la página Releases y en `SHA256SUMS.txt`, adjunto a la misma versión. Compara todos los caracteres.

- **Windows** (PowerShell, en la carpeta donde lo descargaste):
  ```powershell
  Get-FileHash .\GlanceNative-0.9.6.apk -Algorithm SHA256
  ```
- **macOS** (Terminal):
  ```sh
  shasum -a 256 GlanceNative-0.9.6.apk
  ```
- **Linux:** `sha256sum GlanceNative-0.9.6.apk`
- **Android:** no trae ninguna herramienta. Compruébalo en un ordenador o con un gestor de archivos que muestre sumas SHA-256.

El APK oficial va firmado con el certificado cuyo SHA-256 es `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99` ([SECURITY.es.md](SECURITY.es.md#verificar-un-apk-oficial)). También puedes [compilarlo tú](docs/building.md) y compararlo: el APK sin firmar compilado desde este repositorio es idéntico byte a byte al del mantenedor ([cómo](docs/releasing.md#verifying-against-this-source), en inglés).

### Cambio de certificado de firma

Desde la **0.9.6** (19 de diciembre de 2026) el APK oficial va firmado con un certificado nuevo, porque la clave del antiguo ya no se podía usar. El nombre del paquete sigue siendo `com.glancenative`.

- SHA-256 del certificado nuevo: `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`
- SHA-256 del certificado antiguo (0.9.0 a 0.9.5): `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`

Android no actualiza una app firmada con otra clave. Si tienes la 0.9.5 o anterior, **desinstálala antes de instalar la 0.9.6**: se pierde su configuración, así que después vuelve a vincular la app y el plugin.

## Acceso al plugin

El plugin **GlanceNative** está en una Beta privada de Even Hub, por invitación:

1. Escribe a **glancenative@gmail.com**, desde cualquier dirección, indicando **el correo de tu cuenta de Even** (el que usas en Even App).
2. El mantenedor añade esa cuenta a la Beta del plugin a mano. No hay un plazo fijo: puede tardar unos días.
3. Cuando te añada, acepta la invitación en Even App e instala el plugin desde ahí.

**No publiques tu correo en un Issue**: los Issues son públicos. Tu dirección solo se usa para darte acceso a la Beta, y puedes pedir que se borre en esa misma dirección ([PRIVACY.es.md](PRIVACY.es.md)).

## Privacidad

Las notificaciones se procesan en tu teléfono y su texto se guarda **solo en memoria**; el proyecto no tiene servidores ni telemetría. Pero lo que muestran las gafas **pasa por Even App**, que es de Even Realities y sigue sus propias condiciones. Detalles: [PRIVACY.es.md](PRIVACY.es.md).

## Limitaciones conocidas

- La interfaz está **en inglés y en español** (app y plugin).
- **Hasta 8 apps** configuradas a la vez.
- **El nombre de paquete llega a Even App.** Desde L1, Even App puede recibir el nombre de paquete (por ejemplo, `com.whatsapp`) de cada app autorizada, aunque no se envíe texto. Se estudia sustituirlo por un alias en una versión futura, sin fecha comprometida ([PRIVACY.es.md](PRIVACY.es.md)).
- **Teléfono bloqueado: sin verificar del todo.** Con los ajustes por defecto, el plugin deja de recibir al bloquear el teléfono y pide borrar las gafas, y normalmente se reanuda al volver. No se ha verificado del todo con hardware real.
- **Probada en un solo modelo de teléfono** (Nothing Phone (2)). Otros fabricantes pueden detener apps en segundo plano y cortar la conexión. No se ha medido el consumo de batería.
- **Tope de tarjetas:** la app conserva hasta 8 notificaciones a la vez. Si llega una nueva con el tope lleno, se descarta la más antigua que no esté fijada ni sea la tarjeta principal; puede ser el aviso temporal que se muestra en ese momento.
- Las gafas no confirman lo que dibujan: «enviado» significa que el plugin lo recibió.
- Tus filtros propios comparten la distribución de *Notificaciones*. Las reglas no inspeccionan mensajes de chat, llamadas ni multimedia en L4.
- Solo una app instalada puede usar el puerto local 4179 a la vez.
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

[Arquitectura](docs/architecture.md) · [Compilar y probar](docs/building.md) · [Contribuir](CONTRIBUTING.es.md) · [Publicar versiones](docs/releasing.md) · [Notas de la 0.9.2](docs/release-notes-0.9.2.es.md) · [Cambios](CHANGELOG.es.md)

Los documentos técnicos están en inglés.

## Licencia

© 2026 Coda

GlanceNative es software libre, con licencia **GNU General Public License, versión 3 únicamente** (`GPL-3.0-only`). Puedes usarlo, estudiarlo, compartirlo y modificarlo con las condiciones de [LICENSE](LICENSE) (texto oficial, en inglés). Se ofrece **sin ninguna garantía**.

Los componentes de terceros conservan sus licencias: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). El plugin compilado contiene además el SDK de Even Hub de Even Realities (MIT), que Even Realities distribuye solo en forma minificada, sin su código fuente; no forma parte de este repositorio.

---

Creado por Coda · github.com/JuegaconCoda
