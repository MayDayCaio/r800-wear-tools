[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

App de la barra de menús de macOS para encontrar, conectar y gestionar el reloj Wear OS rooteado por ADB (TCP 5555).

## Compilar

```sh
swift test         # parsers, comandos root, el puente de Claude Code y su servidor HTTP
./build-app.sh     # genera build/Reloj.app (firma ad hoc, solo barra de menús)
```

Necesita macOS 14 o superior, Swift 6 y `adb` (platform-tools del SDK de Android; lo encuentra solo). Opcional: Tailscale (encuentra el reloj en cualquier red) y `scrcpy` (ver la pantalla). Copia `build/Reloj.app` a `/Applications` para que Spotlight y Raycast la encuentren.

## Uso

Aparece un icono de reloj en la barra de menús. Permite el acceso a la red local y las notificaciones cuando macOS lo pida.

- **Conectar**: prueba la última IP, los dispositivos ADB conectados, mDNS, los equipos Android en línea de Tailscale y, por último, escanea el puerto 5555 en las redes /24 del Mac. Confirma el modelo `Google Pixel Watch` y, si sale "No route to host", reinicia el servidor adb.
- **Estado**: IP, batería, almacenamiento libre, bloqueo de root desde la red y sus excepciones. Una comprobación en segundo plano cada minuto avisa cuando el reloj se conecta o se desconecta.
- **Acciones**: ver la pantalla (scrcpy), shell root en Terminal, captura al Escritorio, instalar un APK, bloquear o abrir root desde la red, permitir la IP de Tailscale de este Mac aunque esté bloqueado y reiniciar.
- **Abrir al iniciar sesión**: abre la app al iniciar sesión (activado por defecto la primera vez, para que los avisos sigan tras reiniciar el Mac).

## Claude Code

Reloj también lleva un pequeño servidor HTTP, el puente, para que el reloj siga tus sesiones de Claude Code: ver qué hace cada una, permitir o denegar un permiso y enviar un mensaje. El contrato está en [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

- **Puente**: arranca con la app en el puerto 47800. Los hooks solo se aceptan desde este Mac. El reloj firma cada petición (HMAC-SHA256 con la hora y un número de un solo uso) con una clave compartida que nunca viaja por la red. La clave se crea en el primer arranque en `~/Library/Application Support/Reloj/bridge.json` (modo 0600).
- **Hooks de Claude Code**: el interruptor añade ocho hooks `http` a `~/.claude/settings.json`, o quita justo esos. No se escribe nada hasta que lo pulsas. Antes guarda al lado una copia del archivo con fecha, y el resto de tus ajustes queda como estaba. Las sesiones nuevas cargan los hooks. Si el archivo está roto, una nota naranja bajo el interruptor lo dice en cuanto abres el menú, con la línea que mirar y un botón que abre el archivo; Reloj nunca lo arregla por ti, y el interruptor queda desactivado hasta que esté bien.
- **Sesiones**: título, proyecto y estado de cada sesión abierta. Un permiso pendiente muestra lo que se pide, con **Permitir** y **Denegar**. **Permitir** solo aparece si el comando o la ruta del archivo se ve entero en la línea, aquí y en el reloj; si no, puedes denegarlo o revisarlo en Claude Code. Llega un aviso cuando una sesión se queda esperando o termina un turno.
- **Permisos**: una petición espera al reloj hasta 60 s, y solo si la app del reloj o sus avisos han estado atentos al puente en los últimos 90 s. Si no, o cuando pasa el tiempo, decide el diálogo de Claude Code. El puente nunca permite por su cuenta.
- **Reloj**: tras conectar, Reloj escribe las direcciones de este Mac (Tailscale primero, luego la red local) y la clave en `/data/misc/reloj/bridge.json` del reloj por el shell root, y otra vez cuando cambian. La clave se pasa a `adb` por su entrada estándar, nunca como argumento, así que no aparece en `ps`.
- **Mensajes**: un mensaje desde el reloj ejecuta `claude -p --resume <id> -- <texto>` en la carpeta de la sesión, solo si la sesión está en reposo.

`RELOJ_E2E=1 swift test --filter ClaudeEndToEnd` pasa un `claude -p` real por el puente en un puerto libre, con hooks de proyecto en una carpeta temporal. Usa tu cuenta de Claude Code.

La interfaz está en español.
