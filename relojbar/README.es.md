[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

App de la barra de menús de macOS para encontrar, conectar y gestionar el reloj Wear OS rooteado por ADB (TCP 5555).

## Compilar

```sh
swift test         # tests de parsers y de comandos root
./build-app.sh     # genera build/Reloj.app (firma ad hoc, solo barra de menús)
```

Necesita macOS 14 o superior, Swift 6 y `adb` (platform-tools del SDK de Android; lo encuentra solo). Opcional: Tailscale (encuentra el reloj en cualquier red) y `scrcpy` (ver la pantalla). Copia `build/Reloj.app` a `/Applications` para que Spotlight y Raycast la encuentren.

## Uso

Aparece un icono de reloj en la barra de menús. Permite el acceso a la red local y las notificaciones cuando macOS lo pida.

- **Conectar**: prueba la última IP, los dispositivos ADB conectados, mDNS, los equipos Android en línea de Tailscale y, por último, escanea el puerto 5555 en las redes /24 del Mac. Confirma el modelo `Google Pixel Watch` y, si sale "No route to host", reinicia el servidor adb.
- **Estado**: IP, batería, almacenamiento libre, bloqueo de root desde la red y sus excepciones. Una comprobación en segundo plano cada minuto avisa cuando el reloj se conecta o se desconecta.
- **Acciones**: ver la pantalla (scrcpy), shell root en Terminal, captura al Escritorio, instalar un APK, bloquear o abrir root desde la red, permitir la IP de Tailscale de este Mac aunque esté bloqueado y reiniciar.
- **Abrir al iniciar sesión**: abre la app al iniciar sesión (activado por defecto la primera vez, para que los avisos sigan tras reiniciar el Mac).

La interfaz está en español.
