# GlanceNative 0.9.2 · Beta

[English](release-notes-0.9.2.md) · **Español**

> **Candidata, sin publicar.** Fecha, dirección de descarga y SHA-256 del APK firmado: *pendientes*; se añaden al publicar. SHA-256 del APK oficial **sin firmar** compilado desde este árbol: `e7a5fc4a26298412ac35fb19cb753126afde18633178173d983482f521961f78`; del paquete del plugin oficial (0.1.17): `888d2a015540128cfe99d5d94c2265cda46ebf5cba46c14e878cddffcc915829` (mismas herramientas; cualquier configuración de clonado). Esta Beta se reparte primero a un grupo cerrado de probadores.

## Qué es GlanceNative

GlanceNative es una app Android que lleva a tus gafas **Even G2** los avisos de las apps que tú eliges, filtrados en tu teléfono. Funciona junto al plugin **GlanceNative for Even G2**, que se ejecuta dentro de Even App. Uno sin el otro no hace nada.

Es un proyecto independiente: no está desarrollado, patrocinado ni avalado por Even Realities, ni afiliado a ella.

Esta es una Beta. Puede tener fallos; si algo es importante para ti, no dependas solo de lo que muestran las gafas.

## Qué incluye

- **Tú eliges qué llega a las gafas.** Ninguna app está autorizada por defecto. Cada app tiene su nivel: L0 nada, L1 solo que hay un aviso, L2 título, L3 título y texto, L4 campos estándar.
- **Presentación contextual** para transporte, navegación, entrenamiento y descansos, temporizadores, mensajes, llamadas y multimedia. Muestra solo lo que dice el aviso.
- **HUD personalizable**, con iconos en pixel-art.
- **Reglas de filtros y filtros propios**, con *Probar regla*.
- Guía *Primeros pasos* y *Solución de problemas*.

## Qué cambia en la 0.9.2

- **Los cambios de privacidad llegan al momento a lo que el HUD sigue mostrando.** Desde la 0.9.1 el HUD conserva la última indicación de un aviso que sigue activo. La 0.9.2 añade comprobaciones, en la app y en el plugin, de que bajar el nivel de una app, quitarla, pausar o cambiar sus filtros se aplica también al instante a esa tarjeta: se reduce a lo que permite el nivel nuevo o se retira. Subir un nivel nunca revela texto leído con el nivel inferior. Es una revisión preventiva: el código ya se comportaba así y no consta ningún caso de contenido mostrado por encima del nivel elegido.
- **Menú de iconos.** Tras elegir un icono desde *Ver todos los iconos*, el menú vuelve a los iconos de la categoría, con el elegido seleccionado (marcado si es de otra categoría).
- **Cualquier clon compila los mismos archivos.** El repositorio fija ahora sus propios finales de línea, así que un clon normal en cualquier sistema, también Windows con la configuración por defecto, reproduce byte a byte el APK y el plugin oficiales.
- El plugin no cambia: 0.1.17.

## Requisitos

- Teléfono con Android 8.0 o posterior.
- Gafas Even G2 ya configuradas en Even App 2.2.10 o posterior.
- Plugin GlanceNative for Even G2 **0.1.17**, que se instala desde Even Hub dentro de Even App ([guía, paso 2](installation.es.md#2-consigue-el-plugin)).
- No hace falta cuenta.

## Instalar

1. Descarga el APK de la dirección oficial y compara su SHA-256 con el publicado.
2. Ábrelo y sigue el instalador de Android. Te pedirá permiso para instalar desde ese origen; después puedes retirarlo.
3. Si ya tienes una versión anterior de GlanceNative, instala esta encima: se conservan tus ajustes. Si Android te pide desinstalar primero, detente: el APK no está firmado con el mismo certificado.
4. Abre GlanceNative → **Inicio** → *Abrir acceso de Android* y activa GlanceNative.
5. **Android 13 o posterior** puede decir que ese ajuste está restringido. Ajustes → Aplicaciones → GlanceNative → Más (⋮) → *Permitir ajustes restringidos*, y repite el paso 4. Hazlo solo si has comparado el SHA-256. El texto y el lugar cambian según el fabricante; no se ha probado con GlanceNative. Detalle en la [guía de instalación](installation.es.md#3-permite-el-acceso-a-notificaciones).

No desactives Play Protect ni otras protecciones para instalar GlanceNative.

## Vincular con el plugin

1. **Aplicaciones** → añade una app, elige su nivel y activa *Mostrar en las G2*.
2. **Sesión** → *Crear vínculo privado* → copia el código.
3. En Even App, abre el plugin, pega el código **una vez** y pulsa *Guardar vínculo y conectar*.
4. **Sesión** → da las dos autorizaciones y activa la conexión. En el plugin, **Inicio** debe decir *Even App está recibiendo*.

El código de vínculo es un secreto. Si se filtra, pulsa *Desvincular* y crea otro.

## Limitaciones conocidas

- **La interfaz está solo en español** (app y plugin).
- **Hasta 8 apps** configuradas a la vez.
- **El nombre de paquete llega a Even App.** Desde L1, Even App puede recibir el nombre de paquete de cada app autorizada (por ejemplo, `com.whatsapp`), aunque no se envíe ningún texto. Se estudia sustituirlo por un alias en una versión futura, sin fecha comprometida.
- **Teléfono bloqueado:** en esta versión no se ha verificado físicamente cómo se comporta. Con los ajustes por defecto, el plugin está diseñado para dejar de recibir al bloquear y volver al desbloquear.
- **Probada en un solo modelo de teléfono físico**, con Even G2 reales, y en emuladores. Otros fabricantes pueden detener las apps en segundo plano y cortar la conexión. No se ha medido el consumo de batería.
- Las gafas no confirman lo que dibujan: «enviado» significa que el plugin lo recibió.
- Solo una app instalada puede usar a la vez el puerto local 4179.
- En Android 15 o posterior, Android oculta los avisos en los que detecta códigos de un solo uso.

## Reportar un problema

Usa el canal que te haya indicado el mantenedor. [Qué incluir](support.md): versiones de GlanceNative (Ajustes → Acerca de), del plugin, de Even App y de Android; modelo de teléfono; pasos; qué esperabas y qué pasó.

**No envíes nunca** el contenido de tus avisos, capturas que lo muestren, códigos de vínculo (empiezan por `EIO.`), contraseñas, claves ni registros sin revisar. Las vulnerabilidades, por el canal de [SECURITY.es.md](../SECURITY.es.md).

## Privacidad

GlanceNative no tiene servidores ni telemetría, y el texto de los avisos se guarda solo en la memoria del teléfono. Pero lo que muestran las gafas pasa por Even App, que es de Even Realities y sigue sus propias condiciones. Detalle: [PRIVACY.es.md](../PRIVACY.es.md).

## Verificar el APK

```
apksigner verify --print-certs glancenative-0.9.2.apk
```

SHA-256 del certificado: `0d0b881bf19accaef82ed5a3a798c01634410a3af8199ac59ae09ace1157ff1e`. Paquete `com.glancenative`, versión 0.9.2 (61). Un APK firmado con otra clave no es oficial.
