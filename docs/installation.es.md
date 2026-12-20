# Guía de instalación

[English](installation.md) · **Español**

> **Versión 0.9.6** (notas en su release de GitHub). El APK está en la página Releases de este repositorio; el plugin se consigue por invitación (paso 2). También puedes [compilarlo tú](building.md).

## Qué necesitas

- Un teléfono con Android 8.0 o posterior. Solo se ha probado un modelo físico.
- Gafas Even G2, ya funcionando en Even App 2.2.10 o posterior.
- La app Android **GlanceNative** y el plugin **GlanceNative**. Funcionan juntos; uno solo no hace nada.

## 1. Instala la app

1. Descarga `GlanceNative-0.9.6.apk` desde la página **Releases** de este repositorio, y de ningún otro sitio. Antes de abrirlo, compara su SHA-256 con el publicado en la versión (`SHA256SUMS.txt`): [cómo](../README.es.md#comprobar-el-sha-256). Si no coincide, bórralo.
2. Ábrelo y sigue el instalador de Android. Te pedirá permiso para instalar desde ese origen; después puedes retirarlo.
3. Si Play Protect o tu teléfono muestran un aviso, léelo. No desactives protecciones de seguridad para instalar GlanceNative.

## 2. Consigue el plugin

El plugin **GlanceNative** está en una Beta privada de Even Hub, por invitación:

1. Escribe a **glancenative@gmail.com** con el correo de tu cuenta de Even. No lo publiques nunca en un Issue: los Issues son públicos.
2. Espera a que el mantenedor te añada. No hay un plazo fijo.
3. Acepta la invitación en Even App e instala el plugin desde ahí.

## 3. Permite el acceso a notificaciones

1. Abre GlanceNative → **Inicio** → *Abrir acceso de Android* y activa GlanceNative.
2. **Android 13 o posterior** puede decir que el ajuste está restringido. Es una protección frente a apps dañinas. [Instrucciones de Google](https://support.google.com/android/answer/12623953): Ajustes → Aplicaciones → GlanceNative → Más (⋮) → *Permitir ajustes restringidos*, y sigue la pantalla. Hazlo **solo** si confías en la app y has comparado su SHA-256. Después repite el paso 1. Google advierte de que permite a la app acceder a información sensible. El texto, el lugar y los casos cambian según la versión y el fabricante; no se ha probado con GlanceNative.

Según la versión de Android:

| Android | Qué esperar |
| --- | --- |
| 8 a 12 | Sin ajustes restringidos. Los teléfonos con poca memoria y Android 10 o anterior no pueden usar el acceso a notificaciones |
| 13 y 14 | Posible ajuste restringido |
| 15 y posteriores | Lo mismo, y Android oculta los avisos con códigos de un solo uso |
| Perfil de trabajo | Android ignora los servicios de escucha instalados dentro de él |

Google está introduciendo además la [verificación de desarrolladores](https://developer.android.com/developer-verification) en teléfonos certificados: en 2026 para ciertas tiendas de cuatro países, y en todo el mundo en 2027. Puede afectar a cómo se instalan APK como este. El desarrollador de GlanceNative todavía no está registrado en ese programa; en los teléfonos donde se aplique, la instalación del APK podría bloquearse en el futuro.

No uses herramientas ni comandos que eludan estas protecciones. GlanceNative no puede concederse este acceso, y solo lee las apps que autorices a continuación.

## 4. Elige una app

**Aplicaciones** → añade una app → elige su nivel → activa *Mostrar en las G2*. Para empezar basta una. Se pueden configurar hasta 8.

## 5. Vincula la app y el plugin

1. **Sesión** → *Crear vínculo privado* → copia el código.
2. Abre el plugin en Even App, pega el código **una vez** y pulsa *Guardar vínculo y conectar*.

El código es un secreto: no lo compartas ni lo muestres en una captura. Si se filtra, pulsa *Desvincular* y crea otro.

## 6. Conecta y comprueba

1. **Sesión** → da las dos autorizaciones y activa la conexión.
2. Abre el plugin. **Inicio** debe decir *Even App está recibiendo*.
3. Espera un aviso de la app elegida. Debería aparecer en las gafas.

## Personaliza

- **Editor del HUD:** Sesión → lápiz → *Personalización del HUD*. Mueve los elementos y pulsa *Guardar y aplicar a G2*.
- **Reglas y filtros:** Sesión → lápiz → *Reglas de filtros*. Usa *Probar regla* con un ejemplo escrito por ti.

## Si algo no funciona

| Qué ves | Qué hacer |
| --- | --- |
| *Acceso de Android desactivado* | Repite el paso 3 |
| *Esperando a Even App* | Abre Even App y el plugin |
| El plugin rechaza el código | Cópialo de nuevo, o desvincula y crea otro |
| Las gafas no muestran nada | Comprueba en Even App que estén conectadas, y que la app esté autorizada con *Mostrar en las G2* |
| Se detiene al cabo de un rato | Mira si tu teléfono limita la actividad en segundo plano de GlanceNative o de Even App |
| Se detiene cuando Even App cambia de puerto | Ajustes → Dispositivos y conexión: mantén activada *Reconectar si Even App cambia de puerto* |
| Una regla no hace nada | La app debe estar en L3 o L4; *Probar regla* explica el motivo |
| Un aviso usa el filtro equivocado | Reglas de filtros → *Corregir clasificación* |

## Actualizar y desinstalar

- **Actualizar:** instala el APK nuevo encima del anterior; se conservan tus ajustes. Solo pueden actualizarlo APK firmados con el mismo certificado. **Excepción: la 0.9.6** tiene un certificado nuevo, así que desinstala antes cualquier versión anterior (se pierde su configuración; consulta [SECURITY.es.md](../SECURITY.es.md)).
- **Volver** a una versión anterior exige desinstalar, y eso borra tus ajustes.
- **Desinstalar:** Android borra los datos de la app. El plugin conserva su vínculo hasta que lo quites en Even App.
