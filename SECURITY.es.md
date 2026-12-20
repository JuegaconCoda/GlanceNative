# Seguridad

[English](SECURITY.md) · **Español**

## Comunicar una vulnerabilidad

**Canal privado: glancenative@gmail.com.** Escribe ahí con un asunto que empiece por `[security]`.

Cuando este repositorio sea público se activará también el *private vulnerability reporting* de GitHub: el botón **Report a vulnerability** de la pestaña *Security*. Usa cualquiera de los dos.

**Nunca** comuniques una vulnerabilidad en un Issue, una discusión o un formulario públicos. **El formulario general de problemas no es un canal privado.**

**Incluye:** versión de GlanceNative, del plugin, de Even App y de Android, pasos con datos inventados y el efecto observado.

**No incluyas nunca:** tokens, claves, códigos de vínculo (empiezan por `EIO.`), texto real de notificaciones, capturas que lo muestren ni datos de otras personas.

## Qué esperar

Es un proyecto pequeño y voluntario, sin recompensas. Se intentará responder y valorar cada aviso, pero **no hay plazos comprometidos**. Deja un plazo razonable para corregir antes de divulgar.

| Versión | Soporte |
| --- | --- |
| Última versión publicada (hoy, la Beta 0.9.2) | Correcciones, en una versión nueva |
| Versiones anteriores | Ninguno: actualiza a la última |
| Candidatos de desarrollo (hasta la 0.9.1) | Nunca publicados; sin soporte |

## Superficie relevante

- **Canal local** en el loopback IPv4: HMAC por propósito, desafíos de un solo uso, origen fijado (con un origen local se admite por defecto un cambio de puerto, y se puede desactivar), límites de tamaño y de tiempo, respuestas firmadas.
- **Código de vínculo:** quien lo tenga puede autenticarse desde el teléfono. En Android se guarda cifrado; la copia de Even App la protege Even App, y copiarlo usa el portapapeles del sistema. *Desvincular* lo revoca.
- **Componentes:** el único exportado sin permiso del sistema es la actividad del lanzador. AndroidX añade un receptor exportado que exige `android.permission.DUMP` (profileinstaller) y un proveedor no exportado (startup).
- **Archivos:** imágenes elegidas con el selector del sistema, leídas hasta 32 MB y 52 megapíxeles, comprobadas por su contenido y decodificadas, y guardadas hasta 4 MB; y los archivos propios de la app, acotados.
- **Reglas:** comparación de texto plano. Sin código del usuario ni expresiones regulares.
- **Red:** solo se permite texto claro hacia `127.0.0.1`. No se han encontrado conexiones salientes en el código de la app.

Conocido y aceptado: el proceso que dibuja las vistas públicas de los avisos comparte el identificador de usuario de la app.

## Verificar un APK oficial

SHA-256 del certificado (desde la 0.9.6):

`0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`

**Cambio de certificado de firma (19 de diciembre de 2026).** Las versiones 0.9.0 a 0.9.5 (solo se publicó la 0.9.2) se firmaron con el certificado `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. Su clave ya no se podía usar, así que la 0.9.6 y siguientes usan el nuevo de arriba; el nombre del paquete sigue siendo `com.glancenative`. Una instalación anterior se debe desinstalar antes de instalar la 0.9.6 (se pierde su configuración). Un APK posterior a la 0.9.5 firmado con el certificado antiguo no es oficial.

Compruébalo con `apksigner verify --print-certs <apk>` y compara el SHA-256 del archivo con el publicado. Un APK firmado con otra clave no es oficial.
