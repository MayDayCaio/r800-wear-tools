[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# r800-wear-tools

[![CI](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml/badge.svg)](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml)

Herramientas para un Samsung Galaxy Watch de 2018 (SM-R800) con el [port no oficial de Wear OS 3.5 de Depth118](https://github.com/Depth118/galaxy-watch-wearos), rooteado con la shell telnet del modo desarrollador.

| Carpeta | Qué es |
|---|---|
| [`rootctl/`](rootctl) | **Root**, app y tile de Wear OS: muestra el estado de la shell root y bloquea el acceso root desde la red |
| [`relojbar/`](relojbar) | **Reloj**, app de la barra de menús de macOS: encuentra el reloj (red local o Tailscale), muestra su estado, refleja la pantalla y gestiona el bloqueo |
| [`watchface/`](watchface) | **Carta celeste**, esfera con un mapa del cielo real y un anillo de luz de 24 horas |
| [`launcher/`](launcher) | Un lanzador de apps mínimo |
| [`watch-helper/`](watch-helper) | Script de arranque del modo desarrollador parcheado (recuperación de la wifi, rutas de Tailscale) |
| [`mockups/`](mockups) | Maquetas HTML de las esferas |

## Seguridad

El telnet del modo desarrollador en el puerto 23 es una shell root **sin contraseña**. El bloqueo (en las dos apps) corta el puerto 23 en todas las interfaces menos loopback, incluidas la wifi y Tailscale. Se pueden permitir IPs IPv4 de confianza. `adb shell` sigue funcionando porque llega al telnet por loopback, y ADB pide una clave autorizada.

El estado del bloqueo vive en el reloj, en `/data/misc/reloj/` (solo root). Así las dos apps lo comparten y el reloj lo vuelve a aplicar al arrancar:

- `locked`: `1` o `0`
- `trusted`: una IP IPv4 por línea

Si usas Tailscale, también puedes limitar quién llega al reloj en la [política de acceso](https://login.tailscale.com/admin/acls). Por ejemplo, etiqueta tus servidores con `tag:server` y deja que solo tus dispositivos lleguen a todo:

```json
{
  "tagOwners": { "tag:server": ["autogroup:admin"] },
  "acls": [
    { "action": "accept", "src": ["autogroup:member"], "dst": ["*:*"] },
    { "action": "accept", "src": ["tag:server"], "dst": ["tag:server:*"] }
  ]
}
```

Revísalo en la vista previa del editor antes de guardar: los servidores etiquetados pierden el acceso a tus dispositivos personales.

## Descargar

Los APK firmados (Root, Carta celeste) y `Reloj.app` están en [Releases](https://github.com/MayDayCaio/r800-wear-tools/releases). `Reloj.app` tiene firma ad hoc: la primera vez, haz clic derecho y elige Abrir. Los APK de release usan otra clave que las builds de debug locales, así que desinstala antes la de debug.

## Compilar

- Apps del reloj: Android SDK 36 y JDK 17. Ejecuta `./gradlew testDebugUnitTest assembleDebug` en `rootctl/`, `watchface/` o `launcher/`. Instala con `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Las builds de release solo se firman si existe `private/signing/release.properties` (no está en el repo).
- App del Mac: mira [`relojbar/README.es.md`](relojbar/README.es.md).

## Script de arranque

[`watch-helper/android-helper.sh`](watch-helper/android-helper.sh) sustituye a `/oem/r800dev/android-helper.sh` en el reloj. [`android-helper.patch`](watch-helper/android-helper.patch) muestra los cambios respecto al original:

- no pasa al modo wifi del helper sin su configuración, que dejaba la wifi muerta tras un arranque lento
- reinicia la wifi cada 4 minutos mientras esté caída
- el bloqueo de root se aplica antes de que telnet empiece a escuchar, así la shell nunca queda accesible desde la red durante el arranque
- las respuestas a otros equipos de Tailscale vuelven por el túnel (`ip rule … pref 9990`)

El script original es parte del port de Depth118 (MIT).
