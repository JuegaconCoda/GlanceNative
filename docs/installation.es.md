# Guía de instalación

[English](installation.md) · **Español**

> **Versión 1.0.0** (notas en su release de GitHub). El APK está en la página Releases de este repositorio; el plugin se explica en el paso 2. También puedes [compilarlo tú](building.md).
>
> <!-- RELEASE-PENDING:start -->**Estado de la publicación.** La 1.0.0 se publicará en la página Releases cuando Even Hub apruebe el plugin. Hasta entonces, la descarga más reciente es la 0.9.6 (mismo certificado, mismo plugin): donde esta guía dice `GlanceNative-1.0.0.apk`, usa `GlanceNative-0.9.6.apk` y su SHA-256 publicado, y actualiza a la 1.0.0 más tarde.<!-- RELEASE-PENDING:end -->

La app y el plugin están en inglés y en español, y siguen el idioma de tu teléfono (o el que elijas en *Ajustes → Idioma*). Cada botón se da como **español** (*inglés*), para que puedas seguir la guía sea cual sea el idioma de tu app.

| Español | English |
| --- | --- |
| Inicio · Aplicaciones · Sesión | Home · Apps · Session |
| Abrir acceso de Android | Open Android access |
| Añadir aplicación | Add app |
| Mostrar en las G2 | Show on G2 |
| Crear vínculo privado | Create private pairing |
| Copiar código de vínculo | Copy pairing code |
| Desvincular | Unpair |
| Guardar vínculo y conectar (en el plugin) | Save pairing and connect (in the plugin) |
| Guardar autorización local sin envío | Save local permission without sending |
| Activar conexión habitual a G2 | Turn on daily connection to G2 |
| Ajustes → Diagnóstico → Solución de problemas | Settings → Diagnostics → Troubleshooting |

## Qué necesitas

- Un teléfono con Android 8.0 o posterior. Se ha probado en un Pixel 9 y en un Nothing Phone (2); no se han probado otros modelos.
- Gafas Even G2, ya funcionando en Even App 2.2.10 o posterior.
- La app Android **GlanceNative** y el plugin **GlanceNative**. Funcionan juntos; uno solo no hace nada.

## Si tenías una versión anterior a la 0.9.6, desinstálala de todos los usuarios y perfiles

Sáltate esta sección si GlanceNative nunca ha estado instalada en este teléfono, o si tienes la 0.9.6.

**Por qué.** Las versiones anteriores a la 0.9.6 están firmadas con otro certificado (ver [SECURITY.es.md](../SECURITY.es.md)). Android se niega a instalar encima de una app firmada con uno distinto, y lo comprueba en **todos los usuarios y perfiles del teléfono**, no solo en el que estás usando. Una copia olvidada en un usuario secundario, en el Espacio privado o en un perfil de trabajo bloquea la instalación con un error como *App no instalada: el paquete entra en conflicto con un paquete existente*. Al desinstalar se pierde la configuración de la app: tendrás que vincular otra vez la app y el plugin.

Busca GlanceNative en cada uno de estos lugares y desinstálala. Los nombres de los menús son los de Android reciente sin personalizar (Pixel); en otros teléfonos cambian un poco.

1. **Usuario principal** (el que usas normalmente). Ajustes → Aplicaciones → Ver todas las aplicaciones → GlanceNative → *Desinstalar*. En algunos teléfonos, si hay varios usuarios, el menú ⋮ de esa pantalla ofrece *Desinstalar para todos los usuarios*: úsalo si lo ves, y revisa igualmente los demás lugares.
2. **Otros usuarios** (otra persona, un invitado, o un usuario que creaste tú y olvidaste). Ajustes → Sistema → Varios usuarios los lista. Cambia a cada uno (púlsalo, o usa el icono de usuario de la pantalla de bloqueo), abre Ajustes → Aplicaciones → GlanceNative y desinstálala allí como en el punto 1. Al terminar, vuelve a tu usuario.
3. **Espacio privado** (Android 15 o posterior). Ajustes → Seguridad y privacidad → Espacio privado, y desbloquéalo. Sus apps aparecen al final del cajón de aplicaciones, bajo el icono del candado. Mantén pulsada GlanceNative → *Desinstalar*. Mientras el Espacio privado está bloqueado, sus apps están ocultas pero siguen instaladas: desbloquéalo para comprobarlo.
4. **Perfil de trabajo**, o una copia separada parecida de tus apps. Las apps de trabajo llevan una maleta en el icono y salen en la pestaña *Trabajo* del cajón de aplicaciones y de Ajustes → Aplicaciones. Mantén pulsada GlanceNative → *Desinstalar*. Si una organización gestiona el perfil, puede que no te dejen: pregunta a su administrador. Algunos fabricantes tienen equivalentes propios (la *Carpeta segura* de Samsung, *Segundo espacio* y *Aplicaciones duales* de Xiaomi): revísalos también.

**Para comprobarlo desde un ordenador** (opcional, con `adb` de Android y la depuración USB activada), lista los usuarios y busca el paquete en cada uno:

```powershell
adb shell pm list users
adb shell pm list packages --user 0 com.glancenative
adb shell pm list packages --user 10 com.glancenative
```

Usa los números de usuario que muestre la primera orden. Para desinstalarla de un usuario (aquí, el 10):

```powershell
adb shell pm uninstall --user 10 com.glancenative
```

Cuando ningún usuario la tenga, instala la versión nueva (paso 1).

## 1. Instala la app

1. Descarga `GlanceNative-1.0.0.apk` desde la página **Releases** de este repositorio, y de ningún otro sitio. Antes de abrirlo, compara su SHA-256 con el publicado en la versión (`SHA256SUMS.txt`) y en [el README](../README.es.md#comprobar-el-sha-256). Si no coincide, bórralo.
2. *(Opcional, desde un ordenador.)* Comprueba el certificado con `apksigner`, que viene con las Build-Tools del SDK de Android:

   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs .\GlanceNative-1.0.0.apk
   ```

   La línea *certificate SHA-256 digest* debe ser `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`. Cualquier otro valor significa que el APK no es oficial ([SECURITY.es.md](../SECURITY.es.md#verificar-un-apk-oficial)).
3. Abre el APK y sigue el instalador de Android. Te pedirá permiso para instalar desde ese origen (tu navegador o gestor de archivos); después puedes retirarlo.
4. Si Play Protect o tu teléfono muestran un aviso, léelo. No desactives protecciones de seguridad para instalar GlanceNative.

**¿Actualizas desde la 0.9.6?** Instala la 1.0.0 encima: tiene el mismo certificado, así que se conservan tus ajustes y el vínculo.

## 2. Consigue el plugin

El plugin **GlanceNative** (identificador de Even Hub `com.glancenative.hub`) se ejecuta dentro de Even App. Es una app nueva de Even Hub, así que el vínculo se crea de nuevo aunque hubieras usado un plugin anterior.

<!-- EVEN-HUB-REVIEW:start -->
Está pendiente de la revisión de Even Hub y todavía no está en el catálogo público. Hasta que lo aprueben, se consigue en una Beta privada, por invitación:

1. Escribe a **glancenative@gmail.com** con el correo de tu cuenta de Even. No lo publiques nunca en un Issue: los Issues son públicos.
2. Espera a que el mantenedor te añada. No hay un plazo fijo.
3. Acepta la invitación en Even App e instala el plugin desde ahí.
<!-- EVEN-HUB-REVIEW:end -->

Puedes probar el plugin sin la app Android: sin vínculo, ofrece **Ver demostración**, un recorrido por sus pantallas con datos inventados, marcado DEMO.

## 3. Permite el acceso a notificaciones

1. Abre GlanceNative → **Inicio** (*Home*) → *Abrir acceso de Android* (*Open Android access*) y activa GlanceNative.
2. **Android 13 o posterior** puede decir que el ajuste está restringido («Por tu seguridad, este ajuste no está disponible ahora»). Es una protección frente a apps dañinas, porque la app no viene de una tienda. Hazlo **solo** si confías en la app y su SHA-256 coincidió ([instrucciones de Google](https://support.google.com/android/answer/12623953)):
   1. Pulsa Aceptar e intenta de nuevo el punto 1 para que Android registre el intento.
   2. Ajustes → Aplicaciones → Ver todas las aplicaciones → GlanceNative.
   3. Pulsa ⋮ (Más, arriba a la derecha) → *Permitir ajustes restringidos*, y confirma con tu PIN, patrón o huella. La opción aparece solo después del intento bloqueado.
   4. Vuelve a *Abrir acceso de Android* y activa GlanceNative.

   Google advierte de que esto permite a la app acceder a información sensible. El texto, el lugar y los casos cambian según la versión de Android y el fabricante; la ruta exacta no se ha comprobado en todos los teléfonos.

Según la versión de Android:

| Android | Qué esperar |
| --- | --- |
| 8 a 12 | Sin ajustes restringidos. Los teléfonos con poca memoria y Android 10 o anterior no pueden usar el acceso a notificaciones |
| 13 y 14 | Posible ajuste restringido |
| 15 y posteriores | Igual, y Android oculta los avisos con códigos de un solo uso |
| Perfil de trabajo | Android ignora los servicios de notificaciones instalados dentro de él |

Google está introduciendo además la [verificación de desarrolladores](https://developer.android.com/developer-verification) para teléfonos certificados: en 2026 para ciertas tiendas de cuatro países, y a nivel global desde 2027. Puede afectar a cómo se instalan APK como este. El desarrollador de GlanceNative aún no está registrado en ese programa; en los teléfonos a los que se aplique, instalar el APK podría bloquearse en el futuro.

No uses herramientas ni comandos que salten estas protecciones. GlanceNative no puede conceder este acceso por sí misma, y solo lee las apps que autorices a continuación.

## 4. Elige una app

**Aplicaciones** (*Apps*) → *Añadir aplicación* (*Add app*) → elige una app → elige su nivel → activa *Mostrar en las G2* (*Show on G2*). Para empezar basta con una. Se pueden configurar hasta 8.

## 5. Vincula la app y el plugin

1. **Sesión** (*Session*) → *Crear vínculo privado* (*Create private pairing*) → *Copiar código de vínculo* (*Copy pairing code*).
2. Abre el plugin en Even App, pega el código **una sola vez** y pulsa *Guardar vínculo y conectar* (*Save pairing and connect*).

El código es un secreto: no lo compartas ni lo muestres en una captura. Si se filtra, *Desvincular* (*Unpair*) y crea otro.

## 6. Conecta y comprueba

1. **Sesión** → da las dos autorizaciones (*Guardar autorización local sin envío* y, por separado, el permiso de envío a Even App/G2) y pulsa *Activar conexión habitual a G2* (*Turn on daily connection to G2*).
2. Abre el plugin. **Inicio** debe decir *Even App está recibiendo* (*Even App is receiving*).
3. Espera un aviso de la app que elegiste. Debería aparecer en las gafas.

## Personaliza

- **Editor del HUD:** Sesión → lápiz → *Personalización del HUD* (*HUD personalization*). Mueve los elementos y pulsa *Guardar y aplicar a G2* (*Save and apply to G2*).
- **Reglas y filtros:** Sesión → lápiz → *Reglas de filtros* (*Filter rules*). Usa *Probar regla* (*Test rule*) con un ejemplo que escribas.

## Si algo no funciona

| Qué ves | Qué hacer |
| --- | --- |
| *Acceso de Android desactivado* (*Android access off*) | Repite el paso 3 |
| *Esperando a Even App* (*Waiting for Even App*) | Abre Even App y el plugin |
| El plugin rechaza el código | Cópialo de nuevo, o desvincula y crea uno nuevo |
| Las gafas no muestran nada | Comprueba en Even App que están conectadas y que la app está autorizada con *Mostrar en las G2* |
| Se detiene al cabo de un rato | Mira si tu teléfono limita la actividad en segundo plano de GlanceNative o de Even App |
| Se detiene cuando Even App cambia de puerto | Ajustes → Dispositivos y conexión (*Settings → Devices and connection*): mantén activada *Reconectar si Even App cambia de puerto* |
| Una regla no hace nada | La app debe estar en L3 o L4; *Probar regla* explica por qué |
| Un aviso usa el filtro equivocado | Reglas de filtros → *Corregir clasificación* (*Fix classification*) |
| El instalador dice *App no instalada* | Queda una copia antigua en otro usuario o perfil: mira [la sección de arriba](#si-tenías-una-versión-anterior-a-la-096-desinstálala-de-todos-los-usuarios-y-perfiles) |

Más en la app: Ajustes → Diagnóstico → *Solución de problemas*.

## Actualizar y desinstalar

- **Actualizar:** instala el APK nuevo encima del anterior; se conservan tus ajustes. Solo pueden actualizarla los APK firmados con el mismo certificado (la 0.9.6 y posteriores comparten uno; las anteriores no, ver arriba).
- **Volver** a una versión anterior exige desinstalar, lo que borra tus ajustes.
- **Desinstalar:** Android borra los datos de la app. El plugin conserva su vínculo hasta que lo quites en Even App.
