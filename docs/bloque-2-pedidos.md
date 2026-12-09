# Bloque 2 — Pedidos, inventario y cocina

Guía para entender cómo el servidor recibe pedidos, cuida el inventario, ordena la cocina y avisa atrasos.

---

## 1. Panorama del bloque

En el paso 2 el servidor aprendió a **conocer a sus clientes** (`register`) y a **repartir mensajes**. Este bloque le enseña lo que hace un restaurante de verdad:

1. Recibir pedidos del **phone** (`order:new`) y validarlos.
2. **Descontar inventario** sin que dos pedidos se roben el mismo ingrediente.
3. **Guardar todo en SQLite**, para que un reinicio no borre la cocina.
4. Mantener la **cola de preparación** ordenada (urgentes primero).
5. Avisar a la TV cuando un pedido **se atrasa** (`order:late`).
6. Mover el pedido por sus **estados** (`order:status`, `delivery:confirmed`) y avisar a quien corresponde.

Cada tarea vive en **su propio archivo**, y cada archivo hace una sola cosa. Así se entiende, se prueba y se cambia sin romper el resto.

```mermaid
flowchart TB
    CL["Phone / TV / Watch"] -->|"mensaje JSON"| SRV["ws/server.ts<br/>parse + registro + ROUTER"]
    SRV -->|"registerHandler"| HND["orders/handlers.ts<br/>quién puede mandar qué"]
    SRV -->|"billing/ de tu compañera"| BIL["billing/*<br/>sus propios handlers"]
    HND --> VAL["validation.ts<br/>valida con unknown"]
    HND --> SVC["service.ts<br/>reglas del negocio"]
    SVC --> INV["inventory.ts<br/>sumas y disponibilidad"]
    SVC --> QUE["queue.ts<br/>orden de la cocina"]
    SVC --> REP["repository.ts<br/>TODO el SQL"]
    REP --> DB[("SQLite<br/>data/gastroflow.db")]
    TMR["timers.ts<br/>un solo setInterval"] -->|"pedidos preparing"| SVC
    TMR -->|"order:late"| SRV
    SVC -->|"inventory:depleted"| SRV
```

**Quién llama a quién (regla de oro):** las flechas solo bajan. `handlers` conoce al `service`; el `service` conoce al `repository`; **nadie más que `repository.ts` toca SQL**. El `service` no manda mensajes por WebSocket: avisa mediante funciones que le pasa `orders/index.ts`.

| Archivo | Responsabilidad |
|---|---|
| `ws/server.ts` | Conexiones, registro, **router**, `send`/`broadcast`/`sendToWaiter` |
| `orders/handlers.ts` | Un handler por evento: permisos, validar, responder, avisar |
| `orders/validation.ts` | Revisar que los datos de entrada tengan la forma correcta |
| `orders/service.ts` | Crear pedido, cambiar estado, cancelar, entregar |
| `orders/inventory.ts` | Funciones **puras**: sumar ingredientes, disponibilidad |
| `orders/queue.ts` | Orden de la cola de cocina |
| `orders/timers.ts` | Detector de pedidos atrasados |
| `orders/repository.ts` | SQLite: tablas y consultas |
| `orders/index.ts` | Arma todo (`setupOrders`) |

---

## 2. El router de handlers

### El problema

En el paso 2, `server.ts` decidía qué hacer con cada mensaje con un `if`. Cada evento nuevo (de ti **o de tu compañera**) obligaba a **editar `server.ts`**. Dos personas editando el mismo archivo = conflictos de Git y errores.

### La solución

Un **router**: una tabla `tipo de mensaje → función`. Cada módulo registra sus propias funciones.

```ts
// ws/server.ts
export interface HandlerContext {
  ws: WebSocket;   // el socket que mandó el mensaje
  client: Client;  // QUIÉN es (ya registrado): role, deviceId, waiterId
  msg: Message;    // el mensaje, ya parseado
}

const handlers = new Map<string, Handler>();

export function registerHandler(type: string, handler: Handler): void {
  handlers.set(type, handler);
}
```

Y en `orders/handlers.ts`:

```ts
registerHandler("order:new", ({ ws, client, msg }) => {
  if (client.role !== "phone") { /* FORBIDDEN */ return; }
  ...
});
```

Tu compañera hará exactamente lo mismo en `billing/`:

```ts
registerHandler("bill:create", ({ ws, client, msg }) => { ... });
```

```mermaid
flowchart TD
    M["Llega un mensaje"] --> P{"¿JSON válido?"}
    P -- No --> E1["INVALID_MESSAGE"]
    P -- Sí --> R{"¿es register?"}
    R -- Sí --> REG["registro + sync"]
    R -- No --> C{"¿socket registrado?"}
    C -- No --> E2["NOT_REGISTERED"]
    C -- Sí --> H{"¿hay handler<br/>para ese type?"}
    H -- No --> E3["INVALID_MESSAGE<br/>tipo desconocido"]
    H -- Sí --> RUN["ejecuta el handler"]
```

**Detalles de diseño que conviene entender:**

- El handler recibe `client` **ya registrado**: no tiene que revisar `NOT_REGISTERED`. El router lo garantiza.
- Si el handler **lanza una excepción** (un bug), el router la atrapa con `try/catch`, la imprime y responde un error. **Un bug en un handler no tumba el servidor** ni a los demás dispositivos.
- Registrar el mismo `type` dos veces **reemplaza** el handler anterior. Eso permite reiniciar el módulo en los tests.
- El `sync` también es extensible: `addSyncContributor("orders", ...)`. Cada módulo aporta la parte que le toca (`orders`, `menu`); billing podrá aportar `tables` sin tocar `server.ts`. Se identifica con un **nombre** para que registrarlo dos veces no lo duplique.

---

## 3. SQLite

### ¿Por qué guardar en una base de datos?

Hasta el paso 2 todo vivía en variables. **Si el servidor se reiniciaba, la cocina se quedaba sin pedidos y el inventario volvía al inicio.** Con SQLite los datos sobreviven.

### ¿Por qué SQLite?

- Es **un archivo** (`server/data/gastroflow.db`). Sin instalar ni configurar un servidor de base de datos.
- Viene con Node: `node:sqlite`. **Cero dependencias nuevas.**
- Para un restaurante con unas decenas de pedidos, es más que suficiente.

### ¿Por qué síncrono?

`node:sqlite` responde **al instante, sin `await`**. Parece un detalle, pero es **la clave de la concurrencia segura** (sección 6): mientras el servidor revisa el inventario y lo descuenta, ningún otro mensaje puede meterse en medio.

### Las tablas

```mermaid
erDiagram
    orders ||--|{ order_items : "tiene"
    inventory {
        text ingredient PK
        int quantity "CHECK mayor o igual a 0"
    }
    orders {
        int seq PK "consecutivo"
        text id UK "o-0001"
        text client_order_id UK "idempotencia"
        int table_number
        text waiter_id
        text priority
        text status
        int created_at
        int started_at "nullable"
        int ready_at "nullable"
        int delivered_at "nullable"
        int estimated_minutes
    }
    order_items {
        text order_id FK
        int position PK
        text dish_id
        text name
        int quantity
        text notes "nullable"
    }
```

- `inventory.quantity` tiene `CHECK (quantity >= 0)`: **aunque tuviéramos un bug**, la base se negaría a dejar un número negativo. Es un cinturón de seguridad.
- `orders.client_order_id` es `UNIQUE`: la base también protege contra pedidos duplicados.
- `order_items.name` guarda el nombre del platillo **en el momento del pedido**, igual que el `Order` del protocolo.
- El `MENU` **no está en la base**: sigue en `model.ts` (es de tu compañera).
- `seq` es el número del pedido: `o-0007` es `seq = 7`. Como sale de `MAX(seq) + 1` en la base, **sobrevive reinicios**.

### Arranque

1. Abre (o crea) la base y las tablas con `CREATE TABLE IF NOT EXISTS`.
2. Si `inventory` está vacío, lo **siembra** con los valores de `model.ts`.
3. Carga a memoria los pedidos **activos** (`pending`, `preparing`, `ready`). Los entregados y cancelados quedan solo en disco.

Para empezar limpio en la demostración: `pnpm db:reset`.

---

## 4. Vida de un `order:new`

Este es el recorrido completo, con todas las salidas de error:

```mermaid
sequenceDiagram
    participant P as Phone
    participant H as Servidor
    participant S as Service
    participant D as SQLite
    participant T as TVs
    P->>H: order:new con requestId
    alt no es JSON válido
        H-->>P: INVALID_MESSAGE
    else no se registró
        H-->>P: NOT_REGISTERED
    else el rol no es phone
        H-->>P: FORBIDDEN
    else datos inválidos
        H-->>P: INVALID_MESSAGE
    else datos válidos
        H->>S: createOrder con waiterId del cliente
        S->>D: BEGIN
        alt clientOrderId ya existe
            D-->>S: pedido existente
            S-->>P: ack con el MISMO pedido
            Note over S,T: sin descontar ni avisar a la TV
        else falta algún ingrediente
            S->>D: COMMIT sin cambios
            S-->>P: OUT_OF_STOCK con qué falta
        else alcanza
            S->>D: descuenta inventario
            S->>D: guarda pedido y items
            S->>D: COMMIT
            S-->>P: ack con data.order
            S->>T: order:new a todas las TVs
            Note over S,P: si cambió la lista de agotados, inventory:depleted a los phones
        end
    end
```

Decisiones importantes:

- **`waiterId` sale del cliente registrado**, nunca del mensaje. Si saliera del mensaje, un teléfono podría hacerse pasar por otro mesero.
- **`estimatedMinutes`** es el mayor `prepTimeMinutes` entre los platillos: la cocina cocina en paralelo, así que el pedido tarda lo que tarde su platillo más lento.
- **`INVALID_MESSAGE` para un `dishId` inexistente**, aunque `PROTOCOL.md` menciona `NOT_FOUND` para platillos: tú pediste tratarlo como dato mal formado.
- Validaciones: `clientOrderId` string no vacío; `table` entero > 0; `items` no vacío; `quantity` entero de 1 a 20; `notes` opcional de hasta 200 caracteres; `priority` `"normal"` (por defecto) o `"high"`.

---

## 5. Idempotencia con `clientOrderId`

### El problema

El teléfono manda un pedido. El servidor lo guarda y responde `ack`. **Pero el wifi se cae justo antes de que el `ack` llegue.** El teléfono no sabe si el pedido se guardó, así que lo **reenvía**. Sin protección, el cliente pagaría dos pedidos y se descontaría el inventario dos veces.

```mermaid
sequenceDiagram
    participant P as Phone
    participant S as Servidor
    participant T as TV
    P->>S: order:new, clientOrderId phone-1-170-3
    Note over S: guarda o-0007, descuenta inventario
    S->>T: order:new o-0007
    S--xP: ack (se pierde, wifi caído)
    Note over P: pasan los segundos... sin respuesta
    Note over P: el wifi vuelve
    P->>S: order:new, MISMO clientOrderId phone-1-170-3
    Note over S: ya existe: no descuenta ni avisa a la TV
    S-->>P: ack con el MISMO pedido o-0007
```

### La solución

El **teléfono** inventa un `clientOrderId` único (`deviceId-fecha-contador`) y **lo reutiliza si reenvía**. El servidor, antes de hacer nada, busca ese id:

```ts
const existing = repo.findOrderByClientOrderId(input.clientOrderId);
if (existing) return { ok: true, order: existing, duplicate: true };
```

Si existe → responde el mismo pedido y **no hace nada más**. Decir "dos veces el mismo mensaje = un solo efecto" se llama **idempotencia**.

Dos detalles:
- La búsqueda va **dentro de la transacción**, y busca **en la base** (no solo en memoria), porque un pedido ya entregado ya no está en memoria.
- La columna `client_order_id` es `UNIQUE`: la base lo garantiza aunque el código fallara.

---

## 6. Concurrencia en Node

Esta es la sección más importante del bloque. Léela con calma.

### El event loop: un solo hilo

Node ejecuta tu JavaScript en **un solo hilo**. Los mensajes que llegan por los sockets se **forman en una fila**. El event loop saca uno, ejecuta tu handler **hasta que termina**, y solo entonces saca el siguiente.

> Mientras un handler no haga `await`, **nada más se ejecuta**: ni otro mensaje ni otro pedido. Es como un baño con un solo cubículo: quien entra, termina, y luego pasa el siguiente.

### Por qué la transacción sin `await` es segura

`createOrder` hace tres cosas: **revisar** inventario, **descontar** y **guardar** el pedido. Como todo es síncrono (`node:sqlite`), el handler corre de principio a fin sin interrupciones:

```mermaid
sequenceDiagram
    participant A as Pedido A
    participant L as Event loop
    participant B as Pedido B
    participant D as Inventario
    Note over D: cheese 4
    A->>L: llega primero
    L->>D: revisa A: necesita 3, hay 4, OK
    L->>D: descuenta A, quedan 1
    L->>D: guarda A, COMMIT
    Note over L: termina A COMPLETO
    B->>L: ahora sí procesa B
    L->>D: revisa B: necesita 3, hay 1, falta
    L-->>B: OUT_OF_STOCK
    Note over D: cheese 1, nunca negativo
```

### Qué pasaría con un `await` en medio

Si en algún momento alguien escribiera algo como `await repo.getStockAsync()` entre revisar y descontar, el handler **se pausa** y el event loop aprovecha para atender al otro pedido:

```mermaid
sequenceDiagram
    participant A as Pedido A
    participant L as Event loop
    participant B as Pedido B
    participant D as Inventario
    Note over D: cheese 4
    A->>L: llega
    L->>D: revisa A: necesita 3, hay 4, OK
    Note over A,L: await: A se pausa esperando
    B->>L: B aprovecha el hueco
    L->>D: revisa B: necesita 3, hay 4, OK (¡todavía!)
    Note over B,L: await: B también se pausa
    A->>L: A continúa
    L->>D: descuenta A: cheese 1
    B->>L: B continúa
    L->>D: descuenta B: cheese -2 (¡NEGATIVO!)
    Note over D: dos pedidos se llevaron el mismo queso
```

A esto se le llama **condición de carrera** (*race condition*): el resultado depende de quién llega primero. La revisión de B se hizo con datos que **ya estaban viejos**.

### Las reglas que mantienen esto seguro

1. **Revisar, descontar y guardar** van juntos en `repo.transaction(() => { ... })`.
2. Dentro de esa función **no hay `await`**, ni `async`, ni callbacks que se ejecuten después.
3. `repo.transaction` lo vigila: si la función devuelve una `Promise`, **lanza un error** y hace `ROLLBACK`.
4. Además `BEGIN IMMEDIATE` + el `CHECK (quantity >= 0)` son una segunda y tercera red de seguridad.

```ts
const result = repo.transaction((): OrderResult => {
  const existing = repo.findOrderByClientOrderId(input.clientOrderId); // 1
  if (existing) return { ok: true, order: existing, duplicate: true };

  const required = requiredIngredients(input.items);                   // 2. suma
  const missing = findShortages(required, repo.getStock());            // 3. revisa
  if (missing.length > 0) return fail("OUT_OF_STOCK", ...);

  repo.addStock(negated);                                              // 4. descuenta
  repo.insertOrder(order);                                             // 5. guarda
  return { ok: true, order, duplicate: false };
});
```

> **Si algún día cambias a una base asíncrona** (por ejemplo PostgreSQL con `await`), esta garantía desaparece y tendrás que usar transacciones de la propia base o bloqueos. Por eso conviene entender el porqué y no solo copiar el código.

El smoke test lo comprueba: **3 phones mandan 10 pedidos al mismo tiempo con inventario para 4 y se aceptan exactamente 4**.

---

## 7. Disponibilidad del menú e `inventory:depleted`

### Cuándo está disponible un platillo

Un platillo está disponible si el inventario alcanza para **1 porción**:

```ts
export function isDishAvailable(dish: Dish, stock: Stock): boolean {
  return Object.entries(dish.ingredients).every(
    ([ingredient, perPortion]) => (stock[ingredient] ?? 0) >= perPortion,
  );
}
```

`every` devuelve `true` solo si **todos** los ingredientes alcanzan. `stock[ingredient] ?? 0` trata un ingrediente que no existe como 0.

### Suma de TODOS los items

Antes de revisar, se suman los ingredientes de todo el pedido. Si un pedido trae `2× quesadilla` y `1× enchiladas`, los dos usan `tortilla` y `cheese`: **hay que sumarlos**, no revisarlos por separado, o el pedido pasaría aunque no alcance en conjunto.

```ts
total[ingredient] = (total[ingredient] ?? 0) + perPortion * item.quantity;
```

### La lista COMPLETA

Cada vez que cambia el inventario (pedido nuevo, cancelación) se recalcula **la lista de platillos no disponibles**. Si **cambió**, se manda a todos los phones:

```json
{ "type": "inventory:depleted", "data": { "dishIds": ["pozole_rojo", "quesadilla"] } }
```

¿Por qué la lista **completa** y no solo los que se acaban de agotar?

| | Solo los nuevos | Lista completa |
|---|---|---|
| El phone se conecta tarde | Se pierde lo anterior | El `sync` ya trae `available` correcto |
| Se **repone** inventario | No hay forma de decir "ya hay" | Llega una lista más corta (o vacía) |
| Se **cancela** un pedido | Igual | Igual: lista actualizada |
| Se pierde un mensaje | El teléfono queda desactualizado para siempre | El siguiente mensaje lo corrige |
| En el teléfono | Hay que sumar y restar | **Reemplaza** su lista y listo |

```ts
const current = unavailableDishIds(repo.getStock());   // ordenada
if (current.join(",") === lastUnavailable.join(",")) return;   // no cambió: no molestar
lastUnavailable = current;
events.onDepletedChanged(current);
```

Se **ordena** la lista para poder compararla con la anterior. Si no cambió, no se manda nada.

El `menu` del `sync` también sale con `available` calculado con el inventario real: `menuWithAvailability(stock)`.

---

## 8. La cola de preparación

La cocina debe cocinar primero lo urgente y, entre iguales, **lo más antiguo**.

```ts
export function compareOrders(a: Order, b: Order): number {
  if (a.priority !== b.priority) return a.priority === "high" ? -1 : 1;
  if (a.createdAt !== b.createdAt) return a.createdAt - b.createdAt;
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}
```

`sort` usa esta función: si devuelve **negativo**, `a` va antes; **positivo**, `b` va antes.

1. Si las prioridades son distintas, `high` va primero.
2. Si son iguales, el que se creó antes (`createdAt` menor).
3. Si hasta ahí hay empate (dos pedidos en el mismo milisegundo), se desempata por `id`, que es consecutivo.

### Ejemplo paso a paso

| Llega | Prioridad | `createdAt` | Cola resultante |
|---|---|---|---|
| `o-0001` | normal | 1000 | `o-0001` |
| `o-0002` | normal | 1050 | `o-0001`, `o-0002` |
| `o-0003` | **high** | 1100 | `o-0003`, `o-0001`, `o-0002` |
| `o-0004` | normal | 1200 | `o-0003`, `o-0001`, `o-0002`, `o-0004` |
| `o-0005` | **high** | 1300 | `o-0003`, `o-0005`, `o-0001`, `o-0002`, `o-0004` |

Observa: `o-0003` llegó después que `o-0001`, pero es `high`, así que pasa adelante. Y `o-0005` (high) queda **después** de `o-0003` (high) porque es más nueva.

La cola solo incluye `pending` y `preparing`. Cuando un pedido pasa a `ready`, sale de la cola.

### Qué recibe cada rol en el `sync`

- **TV:** la cola (`pending`/`preparing` en orden) y después los pedidos `ready` (la TV tiene columna "Listo").
- **Phone y watch:** los pedidos activos de **su** mesero.

---

## 9. Temporizadores

### ¿Cuándo está atrasado un pedido?

Cuando está `preparing` y `ahora - startedAt > estimatedMinutes`. Cuando eso pasa, el servidor manda **una sola vez** `order:late` a las TVs.

### ¿Por qué UN `setInterval` y no un `setTimeout` por pedido?

| | Un `setTimeout` por pedido | Un solo `setInterval` |
|---|---|---|
| Cantidad de temporizadores | Uno por pedido (decenas) | **Uno** |
| Pedido cancelado o entregado | Hay que acordarse de cancelar su timer | No pasa nada: ya no está `preparing` |
| Reinicio del servidor | Los timers se pierden | Revisa `startedAt` y se recupera solo |
| Detenerlo (tests, cierre) | Una lista de timers que limpiar | **Una** función `stop()` |
| Dónde está la lógica | Repartida | En un lugar |

La desventaja es que el aviso puede tardar hasta 5 segundos; para minutos de cocina no importa.

```ts
const timer = setInterval(() => {
  for (const order of getPreparing()) {
    if (order.startedAt === null || notified.has(order.id)) continue;
    const elapsedMs = (now() - order.startedAt) * timeScale;
    const allowedMs = order.estimatedMinutes * 60_000;
    if (elapsedMs <= allowedMs) continue;

    notified.add(order.id);          // "ya se avisó": jamás se repite
    onLate(order.id, Math.max(1, Math.ceil((elapsedMs - allowedMs) / 60_000)));
  }
}, intervalMs);

return () => clearInterval(timer);   // stop()
```

`notified` es un `Set` con los pedidos ya avisados. Cuando un pedido deja de estar `preparing`, se borra del set para no crecer sin límite.

### `TIME_SCALE`: acelerar el tiempo para la demostración

En una demostración no puedes esperar 10 minutos reales. `TIME_SCALE` **multiplica el tiempo transcurrido**:

| `TIME_SCALE` | 1 minuto estimado dura | Pozole (10 min) se atrasa a los |
|---|---|---|
| `1` (normal) | 60 s | 10 min |
| `60` | 1 s | 10 s |
| `600` | 0.1 s | 1 s |

```bash
# PowerShell
$env:TIME_SCALE = "60"; pnpm dev
```

Si la variable no existe o no es un número positivo, se usa `1`.

El intervalo se detiene con `orders.stop()`, que `index.ts` llama al recibir `Ctrl+C`. Si no se detuviera, el programa nunca terminaría.

---

## 10. Máquina de estados

```mermaid
stateDiagram-v2
    [*] --> pending: Phone crea el pedido, order:new
    pending --> preparing: TV, order:status
    pending --> cancelled: TV, order:status, devuelve inventario
    preparing --> ready: TV, order:status, avisa al reloj
    ready --> delivered: Watch del mesero, delivery:confirmed
    delivered --> [*]
    cancelled --> [*]
```

La tabla de transiciones (`TRANSITIONS` en `model.ts`) y `canTransition` son la **única fuente de verdad**. También un `order:status` de la TV a `delivered` desde `ready` sería válido (el watch usa `delivery:confirmed`).

| Evento | Quién | Efecto |
|---|---|---|
| `order:new` | `phone` | Nace en `pending`; descuenta inventario; avisa a las TVs |
| `order:status` → `preparing` | `tv` | Pone `startedAt`; empieza a correr el reloj de atraso |
| `order:status` → `ready` | `tv` | Pone `readyAt`; **`order:ready` solo al watch del mesero dueño** |
| `order:status` → `cancelled` | `tv` | **Devuelve el inventario**; recalcula disponibilidad |
| `order:status` → `delivered` | `tv` | Pone `deliveredAt` |
| `delivery:confirmed` | `watch` **del dueño** | `ready` → `delivered`; pone `deliveredAt` |

**Permisos y errores:**

| Situación | Error |
|---|---|
| `order:status` desde `phone` o `watch` | `FORBIDDEN` |
| `delivery:confirmed` desde `phone` o `tv` | `FORBIDDEN` |
| `delivery:confirmed` de un mesero que no es el dueño | `FORBIDDEN` |
| Transición no permitida (`pending` → `delivered`) | `INVALID_TRANSITION` |
| Pedido que no existe | `NOT_FOUND` |
| `status` que no es uno de los cinco | `INVALID_MESSAGE` |

**Después de cada cambio:** el servidor manda `order:status` con el pedido actualizado a **todas** las TVs, phones y watches, y le responde `ack` (con el pedido) a quien lo pidió.

**Por qué se devuelve el inventario al cancelar:** al crear el pedido se descontó. Si el pedido no se cocina, esos ingredientes siguen en la cocina. Solo `pending` puede cancelarse; no se puede cancelar algo ya empezado.

---

## 11. Recorrido del código

### 11.1 `src/config.ts` y `src/util/guards.ts`

```ts
export const DB_PATH = path.resolve(import.meta.dirname, "..", "data", "gastroflow.db");

export function readTimeScale(raw = process.env.TIME_SCALE): number {
  const value = Number(raw);
  return raw !== undefined && Number.isFinite(value) && value > 0 ? value : 1;
}
```

- `import.meta.dirname` es la carpeta de **este archivo**. Así la base queda siempre en `server/data/`, sin importar desde dónde ejecutes el comando.
- `Number("abc")` es `NaN`; `Number.isFinite` lo rechaza. Cualquier cosa rara → `1`.

```ts
export function isObject(value: unknown): value is Record<string, unknown> { ... }
export function isIntInRange(value: unknown, min: number, max: number): value is number { ... }
```

Son **type guards**: el tipo de retorno `value is number` le dice a TypeScript "si devolví `true`, ahora sí es un `number`". Con eso podemos usar datos de la red (`unknown`) **sin `any` ni casts**.

### 11.2 `validation.ts`

```ts
export type Parsed<T> = { ok: true; value: T } | { ok: false; message: string };
```

Es una **unión discriminada**: si `ok` es `true`, TypeScript sabe que existe `value`; si es `false`, que existe `message`. Obliga a revisar `ok` antes de usar el valor.

```ts
const parsed = parseNewOrder(msg.data);
if (!parsed.ok) { sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId); return; }
// aquí parsed.value ya es un NewOrderInput bien tipado
```

### 11.3 `inventory.ts` (funciones puras)

No tiene base de datos ni sockets: recibe números y devuelve números. Por eso es fácil de probar y de entender. `findShortages` devuelve mensajes como `pork (need 3, have 2)`, que es lo que ve el teléfono en `OUT_OF_STOCK`.

### 11.4 `repository.ts`

```ts
function str(value: unknown, column: string): string {
  if (typeof value !== "string") throw new Error(`Column ${column} is not a string`);
  return value;
}
```

`node:sqlite` devuelve valores sueltos (`string | number | null | ...`). Estas funciones **comprueban el tipo en ejecución** al construir un `Order`, en lugar de forzarlo con `as`.

```ts
transaction<T>(fn: () => T): T {
  db.exec("BEGIN IMMEDIATE");
  try {
    const result = fn();
    if (result instanceof Promise) throw new Error("transaction callback must be synchronous");
    db.exec("COMMIT");
    return result;
  } catch (error) {
    db.exec("ROLLBACK");   // si algo falla, se deshace TODO lo de la transacción
    throw error;
  }
}
```

**Un detalle que sorprende** (lo descubrimos con el smoke test): para sumar o restar al inventario se usa `UPDATE inventory SET quantity = quantity + ?`. La versión con `INSERT ... ON CONFLICT DO UPDATE` **falla con deltas negativos**, porque SQLite revisa el `CHECK (quantity >= 0)` sobre la fila que intentas *insertar* (el `-3`) antes de resolver el conflicto.

### 11.5 `service.ts`

```ts
const active = new Map<string, Order>();
for (const order of repo.loadActiveOrders()) active.set(order.id, order);
```

`active` es la memoria rápida: pedidos `pending`/`preparing`/`ready`. La base es la verdad; la memoria evita consultarla en cada `sync`.

```ts
export interface OrderEvents {
  onDepletedChanged(dishIds: string[]): void;
}
```

El service **no importa nada de WebSocket**. Cuando el inventario cambia, llama a esta función y quien armó el service (`orders/index.ts`) decide qué hacer (`broadcast("phone", ...)`). Se llama **inversión de dependencias**: el service queda aislado y probable.

`OrderResult` es otra unión discriminada: éxito (`ok: true`, con el pedido y si fue duplicado) o `Failure` (con un `ErrorCode`). Así el handler solo traduce resultados a mensajes.

### 11.6 `timers.ts`

Recibe todo por parámetros (`getPreparing`, `onLate`, `timeScale`, `intervalMs`, `now`). No sabe de pedidos de verdad ni de sockets: eso permite probarlo con un reloj rápido sin esperar.

### 11.7 `handlers.ts`

Tres funciones `registerHandler` y una `publishStatus`, compartida por `order:status` y `delivery:confirmed`:

```ts
function publishStatus(order: Order): void {
  broadcastAll({ type: "order:status", data: { order } });
  if (order.status === "ready") {
    sendToWaiter(order.waiterId, { type: "order:ready", data: { orderId, table, summary } });
  }
}
```

`summary` se arma con ``items.map(i => `${i.quantity}× ${i.name}`).join(", ")``, por ejemplo `2× Tacos al pastor (orden de 4), 1× Agua de horchata (1 L)`.

### 11.8 `orders/index.ts` — `setupOrders`

Es el **único lugar donde todo se conecta**: abre la base, siembra, crea el service, registra handlers y `sync`, y arranca el temporizador. Devuelve `{ service, stop }`. `index.ts` principal queda así:

```ts
const orders = setupOrders();
const wss = startServer(3000);
process.on("SIGINT", () => { orders.stop(); wss.close(); process.exit(0); });
```

### 11.9 Cambios en `ws/server.ts` (tarea 0)

- `clients` **ya no se exporta**. Se ofrecen `getClientCount()` y `getClient(ws)`, de solo lectura. Así nadie puede modificar el mapa por accidente.
- Nuevos helpers: `sendAck`, `broadcastAll`.
- Tipo desconocido → `INVALID_MESSAGE` (antes se ignoraba en silencio).

---

## 12. Cómo probarlo

### 12.1 Smoke test automático

```bash
cd server
pnpm test:smoke
```

Usa una **base temporal** (en la carpeta temporal del sistema) y jamás toca `data/gastroflow.db`. Son 22 casos:

| # | Qué comprueba |
|---|---|
| 1–8 | Los del paso 2 (JSON inválido, registro, `broadcast`, `sendToWaiter`, cierre de socket) |
| 9 | Pedido válido: `ack` al phone y `order:new` a las 2 TVs |
| 10 | Mismo `clientOrderId` dos veces: un pedido, inventario baja una vez |
| 11 | `dishId` inexistente o `quantity: 0` → `INVALID_MESSAGE` |
| 12 | Sin inventario → `OUT_OF_STOCK` y el inventario queda igual |
| 13 | **Concurrencia:** 30 pedidos simultáneos, inventario para 4 → se aceptan exactamente 4 |
| 14 | Se agota el pozole → `inventory:depleted` con `pozole_rojo`; el `sync` ya lo marca no disponible |
| 15 | Un pedido `high` posterior queda antes que uno `normal` |
| 16 | `order:status` desde un phone → `FORBIDDEN` |
| 17 | `pending` → `delivered` → `INVALID_TRANSITION`; id inexistente → `NOT_FOUND` |
| 18 | `ready`: el watch del mesero dueño recibe `order:ready`; el de otro no |
| 19 | Cancelar devuelve el inventario |
| 20 | `delivery:confirmed`: watch correcto → `delivered`; otro mesero → `FORBIDDEN` |
| 21 | **Persistencia:** reiniciar con la misma base → mismo `sync` de TV, y el id nuevo continúa la numeración |
| 22 | Con `TIME_SCALE` alto, un `preparing` produce **un solo** `order:late` |

### 12.2 Demostración manual en Postman

**Preparación:**

```bash
cd server
pnpm db:reset          # base limpia
pnpm dev               # servidor en ws://localhost:3000
```

En Postman: **New → WebSocket**, URL `ws://localhost:3000`. Abre **4 pestañas** (TV, Phone 1, Phone 2, Watch), conecta cada una y manda su registro:

**TV**

```json
{ "type": "register", "requestId": "r1", "data": { "role": "tv", "deviceId": "tv-1" } }
```

**Phone 1** (mesero 1)

```json
{ "type": "register", "requestId": "r1", "data": { "role": "phone", "deviceId": "phone-1", "waiterId": "waiter-1" } }
```

**Phone 2** (mesero 2)

```json
{ "type": "register", "requestId": "r1", "data": { "role": "phone", "deviceId": "phone-2", "waiterId": "waiter-2" } }
```

**Watch** (mesero 1)

```json
{ "type": "register", "requestId": "r1", "data": { "role": "watch", "deviceId": "watch-1", "waiterId": "waiter-1" } }
```

**Paso 1 — Phone 1 crea un pedido.** Responde `ack` con `o-0001`; la TV recibe `order:new`.

```json
{
  "type": "order:new",
  "requestId": "r2",
  "data": {
    "clientOrderId": "phone-1-demo-1",
    "table": 4,
    "priority": "normal",
    "items": [
      { "dishId": "tacos_pastor", "quantity": 2, "notes": "sin cebolla" },
      { "dishId": "agua_horchata", "quantity": 1 }
    ]
  }
}
```

**Paso 2 — Reenvía EXACTAMENTE el mismo mensaje.** Responde `ack` con el **mismo** `o-0001`; la TV **no** recibe nada nuevo.

**Paso 3 — Phone 2 manda un pedido urgente.**

```json
{
  "type": "order:new",
  "requestId": "r3",
  "data": {
    "clientOrderId": "phone-2-demo-1",
    "table": 7,
    "priority": "high",
    "items": [ { "dishId": "quesadilla", "quantity": 1 } ]
  }
}
```

Si ahora conectas otra TV, su `sync` traerá `o-0002` **antes** que `o-0001`.

**Paso 4 — Sin inventario.** Phone 1 pide 3 pozoles (solo hay carne para 2):

```json
{
  "type": "order:new",
  "requestId": "r4",
  "data": {
    "clientOrderId": "phone-1-demo-2",
    "table": 4,
    "items": [ { "dishId": "pozole_rojo", "quantity": 3 } ]
  }
}
```

Respuesta: `error` `OUT_OF_STOCK` con `Not enough: pork (need 3, have 2)`.

**Paso 5 — Agotar el pozole.** Ahora pide 2:

```json
{
  "type": "order:new",
  "requestId": "r5",
  "data": {
    "clientOrderId": "phone-1-demo-3",
    "table": 4,
    "items": [ { "dishId": "pozole_rojo", "quantity": 2 } ]
  }
}
```

**Ambos phones** reciben `{ "type": "inventory:depleted", "data": { "dishIds": ["pozole_rojo"] } }`.

**Paso 6 — La TV mueve `o-0001`.** Primero a `preparing`:

```json
{ "type": "order:status", "requestId": "r2", "data": { "orderId": "o-0001", "status": "preparing" } }
```

Luego a `ready`. **Solo el Watch** (mesero 1) recibe `order:ready`; los phones y la TV reciben `order:status`:

```json
{ "type": "order:status", "requestId": "r3", "data": { "orderId": "o-0001", "status": "ready" } }
```

**Paso 7 — Pruebas de permisos.** Desde **Phone 1** manda el mismo `order:status`: respuesta `FORBIDDEN`. Desde la TV, intenta `{"orderId":"o-0002","status":"delivered"}`: `INVALID_TRANSITION`.

**Paso 8 — El Watch confirma la entrega.**

```json
{ "type": "delivery:confirmed", "requestId": "r2", "data": { "orderId": "o-0001" } }
```

Todos reciben `order:status` con `status: "delivered"`.

**Paso 9 — Cancelar devuelve inventario.** La TV cancela el pedido del pozole (`o-0003`, aún `pending`):

```json
{ "type": "order:status", "requestId": "r4", "data": { "orderId": "o-0003", "status": "cancelled" } }
```

Los phones reciben `inventory:depleted` con `"dishIds": []`: todo disponible otra vez.

**Paso 10 — Ver un atraso.** Detén el servidor, y arráncalo acelerado:

```powershell
$env:TIME_SCALE = "60"; pnpm dev
```

Crea un pedido de pozole (10 min estimados = 10 s) y pásalo a `preparing`. A los ~10–15 segundos la TV recibe **una vez**:

```json
{ "type": "order:late", "data": { "orderId": "o-0004", "minutesLate": 1 } }
```

**Paso 11 — Persistencia.** Detén el servidor (`Ctrl+C`) y arráncalo sin `db:reset`. Conecta una TV nueva: su `sync` trae los pedidos que seguían activos, en el orden de la cola.

---

## 13. Errores comunes

| Síntoma | Causa probable | Solución |
|---|---|---|
| `FORBIDDEN` al mandar `order:status` | Mandaste el mensaje desde la pestaña del phone | Solo el rol `tv` puede. Registra la pestaña como TV |
| `FORBIDDEN` en `delivery:confirmed` | El watch es de otro mesero, o la pestaña es un phone/TV | El `waiterId` del watch debe ser el del pedido (`waiter-1`) |
| `INVALID_MESSAGE` con un JSON "correcto" | `quantity` fuera de 1–20, `dishId` mal escrito, o `table` no entero | Mira el campo `message` del error: dice cuál falló |
| `INVALID_MESSAGE: Unknown message type` | Mandaste un evento que ningún handler registró (typo en `type`) | Revisa que el nombre sea exacto: `order:new`, no `order_new` |
| `OUT_OF_STOCK` "inesperado" | El inventario quedó bajo de una prueba anterior | `pnpm db:reset` y reinicia |
| Los pedidos "reaparecen" al reiniciar | Es lo esperado: están guardados en SQLite | `pnpm db:reset` para empezar limpio |
| `EADDRINUSE` | Otro servidor sigue corriendo en el puerto 3000 | Cierra la otra terminal |
| `ExperimentalWarning: SQLite is an experimental feature` | `node:sqlite` es reciente | Es solo un aviso. Usa Node 22.13 o superior (en versiones menores requiere `--experimental-sqlite`) |
| `ERR_INVALID_STATE: statement has been finalized` | Usaste el service después de `orders.stop()` | Crea de nuevo con `setupOrders()` (pasa al reiniciar en los tests) |
| `order:late` no aparece | Con `TIME_SCALE=1` hay que esperar de verdad los minutos | Arranca con `TIME_SCALE=60` |
| `order:late` aparece de nuevo tras reiniciar | El registro de "ya se avisó" vive en memoria | Es esperado: tras un reinicio, un pedido todavía atrasado se avisa una vez más |
| `transaction callback must be synchronous` | Pusiste `async`/`await` dentro de `repo.transaction` | Es la regla de oro del bloque: saca el `await` fuera de la transacción |

---

## 14. Qué sigue: la app de TV en Kotlin

La TV es un cliente más del servidor. Esto es lo que va a consumir y mandar:

**Al conectar (`register` como `tv`)** → recibe `sync` con `orders`: la cola ya ordenada (`pending` y `preparing`) y después los `ready`. Con eso **pinta el tablero** sin esperar eventos.

| Evento | Dirección | Qué hace la TV |
|---|---|---|
| `sync` | Server → TV | Pinta las columnas **Pendiente / En preparación / Listo** |
| `order:new` | Server → TV | Agrega la tarjeta a *Pendiente*, respetando la cola (`high` antes que `normal`) |
| `order:status` | Server → TV | Mueve la tarjeta a la columna que corresponda (también llega cuando otra TV lo cambia) |
| `order:late` | Server → TV | Marca la tarjeta en rojo, una sola vez por pedido |
| `order:status` | TV → Server | La TV **empuja** el pedido de columna (`preparing`, `ready`, `cancelled`) |

**Cosas a tener en cuenta al programarla:**

- La TV **manda** `order:status` con un `requestId`; la respuesta es `ack` (con `data.order`) o `error` (`INVALID_TRANSITION`, `NOT_FOUND`).
- El mismo `order:status` llega **también** de vuelta a la TV que lo mandó (broadcast a todos). La app debe tolerar recibir un cambio que ya aplicó.
- Para ordenar tarjetas en *Pendiente*: `priority` (`high` primero) y luego `createdAt`. La misma regla de `queue.ts`.
- Para ver un atraso en la demostración, arrancar el servidor con `TIME_SCALE=60`.
- Emulador de Android: `ws://10.0.2.2:3000`; TV física: la IP de la computadora.

Con esto, el servidor ya habla todos los eventos de cocina. Lo siguiente de tu lado es la app de TV; del lado de tu compañera, `billing/` (cuentas, mesas) usando `registerHandler` y `addSyncContributor` sin tocar `server.ts`.
