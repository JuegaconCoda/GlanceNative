# Seguridad

[English](SECURITY.md) · **Español**

## Comunicar una vulnerabilidad

> **Pendiente antes de publicar.** Canal privado: `{{PENDIENTE: canal privado para vulnerabilidades}}`.

Todavía no hay un canal privado confirmado. No publiques detalles explotables en issues, discusiones ni formularios públicos, y no los envíes a ningún sitio suponiendo que es privado. **El formulario general de problemas no es un canal privado.** Si se elige *private vulnerability reporting* de GitHub, solo existirá cuando el repositorio sea público y su propietario lo active (Settings → Advanced Security).

**Incluye:** versión de GlanceNative, del plugin, de Even App y de Android, pasos con datos inventados y el efecto observado.

**No incluyas nunca:** tokens, claves, códigos de vínculo (empiezan por `EIO.`), texto real de notificaciones, capturas que lo muestren ni datos de otras personas.

## Qué esperar

Es un proyecto pequeño y voluntario, sin recompensas. Como orientación, **no como compromiso**: acuse de recibo en unas dos semanas y primera valoración en un mes aproximadamente. Deja un plazo razonable para corregir antes de divulgar.

| Versión | Soporte |
| --- | --- |
| Última versión publicada | Correcciones de seguridad |
| Versiones anteriores | Ninguno |
| Candidatos de desarrollo (0.2.x) y Beta 0.9.2 | Sin publicar; sin soporte |

Todavía no hay versiones publicadas.

## Superficie relevante

- **Canal local** en el loopback IPv4: HMAC por propósito, desafíos de un solo uso, origen fijado (con un origen local se admite por defecto un cambio de puerto, y se puede desactivar), límites de tamaño y de tiempo, respuestas firmadas.
- **Código de vínculo:** quien lo tenga puede autenticarse desde el teléfono. En Android se guarda cifrado; la copia de Even App la protege Even App, y copiarlo usa el portapapeles del sistema. *Desvincular* lo revoca.
- **Componentes:** el único exportado sin permiso del sistema es la actividad del lanzador. AndroidX añade un receptor exportado que exige `android.permission.DUMP` (profileinstaller) y un proveedor no exportado (startup).
- **Archivos:** imágenes elegidas con el selector del sistema, leídas hasta 32 MB y 52 megapíxeles, comprobadas por su contenido y decodificadas, y guardadas hasta 4 MB; y los archivos propios de la app, acotados.
- **Reglas:** comparación de texto plano. Sin código del usuario ni expresiones regulares.
- **Red:** solo se permite texto claro hacia `127.0.0.1`. No se han encontrado conexiones salientes en el código de la app.

Conocido y aceptado: el proceso que dibuja las vistas públicas de los avisos comparte el identificador de usuario de la app.

## Verificar un APK oficial

SHA-256 del certificado:

`0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`

Compruébalo con `apksigner verify --print-certs <apk>` y compara el SHA-256 del archivo con el publicado. Un APK firmado con otra clave no es oficial.
