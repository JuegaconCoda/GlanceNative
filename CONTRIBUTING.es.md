# Contribuir

[English](CONTRIBUTING.md) · **Español**

Gracias por tu interés. GlanceNative la mantiene una sola persona voluntaria, así que esta política es breve y el mantenedor puede ajustarla.

- **Fallos e ideas:** abre un Issue con su formulario. Vale en español o en inglés.
- **Pull requests:** **abre antes un Issue** y espera respuesta antes de escribir código. Un pull request sin Issue previo puede cerrarse.
- **Problemas de seguridad:** nunca en público. Lee [SECURITY.es.md](SECURITY.es.md).
- **Plugin:** se instala desde Even Hub; las dudas, por correo, nunca en un Issue ([README](README.es.md#acceso-al-plugin)).

No incluyas nunca contenido real de notificaciones, nombres de contactos, códigos de vínculo (`EIO.…`), contraseñas, claves, registros sin revisar ni capturas con datos personales.

## Licencia de las contribuciones

El proyecto tiene licencia `GPL-3.0-only` ([LICENSE](LICENSE)). Al enviar una contribución aceptas que se distribuya con esa misma licencia y confirmas que tienes derecho a hacerlo.

## Si escribes código

1. Crea una rama desde `main`, un tema por rama, con commits pequeños que expliquen el porqué.
2. Ejecuta las pruebas de [docs/building.md](docs/building.md) y añade una para lo que cambies.
   Antes de hacer push, ejecuta `node scripts/check-before-push.mjs` (o instálalo como hook: [building.md](docs/building.md#4-check-before-push)).
3. Actualiza la documentación y [CHANGELOG.es.md](CHANGELOG.es.md) si el usuario lo va a notar.

**Estilo:** sigue el código que rodea tu cambio. Kotlin con el estilo oficial; TypeScript en modo estricto; mejor funciones puras con pruebas.

**Privacidad:** pruebas, capturas y commits con datos sintéticos. Nada puede leer más de lo que permite el nivel de la app, guardar texto de notificaciones, registrarlo ni abrir conexiones. Sin telemetría ni anuncios.

**Requiere hablarlo antes:** el canal local y su autenticación, las versiones 1–13 del protocolo, los formatos guardados (deben seguir leyéndose todos los anteriores), los permisos del manifiesto y la política de red, la prioridad de clasificación y los identificadores de la app o del plugin.

**Dependencias:** evítalas. Si una es necesaria, explica por qué, fija su versión y añade su licencia a [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

**Conducta:** respeto, se discuten ideas y no personas, y no se publican datos ajenos. El mantenedor puede retirar lo que no lo cumpla.
