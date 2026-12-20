# Cambios

[English](CHANGELOG.md) · **Español**

Las versiones hasta la 0.9.1 fueron candidatas de desarrollo y nunca se publicaron. La 0.9.2 fue la primera Beta pública; la 1.0.0 es la primera versión estable.

## 1.0.0 (100) · plugin 1.0.0 · primera versión estable

La primera versión estable. Mismo certificado de firma que la 0.9.6 (SHA-256 `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`): **actualiza la 0.9.6 encima** y conserva sus ajustes y el vínculo. El plugin 1.0.0 no cambia respecto al que venía con la 0.9.6.

- **Tabla local de notificaciones:** cuando está llena (8 notificaciones), una nueva ya no expulsa el aviso que se está leyendo; deja sitio la notificación más antigua de las demás. Nada más cambia del tope.
- **Los textos de Acerca de, Privacidad y código abierto** ya no dicen que la app está «en desarrollo previo a su primera versión pública», que la licencia «se publicará» ni que la política de privacidad llegará más adelante. Acerca de indica la licencia (`GPL-3.0-only`) y dónde está el código fuente. Acerca de muestra *Versión 1.0.0 (100)* y Diagnóstico muestra 1.0.0.
- **Cabeceras SPDX** (`GPL-3.0-only`) en todos los fuentes Kotlin de la app.
- **Documentación:** guía de instalación con todos los botones en español y en inglés, pasos para los ajustes restringidos de Android, comprobación del certificado y cómo desinstalar una versión anterior en todos los usuarios y perfiles (usuario principal, otros usuarios, Espacio privado, perfil de trabajo). README, privacidad, seguridad y publicación de versiones al día para la 1.0, y también la web.
- **Limitaciones en la 1.0:** el nombre de paquete de las apps autorizadas sigue llegando a Even App desde L1 (los alias opacos están previstos para la 1.1); la conexión es local, `127.0.0.1:4179`; probada en un Pixel 9 y un Nothing Phone (2), sin prometer otros teléfonos.
- Sin permisos nuevos, sin acceso nuevo a la red, sin cambios en el protocolo local.
- Si tienes una versión anterior a la 0.9.6 (la 0.9.2 o una compilación más antigua), **desinstálala antes, en todos los usuarios y perfiles del teléfono**: está firmada con otro certificado.

## 0.9.6 (65) · plugin 1.0.0

La primera versión publicada desde la 0.9.2. Incluye las entradas sin publicar de abajo (0.9.3, 0.9.4 y plugin 0.1.18), además de la 0.9.5 y el plugin 0.1.20, que no tuvieron entrada propia y nunca se publicaron.

- **Certificado de firma nuevo.** El APK va firmado con un certificado nuevo (SHA-256 `0e9e8247d174e82586e8f5c5c42791cd36f9bac6b8a4ebb31d9784aff0cd7d99`), porque la clave del antiguo ya no se podía usar. Android no actualiza una app firmada con otra clave: **desinstala cualquier versión anterior (la 0.9.2 o una compilación más antigua) antes de instalar la 0.9.6**. Se pierde su configuración; vuelve a vincular la app y el plugin. Consulta [SECURITY.es.md](SECURITY.es.md#verificar-un-apk-oficial).
- **Plugin 1.0.0, una app nueva de Even Hub** (`com.glancenative.hub`). Vuelve a vincularlo desde la app Android; el registro anterior del plugin se queda como estaba.
- **Plugin en inglés y español** (desde la 0.1.20): la página del móvil y las gafas siguen el idioma de la app, con distancias imperiales y las maniobras en inglés de salida, rotonda e incorporación.
- **Iconos propios para salida, rotonda e incorporación**, en las gafas y en el editor del HUD. Viajan en una versión nueva (14) del protocolo local; con un plugin anterior, la app envía el resto del diseño y lo indica en el editor.
- **Modo demostración**: sin vínculo con la app Android, el plugin ofrece *Ver demostración*, un recorrido por las pantallas principales con datos inventados y marcado DEMO. Sin red, sin notificaciones y sin guardar nada.
- Todas las pantallas de la app Android en inglés (0.9.4) y el ajuste de idioma y de reloj de 12/24 horas (0.9.3), que no se habían publicado.
- Ningún permiso ni acceso a la red nuevos: el plugin solo llega a `http://127.0.0.1:4179`.

## Sin publicar · 0.9.4 (63) · la app entera en inglés (candidato interno)

- **Todas las pantallas de la app Android están traducidas.** Con *Ajustes → Idioma → English* (o con el teléfono en un idioma distinto del español), toda la app está en inglés; en español no cambia nada. El plugin de las gafas sigue en español y se traducirá en una versión posterior.
- Las plantillas y variantes de icono nuevas reciben su nombre por defecto («Mi diseño · …») en el idioma de la app; los nombres que ya guardaste se quedan como están.
- Ningún permiso ni acceso a la red nuevos; el plugin y el protocolo local no cambian.

## Sin publicar · 0.9.3 (62) · plugin 0.1.19 · idiomas (candidato interno)

- **Ajuste de idioma.** *Ajustes → Idioma* ofrece Sistema, Español y English. Con Sistema, un teléfono en un idioma distinto del español o del inglés usa el inglés. Ajustes, sus secciones y Acerca de están traducidos; las demás pantallas siguen en español, y el propio ajuste lo indica.
- **Hora de las gafas.** Sigue el idioma de la app y el formato de 12/24 horas de Android. La app envía ambos en una versión nueva (13) del protocolo local; las versiones 1–12 siguen funcionando, así que el plugin 0.1.18 con la app 0.9.3, y el plugin 0.1.19 con la app 0.9.2, siguen entendiéndose (sin el formato de hora nuevo).
- Android usa ahora AppCompat 1.7.1 para el idioma por app en Android 8–12. Ningún permiso ni acceso a la red nuevos. [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) está actualizado.

## Sin publicar · plugin 0.1.18 · presentación

- **Plugin 0.1.18 (Oficial).** Cuando el plugin no tiene una app vinculada, o no la detecta, muestra ahora dónde descargar la app Android, **como texto** (`https://github.com/JuegaconCoda/GlanceNative/releases/latest`) en la página del teléfono, en *Vincular este móvil* y *Cómo conectar*, y como una línea corta (`github.com/JuegaconCoda/GlanceNative`) en la pantalla «sin vincular» de las gafas. No es un enlace: el SDK de Even Hub no ofrece forma de abrirlo. No cambia nada más: mismo permiso (`network`, solo `http://127.0.0.1:4179`), mismo protocolo de vínculo y mismos niveles de privacidad.
- README y web (`site/`, GitHub Pages) con imágenes; maquetas con datos de ejemplo en `docs/assets/`. La app Android no cambia: la **0.9.2 (61)** es el mismo APK.
- `PRIVACY.es.md` nombra ahora el permiso `network` del plugin y para qué se usa.

## 0.9.2 (61) · plugin 0.1.17 · Beta pública

- Primera Beta pública, con licencia `GPL-3.0-only` ([LICENSE](LICENSE)). APK en la página Releases; plugin por invitación a su Beta de Even Hub (glancenative@gmail.com). Contacto de privacidad y de seguridad: glancenative@gmail.com. Formularios de Issues que advierten de no publicar datos personales.

- Revisión de privacidad de las tarjetas retenidas: bajar el nivel de una app, quitarla, pausar o cambiar sus filtros se aplica al instante a la tarjeta que el HUD sigue mostrando para un aviso todavía activo, en la app y en el plugin. El código ya lo hacía; la 0.9.2 añade las pruebas. No consta ningún caso de contenido por encima del nivel elegido.
- Editor del HUD: tras elegir un icono desde *Ver todos los iconos*, el menú vuelve a los iconos de la categoría, con el elegido seleccionado.
- El repositorio fija sus propios finales de línea (`.gitattributes`): cualquier clon, también uno de Windows por defecto, compila el mismo APK y plugin oficiales con las mismas herramientas.
- Plugin sin cambios (0.1.17).

## 0.9.1 (60) · plugin 0.1.17 · candidata Beta

- Editor del HUD: *Icono original* ofrece los iconos de la categoría elegida y *Ver todos los iconos* (agrupados). Los iconos asignados o seleccionados de otra categoría siguen en la lista, marcados; los filtros propios ven el conjunto completo. Es solo un filtro de vista: no cambia ninguna asignación, variante, copia ni preferencia.
- Icono *Sigue recto*: se quitaron dos píxeles sueltos. Las copias guardadas del icono antiguo no se tocan.
- Un aviso que sigue activo conserva su última indicación en el HUD (navegación y transporte ya no caen a un texto de espera tras 30 segundos de silencio). No se recalcula ni se inventa nada. Las reglas de cuentas atrás (descanso, temporizadores) no cambian.
- Plugin 0.1.17: el plugin Oficial se compila desde el mismo código que este árbol, por lo que es idéntico byte a byte.
- El APK y el plugin oficiales son ahora idénticos byte a byte a una compilación de este árbol, comprobado con las mismas herramientas y finales de línea LF en un equipo (paquete interno `kit`, hooks `AppHooks`, textos públicos).

## 0.9.0 (59) · plugin 0.1.16 · candidata Beta

- Primera candidata Beta. Las mismas funciones que la 0.2.5; solo cambia el número de versión.
- Plugin 0.1.16: avisos de terceros (SDK de Even Hub, Vite, es-module-shims) en el paquete y en su página. Sin cambios funcionales.
- Limitación conocida, ahora documentada: desde L1, Even App puede recibir el nombre de paquete de cada app autorizada ([PRIVACY.es.md](PRIVACY.es.md)).
- Notas de versión en español e inglés ([docs/release-notes-0.9.0.es.md](docs/release-notes-0.9.0.es.md)) y documentación del repositorio en ambos idiomas.

## 0.2.5 (58)

- *Imagen de tus gafas*: las imágenes grandes se reducen en vez de rechazarse, las imágenes fijas dañadas se rechazan, una fuente que deja de responder se abandona a los 30 segundos, y el progreso y los errores aparecen junto al botón.
- La importación continúa si se vuelve a crear la pantalla. Las imágenes guardadas se conservan tal cual.

## 0.2.4 (57)

- Guía *Primeros pasos* y *Solución de problemas*.
- Las respuestas sobre reglas se pueden restablecer.

## 0.2.3 (56)

- Reglas de filtros, filtros propios, *Probar regla* y revisión local.
- La reconexión cuando Even App cambia de puerto está activada por defecto; se respeta una elección explícita.

## 0.2.2 (55) · plugin 0.1.15

- *General → Original* es la distribución maestra que heredan todas las categorías. Protocolo 12.

## 0.2.1 (54) · plugin 0.1.14

- Colocación libre del título, el reloj, las baterías, el icono y el texto. Protocolo 11.

## 0.2.0

- Nuevo nombre: GlanceNative. El anterior figura en el [README](README.es.md).
