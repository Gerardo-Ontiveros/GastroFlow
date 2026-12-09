# Bloque B2 — La app del mesero

Guía para entender, línea por línea, cómo está hecha la app de teléfono de GastroFlow: Kotlin, Jetpack Compose, el WebSocket con reintento idempotente, el carrito, la cuenta y el sistema de diseño "Comanda".

---

## 1. Panorama del bloque

El servidor ya sabe recibir pedidos, llevar mesas y cobrar cuentas; la TV ya muestra la cocina. Faltaba **el mesero**: Jess, con el teléfono en la mano, en medio del salón. Esta app le deja:

1. **Ver el salón**: las 8 mesas en un plano, con un anillo de color que dice si están libres, ocupadas o pidiendo la cuenta. Cambia en vivo con `table:status`.
2. **Ver una mesa**: sus pedidos como **comandas** de cocina, con el estado en vivo (`order:status`), y avisar al reloj (`table:request`: mesero, cubiertos u otra cosa).
3. **Tomar la orden**: menú con foto, precio y alérgenos; lo que se acabó aparece apagado (`inventory:depleted`).
4. **Enviar el pedido** (`order:new`) **sin duplicarlo nunca**, aunque se caiga el wifi justo al enviarlo.
5. **Cobrar**: la cuenta como ticket impreso, con propina y división (`bill:create`), y el cobro simulado (`bill:paid`).
6. **Recibir avisos**: cuando su reloj acepta una tarea, o cuando uno de sus pedidos está listo o se entregó.

```mermaid
flowchart LR
    P["Phone<br/>(esta app)"] -->|"order:new, table:request<br/>bill:create, bill:paid"| S["Servidor"]
    S -->|"sync, order:status, table:status<br/>task:accepted, inventory:depleted"| P
    S -->|"order:new"| TV["TV cocina"]
    S -->|"table:request, order:ready"| W["Reloj"]
```

La app vive en `apps/phone/` y **copia la arquitectura de la TV** (`apps/tv/`): las mismas capas, el mismo cliente WebSocket con reconexión, el mismo `requestId`/`ack` y un `reduce` puro. Si ya entendiste la TV, aquí reconocerás casi todo; lo nuevo es el carrito, la cuenta, la bandeja de salida y el sistema de diseño.

| Dato | Valor |
|---|---|
| Paquete | `com.gastroflow.phone` |
| Lenguaje y UI | Kotlin 2.5, Jetpack Compose + Material 3 |
| Android mínimo | API 26 (Android 8) |
| Red | OkHttp (WebSocket) + kotlinx.serialization (JSON) |
| Guardado local | DataStore (mesero, servidor, tema, pedidos por enviar) |
| Pruebas | 62 pruebas unitarias (JUnit + MockWebServer) |

## 2. Kotlin mínimo para leer el código

No necesitas saber todo Kotlin. Con estas cuatro ideas lees el 90 % de la app.

### 2.1 `data class`: datos con nombre

```kotlin
data class CartLine(
    val dishId: String,
    val quantity: Int,
    val notes: String = "",   // valor por defecto
)
```

Kotlin escribe por ti `equals`, `toString` y **`copy`**. Como todo es `val` (no se puede cambiar), para "modificar" se crea una copia:

```kotlin
val line = CartLine("tacos_pastor", 1)
val two = line.copy(quantity = 2)   // line sigue valiendo 1
```

Toda la app trabaja así: **nada se modifica, todo se copia**. Por eso es fácil probarla: el mismo dato de entrada siempre da el mismo resultado.

### 2.2 `sealed interface`: "una de estas opciones, y ninguna más"

```kotlin
sealed interface OrderResult {
    data class Sent(val order: Order) : OrderResult       // el servidor lo creó
    data class Queued(val clientOrderId: String) : OrderResult  // sin señal: espera
    data class Rejected(val code: String, val message: String) : OrderResult  // dijo que no
}
```

Con `when`, el compilador **te obliga** a cubrir todos los casos. Si mañana agregas un cuarto caso, cada `when` que lo olvide deja de compilar:

```kotlin
when (result) {
    is OrderResult.Sent -> mostrar("Pedido en cocina")
    is OrderResult.Queued -> mostrar("Sin señal, lo envío al volver")
    is OrderResult.Rejected -> mostrarError(result.message)
}
```

### 2.3 Null safety: el `?` es parte del tipo

`String` nunca es `null`; `String?` puede serlo, y Kotlin no te deja usarlo sin revisar.

```kotlin
val waiterId: String? = table.waiterId          // null si la mesa está libre
val name = waiterId?.let { waiterName(it) }     // ?. : solo si no es null
    ?: "Sin mesero"                              // ?: : si fue null, usa esto
```

El JSON del servidor trae `null` en varios campos (`startedAt`, `method`, `waiterId`); en el modelo esos campos son `Long?` o `String?`, y el compilador cuida que nunca los uses sin revisar.

### 2.4 Lambdas: funciones que se pasan como datos

```kotlin
val ordersOfTable4 = orders.filter { it.table == 4 }   // `it` = cada pedido
val total = lines.sumOf { it.amount(menu) }
```

En Compose casi todo es una lambda: el contenido de una pantalla, lo que pasa al tocar un botón (`onClick = { vm.sendOrder() }`), etc.

## 3. Arquitectura en capas

Igual que la TV: cada capa solo conoce a la de abajo. La UI **nunca** toca el WebSocket; solo lee un `StateFlow` y llama funciones del `ViewModel`.

```mermaid
flowchart TB
    UI["ui/screens + ui/components<br/>Compose: dibuja el estado"] --> VM["ui/AppViewModel<br/>navegación, carrito, cuenta, mensajes"]
    VM --> REPO["data/repository/FloorRepository<br/>estado del salón, avisos, bandeja de salida"]
    REPO --> DOM["domain/<br/>reduce, Cart, dinero, textos: funciones puras"]
    REPO --> WS["data/ws/GastroSocket<br/>conexión, register, ack/error"]
    REPO --> OUT["data/repository/OrderOutbox<br/>pedidos sin ack"]
    WS --> PROTO["data/protocol/<br/>Messages + Models = PROTOCOL.md"]
    OUT --> SET["data/settings/SettingsRepository<br/>DataStore"]
    VM --> SET
```

| Carpeta | Qué hay | ¿Usa Android? |
|---|---|---|
| `data/protocol/` | Los mensajes y modelos de `PROTOCOL.md` como `@Serializable` | No |
| `data/ws/` | `GastroSocket`: conecta, registra, reconecta, empareja `ack` | No (solo OkHttp) |
| `data/repository/` | `FloorRepository` y `OrderOutbox` | No |
| `data/settings/` | `SettingsRepository` con DataStore | Sí |
| `domain/` | `reduce`, carrito, dinero, cuenta, textos, avisos | **No: Kotlin puro** |
| `ui/theme/` | Los tokens de `DESIGN.md` | Sí (Compose) |
| `ui/components/` | Ticket, chips, botones, estado vacío… | Sí |
| `ui/screens/` | Las 6 pantallas | Sí |

**¿Por qué así?** Lo importante (reglas del salón, carrito, dinero) vive en `domain/`, que **no sabe que existe Android**. Por eso se prueba en milisegundos en la compu, sin emulador.

El objeto que arma todo es `AppContainer` (`GastroFlowApp.kt`): crea **una sola vez** el cliente HTTP, el socket, el repositorio y los ajustes. Es inyección de dependencias "a mano": para seis clases, una librería como Hilt agregaría más de lo que ahorra.

## 4. Navegación

Seis pantallas no necesitan una librería de navegación. La "pila" es una **lista** en el `ViewModel`:

```kotlin
sealed interface Route {
    data object Start : Route
    data object Tables : Route
    data class Table(val number: Int) : Route
    data class Menu(val table: Int) : Route
    data class Cart(val table: Int) : Route
    data class Bill(val table: Int) : Route
}

private val _stack = MutableStateFlow<List<Route>>(listOf(Route.Start))
fun open(route: Route) { _stack.update { it + route } }      // avanzar = agregar
fun back(): Boolean { /* quitar el último */ }               // regresar = quitar
```

```mermaid
flowchart TB
    ST["Inicio<br/>mesero y servidor"] -->|"Entrar"| TB["Salón<br/>8 mesas"]
    TB -->|"toca mesa"| TD["Mesa N<br/>comandas y avisos"]
    TD -->|"Tomar orden"| MN["Menú"]
    MN -->|"Ver pedido"| CT["Pedido<br/>carrito"]
    CT -->|"Enviar: vuelve a la mesa"| TD
    TD -->|"Pedir cuenta"| BL["Cuenta"]
    BL -->|"Volver al salón"| TB
    TB -->|"Cambiar mesero"| ST
```

- **Primera vez:** arranca en *Inicio*. Al entrar se guardan mesero y servidor; **la siguiente vez arranca directo en el salón**.
- **Botón atrás de Android:** `BackHandler { if (!vm.back()) onExit() }`. Si la pila tiene una sola pantalla, cierra la app.
- **Transición:** cada pantalla tiene una "profundidad" (`Route.depth`). Si la nueva es más profunda entra desde la derecha; si es menos, desde la izquierda. 400 ms con la curva de `DESIGN.md`, sin rebotes.

## 5. Corrutinas y `StateFlow`

### 5.1 Corrutinas: esperar sin congelar la pantalla

Mandar un pedido tarda (red). Si el hilo principal esperara, la app se congelaría. Una **corrutina** es una función que puede **pausarse** (`suspend`) mientras espera, dejando libre el hilo:

```kotlin
fun sendOrder() {
    viewModelScope.launch {                      // empieza una corrutina
        val result = floorRepo.sendOrder(cart)   // se pausa aquí hasta el ack (máx. 5 s)
        when (result) { ... }                    // sigue cuando llega la respuesta
    }
}
```

`viewModelScope` cancela sola las corrutinas cuando la pantalla se destruye: no hay fugas.

### 5.2 `StateFlow`: un valor que avisa cuando cambia

```kotlin
private val _floor = MutableStateFlow(FloorState())   // privado: solo el repo lo cambia
val floor: StateFlow<FloorState> = _floor.asStateFlow() // público: solo lectura
```

La pantalla lo "observa":

```kotlin
val floor by vm.floor.collectAsStateWithLifecycle()
TablesScreen(floor = floor, ...)   // se vuelve a dibujar cuando floor cambia
```

Así fluye **un evento del servidor hasta la pantalla**:

```mermaid
sequenceDiagram
    participant S as Servidor
    participant WS as GastroSocket
    participant R as FloorRepository
    participant D as reduce (domain)
    participant UI as Compose
    S->>WS: table:status mesa 4 awaiting_bill
    WS->>WS: ProtocolCodec.decode
    WS->>R: ServerMessage.TableStatusChanged
    R->>D: reduce(estado, TableChanged)
    D-->>R: estado nuevo
    R->>R: _floor.value = estado nuevo
    R-->>UI: StateFlow emite
    UI->>UI: el anillo de la mesa 4 pasa a maíz (250 ms)
```

Para los avisos de una sola vez (snackbar) se usa `SharedFlow`: no guarda "el último valor", solo entrega cada aviso cuando ocurre.

## 6. WebSocket y el reintento idempotente

### 6.1 `GastroSocket`: igual que en la TV

- Al abrir, manda `register` con `role: "phone"`, su `deviceId` y su `waiterId`.
- Está **conectado** solo cuando llega el `sync` con su `requestId`: así sabemos que el registro funcionó.
- Si se cae, reintenta a 1, 2, 4, 8 y 15 s (y luego cada 15 s).
- Cada petición lleva un `requestId` (`ph-1`, `ph-2`…). Una tabla `pending` guarda quién espera qué respuesta; cuando llega `ack` o `error` con ese id, se despierta a quien esperaba. Si en 5 s no llega nada: `TIMEOUT`.

La única diferencia con la TV es que el teléfono manda **cuatro** tipos de petición, así que hay una función genérica:

```kotlin
suspend fun request(encode: (requestId: String) -> String): Reply
// uso:
socket.request { id -> ProtocolCodec.encodeBillCreate(id, BillCreateData(4, 10, 2)) }
```

### 6.2 El problema: ¿llegó o no llegó?

El mesero toca **Enviar**. El mensaje sale… y el wifi se cae. ¿El servidor lo recibió? **No hay forma de saberlo**: pudo perderse el pedido, o solo la respuesta. Si reenviamos "por si acaso", la cocina podría preparar **dos** órdenes de tacos.

La solución del protocolo: el teléfono inventa un **`clientOrderId`** único por pedido. El servidor recuerda los que ya vio: si llega uno repetido, **no crea otro**, solo vuelve a contestar con el que ya existe. Reenviar se vuelve **seguro** ("idempotente": hacerlo dos veces = hacerlo una).

### 6.3 La bandeja de salida (`OrderOutbox`)

1. Se genera el id: `deviceId-fecha-contador` (`phone-3f2a-1733700000000-12`). El contador se guarda en disco: nunca se repite, ni tras reiniciar.
2. El pedido entra a la bandeja **antes** de enviarse, y la bandeja se guarda en DataStore.
3. Se envía.
4. Llega `ack` → se pone el pedido en pantalla y **sale** de la bandeja.
5. Llega un error real (ej. `OUT_OF_STOCK`) → sale de la bandeja (reintentar fallaría igual) y se explica al mesero.
6. Sin respuesta (`TIMEOUT` o sin conexión) → **se queda**. En pantalla aparece como "Por enviar".
7. Al reconectar, justo después del `sync`, se reenvía **con el mismo id**.

```mermaid
sequenceDiagram
    participant M as Mesero
    participant P as Phone
    participant B as Bandeja (disco)
    participant S as Servidor
    M->>P: Enviar a cocina
    P->>B: guarda pedido id phone-1-...-12
    P->>S: order:new id phone-1-...-12
    Note over S: crea o-0007
    S--xP: ack (se pierde: cae el wifi)
    P->>P: TIMEOUT: sigue en la bandeja
    P-->>M: Sin señal. Lo envío en cuanto vuelva.
    Note over P,S: ... vuelve el wifi ...
    P->>S: register
    S->>P: sync
    P->>S: order:new id phone-1-...-12 (EL MISMO)
    Note over S: ya existe: no duplica
    S->>P: ack con o-0007
    P->>B: lo quita de la bandeja
    P-->>M: Volvió la señal: pedido de la mesa 4 enviado
```

### 6.4 Un error que encontraron las pruebas

La primera versión reenviaba la bandeja apenas el estado pasaba a "conectado". La prueba `OutboxRetryTest` falló de vez en cuando: el `ack` ponía el pedido en pantalla y, **un instante después**, se aplicaba el `sync` de la reconexión, que era **más viejo** que el pedido y lo borraba.

La corrección: el reintento se lanza **después de aplicar el `sync`**, en el mismo lugar donde se procesa:

```kotlin
is ServerMessage.Sync -> {
    applyEvent(FloorEvent.Synced(message.data))
    scope.launch { flushOutbox() }   // ahora sí: el salón ya está al día
}
```

Moraleja: en código asíncrono, **el orden** de los eventos es parte del diseño. Por eso las pruebas se corrieron tres veces seguidas.

## 7. `reduce`: el salón como función pura

Todo lo que el teléfono sabe del salón está en un solo objeto:

```kotlin
data class FloorState(
    val orders: Map<String, Order>,   // por id
    val tables: Map<Int, Table>,      // por número
    val menu: List<Dish>,
    val depleted: Set<String>,        // platillos que NO hay
    val bills: Map<Int, Bill>,        // última cuenta de cada mesa
    val synced: Boolean,
)
```

Y un solo lugar lo cambia: `reduce(estado, evento) → estado nuevo`. No lee la red ni el reloj ni la pantalla: **mismo estado + mismo evento = mismo resultado**. Por eso tiene 14 pruebas que corren en milisegundos.

| Evento | Viene de | Regla |
|---|---|---|
| `Synced` | `sync` | Reemplaza mesas y menú. Los pedidos que ya conocía (entregados, de otros meseros) se quedan **si su mesa sigue ocupada**. |
| `OrderUpdated` | `order:status` y el `ack` de `order:new` | "Upsert": inserta o actualiza. Un pedido **nunca retrocede** de estado y uno terminado ya no cambia. |
| `TableChanged` | `table:status` | Reemplaza la mesa. Si queda **libre**, se olvidan sus pedidos y su cuenta abierta: los siguientes clientes empiezan de cero. |
| `InventoryDepleted` | `inventory:depleted` | **Reemplaza** la lista (no suma). Lista vacía = todo disponible. |
| `BillUpdated` | `ack` de `bill:create` / `bill:paid` | Guarda la cuenta de esa mesa. |

### 7.1 Ejemplo: un pedido que no retrocede

```kotlin
var s = FloorState()
s = reduce(s, OrderUpdated(order("o-1", READY)))
s = reduce(s, OrderUpdated(order("o-1", PREPARING)))  // llegó tarde, desordenado
s.orders["o-1"]?.status   // READY: se ignoró el evento viejo
```

Los mensajes por WebSocket casi siempre llegan en orden, pero "casi siempre" no basta en un restaurante.

### 7.2 Ejemplo: la lista completa del inventario

```kotlin
s = reduce(s, InventoryDepleted(listOf("tacos_pastor")))   // se acabó el pastor
s = reduce(s, InventoryDepleted(listOf("agua_horchata")))  // ahora solo la horchata
s.isAvailable(tacos)   // true: volvió (se canceló un pedido o se repuso)
```

Si se **sumaran** las listas, los tacos se quedarían "agotados" para siempre. Por eso `PROTOCOL.md` dice: lista **completa**, se **reemplaza**.

### 7.3 Los avisos también son puros

```kotlin
fun orderNotice(before: FloorState, after: FloorState, order: Order, waiterId: String): Notice?
```

Compara el estado **antes** y **después** del `reduce`: si un pedido **mío** pasó a `ready`, avisa "Mesa 4: listo para servir". Si el mismo evento llega dos veces, el segundo no cambia nada… y no avisa dos veces.

## 8. Carrito y cuenta (y por qué en centavos)

### 8.1 Por qué centavos

```kotlin
0.1 + 0.2          // 0.30000000000000004   (Double)
10L + 20L          // 30                    (centavos, Long)
```

Los `Double` guardan los números en binario y **no pueden** representar exactamente 0.1. Para dinero eso es inaceptable. El protocolo manda todo en **centavos enteros** (`$85.50` → `8550`) y el teléfono solo convierte **al dibujar**:

```kotlin
fun formatPesos(cents: Long): String {
    val pesos = (cents / 100)    // división entera: 12345 / 100 = 123
    val centavos = cents % 100   // residuo: 45
    // "$" + "123" con comas cada 3 dígitos + "." + "45"
}
formatPesos(123456)   // "$1,234.56"
```

No hay un solo `Double` en el código de dinero.

### 8.2 El carrito

```kotlin
data class Cart(val table: Int, val lines: List<CartLine>, val priority: Priority)

fun Cart.add(dishId: String): Cart              // si ya está, suma 1
fun Cart.setQuantity(dishId: String, n: Int): Cart  // 0 lo quita, máximo 20 (como el servidor)
fun Cart.setNotes(dishId: String, notes: String): Cart
fun Cart.total(menu: Map<String, Dish>): Long   // suma precio × cantidad, en centavos
fun Cart.toNewOrder(clientOrderId: String): NewOrderData  // lo que viaja en order:new
```

Cada función regresa un **carrito nuevo**: el `ViewModel` solo hace `_cart.update { it.add(id) }` y la pantalla se redibuja.

### 8.3 Cuando no alcanza: `OUT_OF_STOCK`

El servidor contesta `"Not enough: pastor"`. Eso no se le enseña al mesero. `outOfStockText` busca qué platillo del carrito usa ese ingrediente y arma la frase con la voz de `DESIGN.md` (qué pasó + qué hacer):

> No alcanza el pastor para 2 órdenes de tacos al pastor. Prueba con menos.

> Se acabó la horchata: no alcanza para agua de horchata. Quítalo o cambia de platillo.

El aviso aparece **dentro** del carrito, en una tarjeta con borde `chile`, no en un snackbar que desaparece.

### 8.4 La cuenta

| Fórmula (la misma del servidor) | Ejemplo de `PROTOCOL.md` |
|---|---|
| `tip = subtotal × % / 100`, redondeado al centavo | 28 500 × 10 / 100 = **2 850** |
| `total = subtotal + tip` | **31 350** ($313.50) |
| `perPerson = total / personas`, **hacia arriba** | 31 350 / 2 = **15 675** ($156.75) |

¿Por qué hacia arriba? Si dividen $100.00 entre 3 y cada quien paga $33.33, faltan $0.01. Con $33.34 sobra un centavo, pero **nunca falta**.

En la pantalla, cada vez que cambias la propina o el número de personas se manda `bill:create` otra vez. El servidor **recalcula la misma cuenta** (mismo id), así que tocar "+" cinco veces no crea cinco cuentas. Además hay una pausa de 300 ms: si tocas "+ + +" rápido, solo sale el último.

Si al cobrar el servidor contesta `INVALID_TRANSITION`, la cuenta quedó **desactualizada** (llegó un pedido después). La app la recalcula sola y avisa: "Cambió algo en la mesa. Actualicé la cuenta: revísala y cobra otra vez."

## 9. Diseño: cómo se aplica `DESIGN.md`

### 9.1 Los tokens, con los mismos nombres

`ui/theme/` tiene un archivo por cada parte de la sección 11 de `DESIGN.md`:

| Archivo | Qué tiene |
|---|---|
| `Color.kt` | `Palette.noche`, `Palette.achiote`, `Palette.maiz`… los 15 colores, nada más |
| `Type.kt` | Fraunces (títulos, números de mesa, totales), Manrope (todo lo demás), DM Mono (ids, precios). Escala `displayL` 40 · `displayM` 28 · `title` 20 · `body` 16 · `label` 13 · `mono` 14 |
| `Shape.kt` | tarjetas 20 · chips y botones 12 · diálogos 28 · píldoras |
| `Spacing.kt` | 4, 8, 12, 16, 24, 32, 48 |
| `Motion.kt` | 150 / 250 / 400 ms y la curva `cubic-bezier(0.2, 0, 0, 1)` |

**Regla de la casa:** fuera de `ui/theme/` no hay ni un `Color(0x…)`, ni un `.sp`, ni un `RoundedCornerShape`. Se revisó con `grep` antes de terminar.

Paleta en uso:

<table>
<tr>
<td style="background:#F3EADF;color:#1E1915;padding:8px">masa<br/>fondo claro</td>
<td style="background:#FBF6EF;color:#1E1915;padding:8px">papel<br/>tarjetas</td>
<td style="background:#1E1915;color:#FBF6EF;padding:8px">tinta<br/>texto</td>
<td style="background:#14110F;color:#F3EADF;padding:8px">noche<br/>fondo oscuro</td>
<td style="background:#D9623B;color:#14110F;padding:8px">achiote<br/>marca · preparación</td>
<td style="background:#E8B04A;color:#14110F;padding:8px">maíz<br/>pendiente</td>
<td style="background:#7FA88A;color:#14110F;padding:8px">agave<br/>listo · libre</td>
<td style="background:#D64545;color:#14110F;padding:8px">chile<br/>error</td>
<td style="background:#4F7CAC;color:#14110F;padding:8px">azul talavera<br/>reloj</td>
</tr>
</table>

### 9.2 `GastroFlowTheme` sobrescribe TODO

```kotlin
@Composable
fun GastroFlowTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(LocalGastroColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toColorScheme(),   // los ~30 colores de Material
            typography = GastroTypography,          // los 15 estilos de texto
            shapes = GastroMaterialShapes,
        ) { content() }
    }
}
```

Material 3 tiene unos 30 "roles" de color (`primary`, `surfaceVariant`, `outline`…). **Todos** reciben un token nuestro. Si algún componente de Material que no estilizamos se cuela, sale con nuestros colores, nunca con el morado `#6200EE` ni con Roboto.

- **Tema claro** (por defecto, el salón tiene luz): fondo `masa`, tarjetas `papel`, texto `tinta`.
- **Tema oscuro** (botón de luna): los tokens de la TV, `noche`, `carbon`, `carbon2`, `masa`.
- Los íconos de la barra de estado siguen el tema **de la app**, no el del sistema.

### 9.3 Una decisión de contraste

`DESIGN.md` pide contraste WCAG AA (4.5:1). Medido:

| Combinación | Contraste | ¿Pasa? |
|---|---|---|
| `achiote` sobre `papel` | 3.4 : 1 | No |
| `papel` sobre `achiote` | 3.4 : 1 | No |
| **`noche` sobre `achiote`** | **5.2 : 1** | **Sí** |
| `tintaMuted` sobre `papel` | 5.5 : 1 | Sí |

Por eso: el botón principal es `achiote` con texto `noche`, y los acentos **nunca son texto** sobre fondo claro: van en barras, anillos, puntos, bordes e íconos, y el texto de al lado va en `tinta`.

### 9.4 Los componentes reutilizables

| Componente | Qué es | Regla de `DESIGN.md` |
|---|---|---|
| `TicketCard` | Tarjeta con borde superior **perforado** (semicírculos recortados con `Path.combine`), barra lateral de 4 px del color del estado | §5, el motivo de la comanda |
| `DottedDivider` | Línea punteada (`dashPathEffect` con puntas redondas) | §5 |
| `OrderTicket` | Pedido: id y hora en DM Mono, `MESA 4 · MESERO 1` en mayúsculas, notas en itálica | §5 |
| `StatusChip` | Color + **ícono** + **texto**; cancelado va tachado y en `chile` al 60 % | §2, nunca solo color |
| `PriorityChip` | `ALTA` en `maiz` con texto `noche` | §5 |
| `AllergenChip` | Ícono + nombre ("Lácteos", "Huevo") | §9 Teléfono |
| `ConnectionIndicator` | Punto agave / maíz / chile + palabra; "respira" en 2 s mientras conecta | §9 |
| `PrimaryButton` | Una acción principal por pantalla | contraste §9.3 |
| `EmptyState` | Ícono en anillo + título Fraunces + qué hacer | §10 |
| `DishPhoto` | Foto 4:3 o la **inicial** en Fraunces, `achiote` al 40 % | §6, nunca ícono roto |
| `Modifier.grain()` | Ruido aleatorio en mosaico de 128 px, 3 % de opacidad | §4, textura |

### 9.5 Movimiento

| Qué | Duración | Detalle |
|---|---|---|
| Presionar un botón | 150 ms | escala 0.98, sin rebote |
| Chip de estado, anillo de mesa, platillo agotado | 250 ms | cambio de color / opacidad |
| Cambio de pantalla | 400 ms | se desliza ¼ de pantalla + aparece |
| Pedido nuevo | 400 ms | entra desde arriba y su borde brilla `achiote` **una vez** |
| Cobro confirmado | 400 + 250 ms | el anillo `agave` se cierra y la palomita se dibuja |

Ninguna animación usa `spring` con rebote: todas usan `Motion.Emphasized`.

### 9.6 Revisión contra "Lo que NO hacemos"

| Regla | Cómo se cumple |
|---|---|
| Nada de morado ni Roboto | Todos los roles de Material sobrescritos; las 3 fuentes vienen en `res/font/` |
| Nada de sombras grises | Capas con bordes de 1 dp; la única sombra es la del diálogo "Otra cosa" (`#000` al 30 %) |
| No todo centrado ni igual | Títulos a la izquierda en Fraunces, una sola acción principal por pantalla |
| Sin degradados fuertes | No hay ninguno |
| Sin clichés mexicanos | Lo mexicano está en los colores y los nombres de los tokens |
| Sin emojis como íconos | 39 Material Symbols Rounded, peso 300 |
| Ninguna lista vacía sin estado | Salón, mesa, menú, pedido y cuenta tienen su mensaje |

Correcciones que salieron de esta revisión: estilos de texto sueltos movidos a tokens (`note`, `hint`, `monoTitle`…), animaciones que usaban el resorte por defecto, el plural de "3 libres", la campana de "listo" sin texto, el símbolo `≈` que DM Mono no tiene y los íconos de la barra de estado en tema oscuro.

## 10. Recorrido del código

### 10.1 `data/protocol/`

`Models.kt` copia la sección 5 de `PROTOCOL.md`. Los valores fijos son `enum` con `@SerialName`, para que el JSON diga `"awaiting_bill"` y Kotlin diga `TableStatus.AWAITING_BILL`:

```kotlin
@Serializable
enum class TableStatus {
    @SerialName("free") FREE,
    @SerialName("occupied") OCCUPIED,
    @SerialName("awaiting_bill") AWAITING_BILL,
}
```

`Messages.kt` tiene el sobre (`Envelope`), los datos de cada mensaje y `ProtocolCodec`: `decode` regresa un `ServerMessage` (una `sealed interface`) o `null` si el texto no sirve. Un mensaje para otro dispositivo (`order:late`) es `Ignored`, no un error.

### 10.2 `data/ws/GastroSocket.kt`

Un bucle `connectForever` abre el socket, espera a que se cierre, y espera 1-2-4-8-15 s antes de volver a intentar. Cada conexión es una `Session` con su listener de OkHttp. `request()` guarda un `CompletableDeferred` (una "promesa") en `pending` y la completa cuando llega su `ack`.

### 10.3 `data/repository/`

- `OrderOutbox.kt`: una lista con `Mutex` (para que dos corrutinas no la editen a la vez) que se guarda en un `OutboxStore`. En la app el store es DataStore; en las pruebas, una lista en memoria.
- `FloorRepository.kt`: recibe los mensajes, aplica `reduce`, calcula avisos y expone `sendOrder`, `requestForTable`, `createBill`, `payBill`.

### 10.4 `domain/`

| Archivo | Qué tiene |
|---|---|
| `Floor.kt` | `FloorState`, `FloorEvent`, `reduce` y lecturas (`ordersFor`, `openBill`, `menuByCategory`) |
| `Cart.kt` | El carrito |
| `Money.kt` | `formatPesos` y `parsePesos` |
| `BillMath.kt` | Opciones de propina, límites del protocolo, `estimateBill` |
| `Voice.kt` | **Todos** los textos de la app, en la voz de `DESIGN.md` |
| `Notices.kt` | Cuándo avisar al mesero |

### 10.5 `ui/`

- `AppViewModel.kt`: la pila de pantallas, el carrito, el estado de la cuenta y los mensajes.
- `PhoneApp.kt`: aplica el tema, elige la pantalla con `AnimatedContent` y dibuja los avisos.
- `screens/`: una función `@Composable` por pantalla. Reciben **datos y lambdas**, nunca el `ViewModel`: así se pueden previsualizar y probar solas.

### 10.6 Las pruebas (62)

| Archivo | Qué prueba |
|---|---|
| `ProtocolCodecTest` | Cada ejemplo que recibe el phone (`sync`, `order:status`, `table:status`, `task:accepted`, `inventory:depleted`, los tres `ack`, `error`) y cada mensaje que manda |
| `FloorReducerTest` | `reduce` para cada evento, incluidos los casos raros |
| `CartTest` | Agregar, límites, notas, total en centavos |
| `MoneyTest` | Centavos → pesos, la cuenta del ejemplo del protocolo, redondeos |
| `VoiceTest` | Textos de `OUT_OF_STOCK` y avisos |
| `OutboxRetryTest` | Se cae la conexión antes del `ack` → reintento con **el mismo** `clientOrderId` |
| `GastroSocketTest` | Registro como phone, `ack`, `error`, `TIMEOUT`, espera entre reintentos |
| `ServerConfigTest` | Leer `ws://IP:puerto` |

## 11. Capturas de pantalla

> **Pendiente.** Las capturas se toman en la prueba manual (sección 12). Esta sección queda como lista de lo que hay que capturar; al tener los archivos se agregan aquí y se vuelve a generar el PDF.

Guárdalas en `docs/img/telefono/` con estos nombres (tema claro y oscuro de cada una):

| Pantalla | Archivo claro | Archivo oscuro | Qué debe verse |
|---|---|---|---|
| Inicio | `inicio.png` | `inicio-oscuro.png` | Logo en Fraunces, grano, los dos meseros |
| Salón sin conexión | `salon-vacio.png` | `salon-vacio-oscuro.png` | Estado vacío "Sin señal con la cocina" |
| Salón | `salon.png` | `salon-oscuro.png` | Anillos agave / achiote / maíz |
| Mesa libre | `mesa-vacia.png` | `mesa-vacia-oscuro.png` | Estado vacío "Mesa lista para recibir" |
| Mesa con pedidos | `mesa.png` | `mesa-oscuro.png` | Comandas con chip de estado en vivo |
| Menú | `menu.png` | `menu-oscuro.png` | Placeholder con inicial, alérgenos, "Se acabó" |
| Pedido | `pedido.png` | `pedido-oscuro.png` | Ticket con total, notas, prioridad |
| Error de inventario | `sin-inventario.png` | `sin-inventario-oscuro.png` | Tarjeta chile con "No alcanza…" |
| Cuenta | `cuenta.png` | `cuenta-oscuro.png` | Ticket impreso, propina, división |
| Cuenta pagada | `pagada.png` | `pagada-oscuro.png` | Anillo agave y total |

Comando para cada captura (con el emulador abierto en esa pantalla):

```bash
adb exec-out screencap -p > docs/img/telefono/salon.png
```

## 12. Cómo correrla

### 12.1 Pruebas unitarias (sin emulador)

```bash
cd apps/phone
./gradlew testDebugUnitTest
```

### 12.2 Prueba completa

1. **Servidor** (en otra terminal):

   ```bash
   cd server
   pnpm db:reset
   pnpm dev
   ```

   Debe decir `[ws] GastroFlow listening on ws://localhost:3000`.

2. **App:** en Android Studio abre `apps/phone`, elige un emulador de teléfono y presiona **Run**.
3. **Inicio:** elige *Mesero 1*, deja `ws://10.0.2.2:3000` y toca **Entrar al salón**. El indicador debe decir **En línea** (punto verde agave).
4. **Pedido:** toca la mesa 4 → **Tomar orden** → agrega 2 tacos y 1 horchata → **Ver pedido** → escribe "sin cebolla" → **Enviar a cocina**. La mesa 4 pasa a **Ocupada** (anillo achiote).
5. **Cocina (opcional):** abre `apps/tv` en un emulador de TV; el pedido aparece en *Pendiente*. Muévelo a *En preparación* y *Listo*: en el teléfono el chip cambia solo y aparece "Mesa 4: listo para servir".
6. **Inventario:** pide 20 órdenes de tacos varias veces hasta que el servidor diga que no alcanza; debe salir la tarjeta "No alcanza el pastor…". Al agotarse, el platillo aparece apagado con **Se acabó**.
7. **Sin wifi:** apaga la red del emulador, envía un pedido ("Por enviar"), vuelve a prender la red: debe llegar **una sola vez** (revisa el número de pedidos en la TV o en la cuenta).
8. **Cuenta:** en la mesa 4 toca **Pedir cuenta**, cambia la propina a 15 % y divide entre 2. Elige **Efectivo** → **Cobrar**. Debe verse la confirmación y la mesa 4 vuelve a **Libre**.
9. **Tema oscuro:** botón de luna en el salón; repite un recorrido rápido.

## 13. Errores comunes

| Síntoma | Causa | Qué hacer |
|---|---|---|
| Se queda en "Conectando…" en el emulador | Escribiste `localhost`: para el emulador, `localhost` es **el propio emulador** | Usa `ws://10.0.2.2:3000`; `10.0.2.2` es la compu vista desde el emulador |
| "Sin conexión" con teléfono real | El teléfono no conoce `10.0.2.2` | Usa la IP de la compu (`ipconfig`, "Dirección IPv4") y la misma red wifi |
| `CLEARTEXT communication not permitted` | Android bloquea `ws://` (sin cifrar) por defecto | El manifiesto ya trae `android:usesCleartextTraffic="true"`; no lo quites |
| Teléfono real no conecta aunque la IP es correcta | El **Firewall de Windows** bloquea el puerto 3000 | Permite Node.js en redes privadas, o abre el puerto 3000 de entrada |
| `Unable to delete directory ... build` | **OneDrive** sincroniza la carpeta del proyecto y bloquea archivos | Borra `apps/phone/app/build` y `apps/phone/.gradle`; mejor aún, pausa OneDrive mientras compilas |
| El pedido no aparece en la TV | La TV apunta a otro servidor | Revisa *Ajustes* de la TV |
| No puedo cambiar de mesero | Hay pedidos **por enviar** | Espera a que vuelva la señal; si cambias, saldrían a nombre del otro mesero |
| Las fotos no aparecen | Faltan los archivos | Ponlos en `app/src/main/assets/menu/` con el nombre exacto del campo `photo` |

### Lo que el protocolo no alcanzó a cubrir

| Falta | Efecto en la app | Propuesta |
|---|---|---|
| `OUT_OF_STOCK` no dice cuánto queda | La app dice "Prueba con menos" en vez de "Prueba con 1" | Agregar `data.available` por platillo al error |
| `sync` solo trae pedidos **activos** | Tras reconectar se pierden los pedidos ya entregados de la mesa | Incluir los pedidos de mesas ocupadas, aunque estén entregados |
| El `ack` de `order:new` solo le llega a ese teléfono | Otro teléfono del mismo mesero no ve el pedido hasta reconectar | Mandar `order:new` también a los phones del mesero |
| `tipPercent` máximo 30 | La propina personalizada no puede pasar de 30 % | Está bien como regla; se documentó en la pantalla |
| No hay fotos en el servidor | Cada app debe traer las fotos | Servir `/menu/<photo>` por HTTP |
