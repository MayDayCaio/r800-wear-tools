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

En el reloj no se escribe nada. Reloj deja `/data/misc/reloj/bridge.json` (hosts, puerto, token) con la shell de root. La app lo lee una vez por el telnet local de root (`127.0.0.1:23`), guarda una copia en su almacenamiento privado y lo vuelve a leer cuando el puente rechaza sus peticiones o no responde. Prueba los hosts en orden. Si el archivo trae una dirección de Tailscale (`100.64.0.0/10`), la app usa solo esa; las de la red local solo se usan cuando no hay ninguna dirección de Tailscale.

El puente habla HTTP sin cifrar y el token nunca viaja: es la clave de una firma HMAC-SHA256 que lleva cada petición, junto con la hora y un nonce que el puente acepta una sola vez (protocolo, «Version 2»). Una petición copiada no se puede repetir ni cambiar. Si el reloj tiene mal la hora, el primer rechazo del puente le dice la suya y la app reintenta una vez. Firmar no es cifrar: por Tailscale el enlace va cifrado; en una red local se puede leer lo que el reloj muestra y envía, así que sin Tailscale úsalo solo en una red de confianza.

## Pantallas

- **Al abrir la app** con una sesión que pide permiso, va directa a la petición (la que caduca antes), también si la app ya estaba abierta en segundo plano; desde una notificación o el tile va a esa sesión, y a su petición si tiene una. Nunca cambia de pantalla cuando ya has tocado algo, y un mensaje que estabas escribiendo se queda debajo de la petición. **Con la app en pantalla**, una petición que llega después también la ocupa, en cuanto llevas un momento sin tocarla: se pone encima de lo que estabas haciendo, y al responderla vuelves ahí. Nunca te quita otra petición que estés decidiendo, ni el teclado mientras escribes; va después.
- **Sesiones.** Primero la que te espera. Una fila queda en el centro de la pantalla redonda, con el estado en una línea propia, el título en dos como mucho (cortado tras una palabra entera) y el proyecto; las filas de arriba y abajo solo muestran su título. Cada clic del bisel baja una fila, con un toque de vibración.
- **Sesión.** Compuesta para el círculo y centrada: estado, título, la única acción (o una línea que dice por qué no hay) y después el último mensaje. Lo que se desplaza hacia arriba o hacia abajo se estrecha con la pantalla en vez de cortarse, y la última línea puede subir hasta el centro. El bisel lo desplaza. Un mensaje a una sesión que está trabajando dice «La sesión está ocupada»; si el Mac no puede arrancar Claude, «Claude no está disponible en el Mac».
- **Permiso.** La herramienta, lo que quiere hacer y el tiempo que queda dando la vuelta al borde. «Denegar» y «Permitir» miden lo mismo: permitir ejecuta una orden en el Mac y no se puede deshacer, así que no es más fácil de acertar. Los dos ignoran los toques durante los primeros 0,6 s, para que un toque dirigido a la pantalla anterior no responda por ti. Denegar no pide confirmación. Si se acaba el tiempo: «Caducó: decide en el Mac». El reloj nunca permite por su cuenta. La petición se ve entera y se desplaza (con el dedo o con el bisel). «Permitir» solo aparece cuando el reloj puede enseñarlo todo: una petición de `Bash`, `Write`, `Edit`, `MultiEdit` o `NotebookEdit` que el puente marca como `complete` (el resumen es la orden o la ruta entera). En el resto solo está «Denegar», en el mismo sitio, y la nota «Permitir: en el Mac» donde iría el otro botón. Una respuesta que llega cuando el puente ya ha soltado la petición dice «Caducó: decide en el Mac».
- **Mensaje**, solo para una sesión en reposo. Dictado si el reloj tiene reconocimiento de voz, el teclado del sistema si no, y cuatro respuestas de un toque. Siempre lees el texto antes de enviarlo.
- **Estados vacíos y de error.** Dicen qué pasa y qué hacer: «Abre Reloj en el Mac y pulsa Conectar».

## Avisos

Un servicio en primer plano mantiene una consulta larga abierta con el puente y avisa cuando una sesión empieza a esperarte (con «Permitir» y «Denegar» en la notificación si pide permiso) o termina un turno. Las notificaciones se quitan cuando la sesión sigue adelante. Lo que ya se avisó se recuerda aunque el servicio se reinicie, así que vuelve en silencio en vez de vibrar otra vez. Un botón de una notificación solo responde a la petición para la que se creó: si la sesión ya está con otra, el toque no hace nada. Si el Mac no responde, espera cada vez más entre intentos: hasta un minuto con la app abierta y hasta diez minutos si solo está el servicio. Abrir la app reintenta al momento. Por eso, cuando el Mac vuelve, el primer aviso puede tardar hasta diez minutos.

Viene activado y tiene un interruptor en *ajustes*. Gasta algo de batería: el reloj mantiene una conexión abierta. Con el interruptor apagado no queda nada en segundo plano ni arranca al encender el reloj.

## Tile

Muestra la sesión más urgente (estado y título). Un toque abre la app en ella.

## Leer el estado desde otra app

Un content provider de solo lectura deja que otra app del reloj (el launcher) muestre el estado de Claude: su mascota puede distinguir una sesión que pide permiso, un Mac fuera de alcance y un turno que acaba de terminar.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permiso | `dev.caio.claudewatch.permission.READ_STATE` (nivel `normal`: se declara con `<uses-permission>`) |
| Filas | Todas las sesiones vivas (sin las `ended`), la más urgente primero según el orden de la app (peticiones de permiso abiertas, esperando, trabajando, en reposo, desconocido), como mucho 8. La primera fila es la sesión más urgente. Ninguna si el puente no ha respondido |
| Columnas | ver abajo; se respeta la proyección |
| Extra del cursor `link` | `online` (el puente respondió), `unreachable` (hay un puente configurado pero el Mac no respondió), `unconfigured` (nunca se configuró, o su clave fue rechazada). No viene mientras la app aún no lo ha intentado. Se lee con `cursor.getExtras()` |

| Columna | Tipo | Valor |
|---|---|---|
| `title` | texto | El título de la sesión en una línea; `Sesión sin título` si no tiene (nunca el proyecto) |
| `status` | texto | El valor del puente: `waiting`, `working`, `idle`, `unknown` |
| `pending_seconds` | entero o null | Segundos enteros que le quedan a una petición de permiso abierta, de 1 a 86400, calculados con la caducidad del puente y el reloj del Mac al consultar; null sin petición abierta, nunca 0 ni negativo |
| `idle_seconds` | entero o null | En una fila `idle`, segundos desde que la app vio esa sesión pasar de `working` o `waiting` a `idle` (el `updatedAt` del puente en el primer estado en reposo que vio); null si no lo vio (por ejemplo, el turno terminó sin nada consultando, o la sesión pudo hacer otro turno entre dos lecturas que la app no pudo seguir) y en cualquier otra fila. Nunca se envía una suposición: lo desconocido es null. El launcher aún no lo lee; un cambio posterior hará que `idle_seconds < 180` sea su mascota `DONE` |

Sin proyección llegan las cuatro columnas en ese orden. Con proyección llegan las columnas conocidas pedidas, en el orden pedido y una vez cada una, y los nombres desconocidos se ignoran; si no se pide ninguna conocida, llegan las cuatro. La selección y el orden se ignoran. Quien pide solo `title` y `status`, o los lee por nombre, sigue funcionando igual.

En Android 11 quien lee también necesita `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

Una consulta puede tardar unos segundos porque puede preguntar al puente, así que hazla fuera del hilo principal. El provider notifica la URI cada vez que cambia lo que devolvería mientras la app consulta el puente, es decir, con la app en pantalla o los avisos activados: una sesión que cambia de estado, una petición de permiso nueva o respondida, un turno que termina, el Mac que se pierde o vuelve. Al empezar a vigilar llega una notificación con el estado actual. Los cambios en lo que no se expone (qué hace una sesión, su proyecto, sus mensajes) no notifican. Nada sondea para ello, y una cuenta atrás que baja no es un cambio: quien lee descuenta `pending_seconds` desde el momento en que lo leyó.

**Privacidad.** El permiso es `normal` porque el launcher y esta app son compilaciones debug firmadas con claves distintas, y un permiso de firma no funcionaría. Eso significa que cualquier app instalada en el reloj puede pedirlo y leer el provider. Por eso solo sale lo que necesita la mascota del launcher: las cuatro columnas y el extra `link`. Ni identificadores de sesión, ni proyectos, ni actividad, ni mensajes, ni comandos, ni rutas, ni tokens, y el título nunca recurre al nombre del proyecto.

## Capturas sin reloj

`./gradlew testDebugUnitTest` también dibuja todas las pantallas y estados fuera del reloj (Roborazzi sobre los gráficos nativos de Robolectric, con las fuentes y los textos reales) con la geometría del reloj, 360 × 360 px a 300 dpi, redonda, y escribe un PNG por estado en `screenshots/` y hojas de contacto de seis en `screenshots/sheets/`. Los PNG son la pantalla redonda sobre negro, como una captura del reloj; en las hojas las esquinas de fuera del círculo son grises, así que lo que llega al borde se ve cortado contra él. No se comprueba ningún píxel: las imágenes son para mirarlas. Los escenarios están en `ScreenshotTest.kt`; se añade uno con una línea `shot("nombre") { … }`.

## Código

Las decisiones están en Kotlin puro con tests de JUnit: `Model.kt` (lectura del protocolo), `Logic.kt` (orden, urgencia, etiquetas, cuenta atrás, qué notificar, ritmo de consulta, qué pueden leer otras apps), `Signing.kt` (la firma de las peticiones, con el vector de prueba del protocolo fijado en `SigningTest`), `BridgeClient.kt` (HTTP, probado contra un puente falso en 127.0.0.1) y `ConfigStore.kt`. `Round.kt` tiene la geometría de la pantalla redonda (cuánto debe encoger una línea para no salirse del borde) y la página que la usa. `Bridge.kt` lleva el único bucle de consulta, que comparten la actividad, el servicio, el tile y el provider.

## Tipografías

Radio Canada (variable, anchura y peso) para todas las palabras y cifras, y Atkinson Hyperlegible Mono solo para lo que una herramienta va a ejecutar en el Mac (un comando, una ruta). Las dos con la SIL Open Font License; las licencias están en `app/src/main/assets/licenses/`.

El reloj se lee de un vistazo, así que nada va por debajo de 12 sp ni de peso 500; los papeles están en `Theme.kt` (`Heading`, `Title`, `ProseLines`, `Label`, `Hint`, `Code`). Un bloque de texto ocupa la altura para la que se compuso su pantalla, no la que le darían las métricas de la fuente, así que cambiar de letra no mueve la composición.
