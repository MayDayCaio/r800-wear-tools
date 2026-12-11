[English](README.md) · **Español** · [Português (Brasil)](README.pt-BR.md)

# Claude para el reloj

Una app de Wear OS que hace de mando a distancia de las sesiones de Claude Code que tienes en el Mac: ves qué hace cada una, permites o deniegas un permiso y le mandas un mensaje a una sesión que está en reposo. La interfaz está en español.

Habla con el puente que vive en la app de barra de menús Reloj. El contrato entre los dos está en [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

Hecha para un Samsung Galaxy Watch SM-R800 con un port no oficial de Wear OS 3.5 (Android 11, pantalla redonda de 360×360, bisel giratorio).

## Compilar y probar

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```

Hace falta JDK 17 y el SDK de Android (`local.properties` con `sdk.dir`). El APK queda en `app/build/outputs/apk/debug/app-debug.apk`. La versión release sale firmada si existe `../private/signing/release.properties`.

## Conexión

En el reloj no se escribe nada. Reloj deja `/data/misc/reloj/bridge.json` (hosts, puerto, token) con la shell de root. La app lo lee una vez por el telnet local de root (`127.0.0.1:23`), guarda una copia en su almacenamiento privado y lo vuelve a leer cuando el puente rechaza el token o no responde. Prueba los hosts en orden. Si el archivo trae una dirección de Tailscale (`100.64.0.0/10`), la app usa solo esa y nunca manda el token a una dirección de la red local; las de la red local solo se usan cuando no hay dirección de Tailscale.

El puente habla HTTP sin cifrar con un token. Por Tailscale el enlace va cifrado. Sin Tailscale el token viaja en claro por la red local, y quien lo lea puede permitir herramientas y mandar mensajes, así que úsalo solo en una red de confianza.

## Pantallas

- **Sesiones.** Primero la que te espera. Una fila queda en el centro de la pantalla redonda; cada clic del bisel baja una fila, con un toque de vibración.
- **Sesión.** Estado, título, la acción y después el último mensaje. El bisel lo desplaza.
- **Permiso.** La herramienta, lo que quiere hacer y el tiempo que queda dando la vuelta al borde. «Denegar» y «Permitir» miden lo mismo: permitir ejecuta una orden en el Mac y no se puede deshacer, así que no es más fácil de acertar. Los dos ignoran los toques durante los primeros 0,6 s, para que un toque dirigido a la pantalla anterior no responda por ti. Denegar no pide confirmación. Si se acaba el tiempo: «Caducó: decide en el Mac». El reloj nunca permite por su cuenta. La petición se ve entera y se desplaza (con el dedo o con el bisel). «Permitir» solo aparece cuando el reloj puede enseñarlo todo: una petición de `Bash`, `Write` o `Edit` cuyo resumen no ha cortado el puente. En el resto solo está «Denegar» y la nota «Para permitir, míralo en el Mac».
- **Mensaje**, solo para una sesión en reposo. Dictado si el reloj tiene reconocimiento de voz, el teclado del sistema si no, y cuatro respuestas de un toque. Siempre lees el texto antes de enviarlo.
- **Estados vacíos y de error.** Dicen qué pasa y qué hacer: «Abre Reloj en el Mac y pulsa Conectar».

## Avisos

Un servicio en primer plano mantiene una consulta larga abierta con el puente y avisa cuando una sesión empieza a esperarte (con «Permitir» y «Denegar» en la notificación si pide permiso) o termina un turno. Las notificaciones se quitan cuando la sesión sigue adelante. Si el Mac no responde, espera cada vez más entre intentos: hasta un minuto con la app abierta y hasta diez minutos si solo está el servicio. Abrir la app reintenta al momento. Por eso, cuando el Mac vuelve, el primer aviso puede tardar hasta diez minutos.

Viene activado y tiene un interruptor en *ajustes*. Gasta algo de batería: el reloj mantiene una conexión abierta. Con el interruptor apagado no queda nada en segundo plano ni arranca al encender el reloj.

## Tile

Muestra la sesión más urgente (estado y título). Un toque abre la app en ella.

## Leer el estado desde otra app

Un content provider de solo lectura deja que otra app del reloj (el launcher) muestre el estado de Claude.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permiso | `dev.caio.claudewatch.permission.READ_STATE` (nivel `normal`: se declara con `<uses-permission>`) |
| Columnas | `title` (texto), `status` (texto: `waiting`, `working`, `idle`, `unknown`) |
| Filas | Una, la de la sesión más urgente. Ninguna si no hay sesión viva, el puente no está configurado o el Mac no responde |

En Android 11 quien lee también necesita `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

Solo salen esos dos valores: ni identificadores, ni mensajes, ni proyectos, ni tokens. La proyección, la selección y el orden se ignoran. Una consulta puede tardar unos segundos porque puede preguntar al puente, así que hazla fuera del hilo principal. El provider notifica la URI cuando cambia el resumen y los avisos están activados.

El permiso es `normal` porque el launcher y esta app son compilaciones debug firmadas con claves distintas, y un permiso de firma no funcionaría. Cualquier app instalada en el reloj puede pedirlo.

## Código

Las decisiones están en Kotlin puro con tests de JUnit: `Model.kt` (lectura del protocolo), `Logic.kt` (orden, urgencia, etiquetas, cuenta atrás, qué notificar, ritmo de consulta), `BridgeClient.kt` (HTTP, probado contra un puente falso en 127.0.0.1) y `ConfigStore.kt`. `Bridge.kt` lleva el único bucle de consulta, que comparten la actividad, el servicio, el tile y el provider.

## Tipografías

Cormorant y JetBrains Mono, las dos con la SIL Open Font License. Las licencias están en `app/src/main/assets/licenses/`.
