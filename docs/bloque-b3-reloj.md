# Bloque B3 — El reloj del mesero

Guía para entender cómo está hecha la app de reloj de GastroFlow: Compose para Wear OS, una tarea por pantalla, vibraciones que se distinguen sin mirar y el mismo WebSocket que el teléfono y la TV.

---

## 1. Panorama del bloque

El teléfono toma los pedidos y la TV los cocina. Faltaba **avisarle al mesero sin que saque el teléfono**: Jess va con las manos ocupadas y lo que necesita saber cabe en una muñeca. El reloj le dice dos cosas:

1. **"Pedido listo · Mesa 4"** (`order:ready`): la cocina terminó; hay que llevarlo.
2. **"Mesa 4 pide la cuenta / cubiertos / mesero"** (`table:request`): alguien en el salón lo necesita.

Con cada tarea nueva el reloj **vibra**, con un patrón distinto para pedidos y para solicitudes. Jess abre la tarea, toca **Aceptar** (`task:accepted`) y, si era un pedido, **Confirmar entrega** (`delivery:confirmed`) al dejarlo en la mesa.

```mermaid
flowchart LR
    P["Teléfono"] -->|"order:new, table:request"| S["Servidor"]
    TV["TV cocina"] -->|"order:status ready"| S
    S -->|"sync, order:ready, table:request, order:status<br/>task:accepted, table:status"| W["Reloj<br/>(esta app)"]
    W -->|"task:accepted, delivery:confirmed"| S
    S -->|"task:accepted, order:status delivered"| P
```

La app vive en `apps/watch/` y **copia la arquitectura del teléfono**: las mismas capas (`data/`, `domain/`, `ui/`), el mismo `GastroSocket` con reconexión, el mismo `requestId`/`ack` y un `reduce` puro. Lo nuevo es todo lo que cambia por ser un reloj: la pantalla redonda, la corona, la batería y las vibraciones.

| Dato | Valor |
|---|---|
| Paquete | `com.gastroflow.watch` |
| Lenguaje y UI | Kotlin 2.5, Compose para Wear OS (Wear Compose Material 3, 1.7.2) |
| Android mínimo | API 30 (Wear OS 3) |
| Modo | **Independiente** (`standalone`): no necesita un teléfono emparejado |
| Red | OkHttp (WebSocket) + kotlinx.serialization (JSON) |
| Permisos | `INTERNET`, `VIBRATE`, tráfico sin cifrar (`ws://`) |
| Pruebas | 63 pruebas unitarias (JUnit + MockWebServer) |

---

## 2. Wear OS frente al teléfono

Un reloj no es un teléfono chiquito. Estas son las diferencias que cambiaron el código.

### 2.1 La pantalla es redonda

En un círculo de 1.4 pulgadas (unos 192–240 dp), **las esquinas no existen**: lo que se pone ahí se corta. Por eso:

- Los textos van **centrados** y con margen lateral proporcional al ancho (`Spacing.LIST_EDGE_FRACTION` = 5.2 % en la lista y `TASK_EDGE_FRACTION` = 10 % en la tarea).
- La lista es un `TransformingLazyColumn`: las tarjetas se **encogen y se redondean** al llegar al borde curvo de arriba o de abajo, en vez de cortarse.
- El botón principal es un `EdgeButton`: tiene la **forma de la parte de abajo del círculo** y se pega al borde sin dejar huecos.
- La hora va arriba con `TimeText`, curvada siguiendo el borde.
- El "borde de pantalla" que pide `DESIGN.md` es un **anillo** (`Modifier.screenRing`) que sigue el círculo; en relojes cuadrados se dibuja como rectángulo redondeado.

### 2.2 La corona (o el bisel) mueve la lista

Muchos relojes tienen una corona que gira o un bisel giratorio. Android los entrega como eventos de **desplazamiento rotatorio**. `TransformingLazyColumn` ya los atiende solo: girar la corona sube y baja la lista sin tocar la pantalla (que está mojada o con guantes). En el emulador se prueba así:

```bash
adb shell input rotaryencoder scroll --axis SCROLL,-1.5
```

### 2.3 La batería

Un reloj tiene unos 300 mAh; un teléfono, más de 4000. Decisiones que salen de ahí:

- **Fondo negro puro** (`#000`). En una pantalla OLED, un pixel negro está **apagado**: no gasta nada. El `noche` de la TV (`#14110F`) se ve casi igual, pero mantiene encendidos todos los pixeles.
- **Sin grano.** El ruido al 3 % de `DESIGN.md` prende pixeles sueltos en todo el fondo; en OLED sería gasto puro, y en 1.4 pulgadas ni se ve.
- **Nada se anima en reposo.** El punto de conexión solo "respira" mientras dice *Conectando…*; conectado, se queda quieto. El anillo se traza una vez al abrir la tarea y luego queda fijo.
- **Un solo reloj de "hace N min"** que se actualiza cada 30 s (`rememberNow`), no cada segundo.
- La conexión manda un `ping` cada 15 s (OkHttp), igual que el teléfono: suficiente para detectar que el wifi se fue sin despertar la radio a cada rato.

### 2.4 Por qué negro y no `noche`

Además de la batería: en la muñeca, con la luz del salón, el negro hace que **el anillo de color y el número sean lo único que brilla**. La tarea se lee de reojo, que es justo lo que se necesita. Y sobre negro todos los acentos de la paleta pasan contraste AA como texto (azulTalavera 4.8:1, chile 4.8:1), algo que sobre `carbon` no ocurre (ver 6.3).

### 2.5 Interacción

- **Una tarea por pantalla** y **un botón** por pantalla. Nada de menús ni de dos botones del mismo tamaño compitiendo.
- **Deslizar hacia la derecha regresa** (`SwipeToDismissBox`), como en todo Wear OS. Por eso no hay botón "Atrás".
- Los botones de la lista ocupan todo el ancho y miden al menos 48 dp de alto.

---

## 3. Arquitectura en capas

```mermaid
flowchart TB
    subgraph UI["ui/"]
        WA["WatchApp<br/>(navegación con SwipeToDismissBox)"]
        SC["screens/<br/>Start, Server, Tasks, Task"]
        CO["components/<br/>TaskCard, ScreenRing, ActionScaffold"]
        TH["theme/<br/>Color, Type, Shape, Spacing, Motion"]
        VM["AppViewModel"]
    end
    subgraph DOMAIN["domain/ (Kotlin puro, sin Android)"]
        RD["Tasks.kt<br/>reduce(estado, evento)"]
        VO["Voice.kt<br/>textos"]
        VI["Vibrations.kt<br/>patrones"]
    end
    subgraph DATA["data/"]
        TR["TaskRepository"]
        GS["ws/GastroSocket"]
        PR["protocol/<br/>Models, Messages"]
        ST["settings/<br/>mesero y servidor"]
        BZ["device/Buzzer"]
    end
    SC --> VM
    VM --> TR
    TR --> RD
    TR --> GS
    GS --> PR
    VM --> ST
    TR -->|"arrivals"| BZ
    BZ --> VI
    SC --> CO
    CO --> TH
    SC --> VO
```

- **`data/`** habla con el mundo: el servidor (`GastroSocket`), el disco (`SettingsRepository`, con DataStore) y el motor de vibración (`Buzzer`).
- **`domain/`** es Kotlin puro: la función `reduce`, los textos y los patrones. Se prueba sin emulador.
- **`ui/`** solo dibuja el estado que le da el `AppViewModel` y le avisa de los toques.

La regla es la misma que en el teléfono: **la UI nunca habla con el socket**. Toca un botón → `AppViewModel.perform()` → `TaskRepository.accept()` → `GastroSocket.request()` → espera el `ack` → `reduce` → la UI se redibuja sola porque observa un `StateFlow`.

---

## 4. De punta a punta: del teléfono al reloj

Este es el recorrido completo de un pedido, probado con el servidor real, el emulador de reloj y un cliente que hace de teléfono y de TV (`apps/watch/demo/demo.mjs`).

```mermaid
sequenceDiagram
    autonumber
    participant P as Teléfono
    participant S as Servidor
    participant TV as TV cocina
    participant W as Reloj
    W->>S: register (role watch, waiterId waiter-1)
    S-->>W: sync (pedidos listos de waiter-1)
    P->>S: order:new (mesa 4, 2 tacos)
    S-->>P: ack (o-0001)
    S->>TV: order:new
    TV->>S: order:status preparing
    TV->>S: order:status ready
    S->>W: order:ready (o-0001, mesa 4, resumen)
    Note over W: vibra 350-200-350 y aparece la tarjeta
    W->>S: task:accepted (order, o-0001)
    S-->>W: ack
    S->>P: task:accepted
    Note over W: "En camino"
    W->>S: delivery:confirmed (o-0001)
    S-->>W: ack
    S->>P: order:status delivered
    S->>TV: order:status delivered
    Note over W: la tarea se va de la lista
```

Detalles que importan:

- **El reloj se registra con `role: "watch"`** y el `waiterId` del mesero. El servidor le manda `order:ready` y `table:request` **solo a los relojes de ese mesero**.
- **`order:status` le llega a todos**: el reloj filtra por `waiterId` y lo usa para quitar pedidos que se entregaron desde otro dispositivo o que se cancelaron.
- **El `sync` reconstruye toda la lista.** Trae los pedidos listos, las **solicitudes pendientes** (`tableRequests`) y los pedidos que el mesero **ya aceptó** (`acceptedTasks`). Si el wifi se va o la app se reinicia, al volver la lista queda igual, con los pedidos "En camino" todavía en camino. El estado *Conectado* se muestra solo **después** del `sync`, como en el teléfono.
- **`serverTime` corrige el reloj.** El `sync` trae la hora del servidor; el reloj calcula su desfase y convierte `readyAt` y `createdAt` a su propia hora, así "hace 5 min" es cierto aunque el reloj vaya adelantado o atrasado.
- **Con dos relojes del mismo mesero**, el servidor avisa a los demás con `task:accepted` cuando uno acepta: la tarea desaparece (o queda "En camino") en todos.
- **Al cobrar la mesa** (`bill:paid`), el reloj recibe `table:status` con la mesa `free` y quita sus solicitudes pendientes; el servidor también las cierra, así que no vuelven en el `sync`.

---

## 5. Vibraciones

El mesero tiene que saber **qué** pasó sin mirar el reloj. Por eso hay dos patrones, definidos en `domain/Vibrations.kt` en el formato de `VibrationEffect.createWaveform` (pausa, vibra, pausa, vibra… en milisegundos):

| Tarea | Patrón | Se siente como |
|---|---|---|
| Pedido listo | `0, 350, 200, 350` | Dos pulsos largos: la campana de la cocina |
| Solicitud de mesa | `0, 90, 120, 90, 120, 90` | Tres toquecitos: alguien que toca la mesa |

```kotlin
object Vibrations {
    val ORDER_READY = longArrayOf(0, 350, 200, 350)
    val TABLE_REQUEST = longArrayOf(0, 90, 120, 90, 120, 90)
    fun patternFor(kind: TaskKind): LongArray = when (kind) {
        TaskKind.ORDER -> ORDER_READY
        TaskKind.REQUEST -> TABLE_REQUEST
    }
}
```

Reglas:

1. **Solo vibra lo nuevo.** `TaskRepository` compara el estado antes y después de cada evento (`newTasks`) y publica en `arrivals` solo las tareas que no existían. Un `order:status ready` que llega después del `order:ready` del mismo pedido no vuelve a vibrar.
2. **Nada vibra dos veces.** El repositorio recuerda qué tareas ya anunció (`announced`); si el `sync` de una reconexión trae otra vez el mismo pedido, no vibra.
3. **Un lote, una vibración.** Si un `sync` trae tres pedidos de golpe, el reloj vibra una vez, no tres. Si en el lote hay un pedido, gana el patrón de pedido (es lo más urgente: la comida se enfría).
4. `Buzzer` usa `VibratorManager` (Android 12+) y no hace nada si el reloj no tiene motor.

En la prueba completa se verificaron los dos patrones con `adb shell dumpsys vibrator_manager`: el pedido registró `0/350/200/350` y la solicitud tres pulsos de 90 ms.

---

## 6. Diseño: cómo se adaptó `DESIGN.md`

### 6.1 Lo que pide la sección 9 y cómo se cumple

| `DESIGN.md` (Reloj) | En la app |
|---|---|
| Fondo negro puro `#000` | `WatchColors.background = Palette.negro`, también en la ventana (`themes.xml`) para que no haya destello al abrir |
| Acentos de la paleta | Los tokens exactos: `achiote`, `agave`, `azulTalavera`, `maiz`, `chile`, `carbon`, `masa`… en `ui/theme/Color.kt` |
| Una tarea por pantalla, número enorme en Fraunces | `TaskScreen`: número de mesa en Fraunces 64 sp (52 sp en relojes de 192 dp) |
| Una línea de contexto | El resumen del pedido o la frase de la solicitud ("Pide la cuenta") |
| Pedido listo = borde `agave`; solicitud = borde `azulTalavera` | `Modifier.screenRing(color)`: un anillo de 4 dp en el borde de la pantalla |
| Botones grandes de una sola acción | Un `EdgeButton` por pantalla: *Aceptar*, *Confirmar entrega*, *Reintentar* o *Volver* |
| Fraunces solo en el número de mesa | Todo lo demás en Manrope; ids y tiempos en DM Mono |

<div class="shots">
<figure><img src="img/reloj/pedido-listo.png"><figcaption>Pedido listo: anillo agave, número en Fraunces, una línea de contexto y un solo botón.</figcaption></figure>
<figure><img src="img/reloj/solicitud.png"><figcaption>Solicitud de mesa: el mismo esqueleto con anillo azulTalavera.</figcaption></figure>
<figure><img src="img/reloj/lista.png"><figcaption>Lista: borde de 2 dp del color de la tarea; el resto es carbon.</figcaption></figure>
</div>

### 6.2 La escala tipográfica del reloj

Se usó la columna **Watch** de la escala de `DESIGN.md`, con los mismos nombres de token:

| Token | Watch | Dónde |
|---|---|---|
| `displayM` | 24 sp | Títulos de estados vacíos |
| `title` | 16 sp | "Mesero 1" en el inicio |
| `body` | 14 sp | Contexto de la tarea |
| `label` | 12 sp | Etiquetas en MAYÚSCULAS (+0.08 em), errores |
| `mono` | 13 sp | `o-0002 · 2 min`, hora de `TimeText` |
| *(nuevo)* `tableNumber` | 64 sp | El número de mesa: Fraunces 600, `opsz` 72, `SOFT` 50 |

`tableNumber` no está en la escala de `DESIGN.md` porque el documento solo dice "enorme". Se eligió 64 sp: es 4.5 veces el texto del cuerpo y deja espacio para el contexto encima del botón.

`GastroFlowTheme` llena **los 23 estilos** de la tipografía de Wear Material 3 con estos tokens. Así, aunque un componente de la librería use un estilo que no pedimos (por ejemplo el de `TimeText`), nunca aparece Roboto.

### 6.3 Contraste: dónde va el acento como texto

Se midió cada combinación (WCAG, 4.5:1 para texto normal):

| Texto | Sobre negro | Sobre `carbon` |
|---|---|---|
| `masa` | 17.7 | 14.5 |
| `masaMuted` | 9.3 | 7.6 |
| `agave` | 7.9 | 6.5 |
| `azulTalavera` | 4.81 | 3.95 ✗ |
| `chile` | 4.80 | 3.94 ✗ |

De ahí sale una regla: **en la tarea (sobre negro) la etiqueta va en el color del acento**; **en la tarjeta de la lista (sobre `carbon`) el acento va solo en el ícono y en el borde**, y la etiqueta en `masaMuted`. El texto de los botones es `noche` sobre `achiote` (5.16:1) o sobre `agave` (7.05:1). Nunca hay texto sobre `azulTalavera`.

### 6.4 Movimiento

Se usaron las duraciones y la curva de `DESIGN.md` (`Motion.kt`, copiado del teléfono): ease-out enfatizada, **sin rebotes**.

- **Entrar a una tarea:** 400 ms, aparece con fade y escala desde 0.96; al mismo tiempo el anillo se traza una vuelta desde las 12.
- **Regresar:** sin animación propia; el gesto de deslizar *es* la animación.
- **Una tarea que se va** (entregada, aceptada o atendida en otro lado): la lista la retira con `animateItem` en 250 ms y las demás suben a su lugar. Es la "animación sobria" que pide la tarea: nada de confeti.
- **Confirmación:** el botón muestra la palomita (el ícono `check`) y "Entregado" durante 900 ms y luego se regresa a la lista.

### 6.5 Revisión contra "Lo que NO hacemos" (sección 10)

| Regla | Resultado |
|---|---|
| Sin colores de Material ni Roboto | `ColorScheme` completo con tokens; tipografía completa; `TimeText` en DM Mono |
| Sin sombras genéricas | Ninguna. Las tarjetas se separan del negro por su superficie `carbon` y un borde de color de 2 dp |
| Con jerarquía | Número enorme → contexto → meta en gris; el botón es lo único lleno de color |
| Sin degradados ni neón | Colores planos |
| Sin clichés ni emojis | Íconos Material Symbols Rounded (peso 300) como vectores |
| Pantallas vacías con intención | "Todo servido." / "Un momento." / "No te llegan avisos." |

### 6.6 Lo que se corrigió en la revisión de capturas

La revisión se hizo comparando cada captura contra las secciones 9 y 10. Lo que no cumplía:

1. **El botón principal se veía pálido.** El `EdgeButton` dentro de `ScreenScaffold` se "encoge" hasta que la lista llega al final, y su texto quedaba al 50 %. Se creó `ActionScaffold`, que fija el botón abajo sin depender del scroll.
2. **"Confirmar entrega" se cortaba** ("Confirmar e…"). Ahora el texto del botón admite dos líneas centradas.
3. **El error quedaba debajo del botón.** Ahora el error **ocupa el lugar del contexto**, en dos líneas tamaño `label` con ícono `chile`; cabe entre el número y el botón sin mover nada.
4. **El estado vacío sin conexión mentía:** decía "SIN PENDIENTES" aunque el reloj no puede saberlo. Ahora el contador solo aparece conectado, y el texto dice lo que significa para el mesero: "No te llegan avisos."
5. **Se quedaba diciendo *Conectando…*** hasta 10 s con el servidor apagado (el tiempo de espera de la conexión). Ahora dice *Conectando…* solo en el primer intento; si falla, *Sin conexión* mientras sigue buscando.
6. **Espaciados fuera de la escala** (6 dp, 2 dp) se cambiaron a `Spacing.xs` (4 dp).
7. **Un "✓" escrito como carácter** (la fuente podría no tenerlo) se cambió por el ícono `check`.
8. **En relojes de 192 dp** el contexto quedaba tapado por el botón: el número baja a 52 sp, el botón usa el tamaño pequeño y el contexto queda en una línea.

---

## 7. Recorrido del código

### 7.1 `data/protocol/`

`Models.kt` y `Messages.kt` son la traducción a Kotlin de `PROTOCOL.md`, **solo con lo que el reloj usa**: pedidos, solicitudes, `sync`, `order:ready`, `order:status`, `table:request`, `ack` y `error`. Cualquier otro tipo de mensaje se decodifica como `ServerMessage.Ignored` en vez de fallar; así, si el servidor agrega mensajes, el reloj no se rompe.

```kotlin
fun encodeTaskAccepted(requestId: String, kind: TaskKind, id: String): String
fun encodeDeliveryConfirmed(requestId: String, orderId: String): String
fun decode(text: String): ServerMessage
```

### 7.2 `data/ws/GastroSocket.kt`

Es el del teléfono, con un solo cambio de comportamiento: **después del primer intento fallido dice *Sin conexión*** en vez de *Conectando…* (ver 6.6). Todo lo demás es igual: reconexión con espera creciente (1, 2, 4, 8 y 15 s), `CONNECTED` solo después del `sync`, y `request()` que manda un mensaje con `requestId` (prefijo `wt-`) y espera su `ack` o su `error` hasta 5 s.

### 7.3 `domain/Tasks.kt`: la lista como función pura

Todo lo que le pasa a la lista es un **evento**, y `reduce(estado, evento)` devuelve el estado nuevo:

| Evento | Efecto |
|---|---|
| `SessionStarted` | Otro mesero: lista vacía |
| `Synced` | Reconstruye los pedidos listos de este mesero, las solicitudes pendientes y el "en camino", con la hora corregida por `serverTime` |
| `OrderReady` | Agrega el pedido (si no estaba) |
| `OrderChanged` | Si sigue listo, lo agrega; si ya no (entregado, cancelado), lo quita |
| `TableRequested` | Agrega la solicitud |
| `Accepted` | Pedido: queda "En camino". Solicitud: se quita (no tiene segundo paso). Viene del `ack` o del aviso de otro reloj |
| `TableFreed` | La mesa se pagó: quita sus solicitudes (los pedidos se quedan) |
| `Delivered` | Quita el pedido |

```kotlin
is TaskEvent.Accepted -> {
    val key = taskKey(event.kind, event.id)
    when (event.kind) {
        // An order still has to be carried to the table: it stays, now "en camino".
        TaskKind.ORDER -> state.copy(tasks = state.tasks.map { if (it.key == key) it.copy(accepted = true) else it })
        // A request has no second step in PROTOCOL.md: accepting it is completing it.
        TaskKind.REQUEST -> state.remove(key)
    }
}
```

**Orden:** la más vieja primero (`since`). Un detalle encontrado en la prueba completa: el reloj del emulador iba 9 s atrás del servidor, y mezclar la hora del servidor (`readyAt`) con la del reloj desordenaba la lista. Ahora los eventos en vivo usan la hora del reloj, y el `sync` convierte las horas del servidor con el desfase que da `serverTime` (nunca en el futuro). Hay pruebas para cada caso.

### 7.4 `data/repository/TaskRepository.kt`

Une el socket con `reduce`:

- Convierte cada `ServerMessage` en un `TaskEvent` y lo aplica (`applyEvent`, sincronizado).
- Publica `state` (la lista), `connection` (el punto de conexión) y `arrivals` (lo nuevo, para vibrar).
- `accept(task)` y `confirmDelivery(task)` mandan la petición y **solo cambian la lista cuando llega el `ack`**. Si llega un `error`, la lista queda igual y la pantalla muestra el texto.

```kotlin
sealed interface ActionResult {
    data object Done : ActionResult
    data class Failed(val code: String, val message: String) : ActionResult
}
```

### 7.5 `domain/Voice.kt`: la voz de `DESIGN.md`

Todos los textos están aquí, no regados por las pantallas, y se prueban:

| Situación | Texto |
|---|---|
| Solicitud | "Pide la cuenta", "Pide cubiertos: para dos", "Pide mesero" |
| Sin red al tocar | "Sin conexión. Acércate al wifi." → botón **Reintentar** |
| Sin respuesta | "El servidor no contestó." → **Reintentar** |
| El pedido ya no está listo | "Ese pedido ya no está listo. Pregunta en cocina." → **Volver** |
| Vacío | "Todo servido." / "Te aviso cuando haya algo." |

Los errores que **se arreglan reintentando** (sin red, sin respuesta) ofrecen *Reintentar*; los que el servidor rechazó por una razón (`NOT_FOUND`, `FORBIDDEN`, `INVALID_TRANSITION`) ofrecen *Volver*, porque reintentar daría el mismo error (`canRetry`).

### 7.6 `ui/`

- **`WatchApp.kt`**: `AppScaffold` con `TimeText` y una pila de rutas (`Start`, `Server`, `Tasks`, `Task`). `SwipeToDismissBox` dibuja la pantalla anterior detrás mientras se desliza.
- **`AppViewModel.kt`**: la pila de navegación, el borrador del servidor y la acción en curso (`ActionUi`: enviando, falló o hecho). Mientras está "enviando", un segundo toque no hace nada.
- **`components/ActionScaffold.kt`**: la pantalla de una tarea con el `EdgeButton` fijo abajo.
- **`components/ScreenRing.kt`**: el anillo de color en el borde.

```kotlin
fun Modifier.screenRing(color: Color, progress: () -> Float = { 1f }): Modifier
```

  `progress` es una función y se lee **al dibujar**: el anillo se anima sin volver a componer la pantalla (menos trabajo, menos batería).
- **`screens/TaskScreen.kt`**: etiqueta → número → contexto → meta, o etiqueta → número → error. Si la tarea desaparece mientras está abierta (otro reloj la atendió), muestra "Ya se atendió." con *Volver*.

### 7.7 Las pruebas (63)

| Archivo | Pruebas | Qué cubre |
|---|---|---|
| `ProtocolCodecTest` | 15 | Cada mensaje entrante y saliente; el `sync` nuevo y el de un servidor viejo; tipos desconocidos |
| `GastroSocketTest` | 7 | Registro, `ack`, `error`, tiempo agotado, reconexión, *Sin conexión* sin parpadeo |
| `TaskRepositoryTest` | 9 | Aceptar y entregar con `ack`; vibrar solo lo nuevo; un lote, un aviso; reinicio; otro reloj y mesa pagada |
| `TaskReducerTest` | 23 | Cada evento de `reduce`, filtros por mesero, orden por hora, `serverTime`, solicitudes del `sync`, mesa pagada |
| `VoiceTest` | 9 | Frases, tiempos ("ahora", "5 min", "1 h 05"), errores, cuándo reintentar |

---

## 8. Capturas de pantalla

Tomadas en el emulador *Wear OS XL Round* (480 × 480 px, 240 dp) con el servidor real.

<div class="shots">
<figure><img src="img/reloj/inicio.png"><figcaption>Inicio: elegir mesero; el último usado queda marcado. Abajo, el servidor.</figcaption></figure>
<figure><img src="img/reloj/lista.png"><figcaption>Lista: un pedido listo y una solicitud, la más vieja arriba.</figcaption></figure>
<figure><img src="img/reloj/lista-girada.png"><figcaption>La misma lista después de girar la corona.</figcaption></figure>
<figure><img src="img/reloj/pedido-listo.png"><figcaption>Pedido listo: anillo agave y "Aceptar".</figcaption></figure>
<figure><img src="img/reloj/aceptado.png"><figcaption>Aceptado: confirmación de 900 ms con ícono.</figcaption></figure>
<figure><img src="img/reloj/en-camino.png"><figcaption>En camino: el botón cambia a "Confirmar entrega" en agave.</figcaption></figure>
<figure><img src="img/reloj/solicitud.png"><figcaption>Solicitud: anillo azulTalavera, "Pide la cuenta".</figcaption></figure>
<figure><img src="img/reloj/vacio.png"><figcaption>Vacío y conectado: "Todo servido."</figcaption></figure>
<figure><img src="img/reloj/conectando.png"><figcaption>Primer intento de conexión.</figcaption></figure>
<figure><img src="img/reloj/desconectado.png"><figcaption>Desconectado: dice qué significa y qué hacer.</figcaption></figure>
<figure><img src="img/reloj/error.png"><figcaption>Error al aceptar sin red: qué pasó, qué hacer, "Reintentar".</figcaption></figure>
<figure><img src="img/reloj/reconectado.png"><figcaption>Al volver el servidor, el sync rehace el pedido listo con su hora real.</figcaption></figure>
</div>

---

## 9. Cómo correrla en el emulador de Wear OS

### 9.1 Pruebas unitarias (sin emulador)

```bash
cd apps/watch
./gradlew testDebugUnitTest
```

### 9.2 Crear el emulador (una sola vez)

1. Android Studio → **Device Manager** → **+** → **Create Virtual Device**.
2. Categoría **Wear OS** → *Wear OS Large Round* (o *Small Round* para probar 192 dp).
3. Imagen del sistema: **Wear OS 5 o superior** (API 34+), x86_64.
4. 512 MB de RAM bastan. Si la compu tiene poca memoria, cierra el emulador de teléfono antes.

### 9.3 Prueba completa

1. **Servidor** (en otra terminal):

   ```bash
   cd server
   pnpm db:reset
   pnpm dev
   ```

   Debe decir `[ws] GastroFlow listening on ws://localhost:3000`.

2. **Reloj:** en Android Studio abre `apps/watch`, elige el emulador de Wear OS y presiona **Run**.
3. **Inicio:** toca **Mesero 1**. El servidor por omisión es `ws://10.0.2.2:3000` (la compu vista desde el emulador). Arriba debe decir **En línea** (punto agave) y abajo "Todo servido.".
4. **Teléfono y TV.** Puedes abrir `apps/phone` y `apps/tv` en sus emuladores, o simularlos con el cliente de la demo (Node 22+, sin instalar nada):

   ```bash
   cd apps/watch/demo
   node demo.mjs order     # el "teléfono" pide y la "TV" lo marca listo: el reloj vibra
   node demo.mjs request 4 bill   # la mesa 4 pide la cuenta
   node demo.mjs full      # todo el recorrido: pedido, aceptar, entregar y cobrar
   ```

   En modo `full`, el script espera a que tú toques **Aceptar** y **Confirmar entrega** en el reloj, y luego cobra la cuenta (`pay`). El servidor y el mesero se cambian con las variables `GASTROFLOW_URL` y `GASTROFLOW_WAITER`.
5. **Vibración:** el emulador no vibra, pero se puede ver:

   ```bash
   adb shell dumpsys vibrator_manager
   ```

6. **Corona:** con la lista llena, gira la corona con la rueda del ratón sobre el emulador, o:

   ```bash
   adb shell input rotaryencoder scroll --axis SCROLL,-1.5
   ```

7. **Sin conexión:** detén el servidor (Ctrl+C). El punto cambia a *Sin conexión*; abre una tarea y toca **Aceptar**: debe decir "Sin conexión. Acércate al wifi." Vuelve a arrancar el servidor: el reloj se reconecta solo y la lista se rehace.

### 9.4 En un reloj real

1. En el reloj: **Ajustes → Sistema → Acerca de → Versiones**, toca 7 veces *Número de compilación*. Luego **Opciones de desarrollador → Depuración por wifi**.
2. `adb pair` y `adb connect` con la IP y el puerto que muestra el reloj.
3. En la app, **Servidor** → escribe `ws://IP-DE-TU-COMPU:3000` → **Guardar**. El reloj y la compu deben estar en la misma red wifi.

---

## 10. Errores comunes

| Síntoma | Causa | Qué hacer |
|---|---|---|
| Se queda en *Sin conexión* en el emulador | Escribiste `localhost`: para el emulador, `localhost` es el propio emulador | Usa `ws://10.0.2.2:3000` |
| *Sin conexión* en un reloj real | El reloj no conoce `10.0.2.2`, o el wifi del reloj está apagado (muchos relojes lo apagan si hay Bluetooth) | Usa la IP de la compu; en el reloj, **Ajustes → Conectividad → Wi-Fi** encendido |
| `CLEARTEXT communication not permitted` | Android bloquea `ws://` sin cifrar | El manifiesto ya trae `usesCleartextTraffic="true"`; no lo quites |
| No conecta aunque la IP es correcta | El Firewall de Windows bloquea el puerto 3000 | Permite Node.js en redes privadas |
| El reloj no vibra | Modo *No molestar* o *Teatro* en el reloj; el emulador no vibra nunca | Revisa con `dumpsys vibrator_manager` |
| Una solicitud desapareció sin tocarla | Otro reloj del mismo mesero la aceptó, o se cobró la mesa | Es lo esperado: ya se atendió |
| Después de reiniciar faltan solicitudes o el "En camino" | El servidor es anterior al bloque B3 y su `sync` no trae `tableRequests` ni `acceptedTasks` | Actualiza el servidor (`git pull` y reinícialo) |
| `adb shell input rotaryencoder scroll 2` no hace nada | Falta `--axis` | `adb shell input rotaryencoder scroll --axis SCROLL,-1.5` |
| `INSTALL_FAILED_INSUFFICIENT_STORAGE` o el emulador va muy lento | Poca RAM o disco en la compu | Cierra los demás emuladores; *Wipe Data* en el Device Manager |
| Con `adb shell wm size 384x384` se corta el anillo arriba a la izquierda | El emulador sigue aplicando la máscara redonda del tamaño real (480 px) | Para probar 192 dp crea un AVD *Small Round*; no uses `wm size` |
| `Unable to delete directory ... build` | OneDrive bloquea archivos de la carpeta | Borra `apps/watch/app/build`; pausa OneDrive al compilar |

### Lo que se agregó al protocolo para el reloj

Al probar el reloj salieron cinco huecos del protocolo. Se cerraron en `PROTOCOL.md` ("Cambios del bloque B3") y en el servidor, **solo agregando** campos y destinatarios: el teléfono y la TV no cambiaron.

| Hueco | Arreglo |
|---|---|
| El `sync` del reloj no traía las **solicitudes pendientes** | `sync.tableRequests`: las de ese mesero que nadie aceptó y cuya mesa no se pagó después |
| El `sync` no decía qué pedidos **ya aceptó** el mesero | `sync.acceptedTasks`: pedidos aceptados que siguen `ready` ("En camino") |
| No había aviso cuando **otro reloj** aceptaba | `task:accepted` llega también a los demás relojes del mesero |
| No había aviso cuando **se pagaba la mesa** | `table:status` llega también al reloj del mesero de la mesa; pagar cierra las solicitudes pendientes |
| No había **hora del servidor** | `sync.serverTime`, y `createdAt` en cada `TableRequest` |

Lo único que sigue igual a propósito: una solicitud **no tiene un paso de "atendida"**; aceptarla es atenderla.
