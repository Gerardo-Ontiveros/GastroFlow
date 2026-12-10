# GastroFlow — Protocolo de mensajes (WebSocket)

Este documento define **cómo se hablan** el servidor, la Smart TV, el smartphone y el smartwatch.
Si algo cambia aquí, se avisa al otro antes de programarlo.

- **Servidor + Smart TV (cocina):** Persona A
- **Smartphone + Smartwatch (mesero) + cuentas:** Persona B

> Todo el código y todos los nombres (eventos, campos y valores) van **en inglés**.
> La documentación va en español.

---

> ### Cambios del bloque 2
>
> Solo se **agregó** contenido; nada de lo anterior cambió.
>
> 1. **Nuevo evento `order:late`** (Server → TV): avisa una sola vez cuando un pedido en preparación se atrasa. Ver sección 4.
> 2. **Nuevo código de error `FORBIDDEN`**: el rol que mandó el mensaje no tiene permiso para ese evento. Ver sección 2.
> 3. **`inventory:depleted` manda la lista COMPLETA** de platillos no disponibles, no solo los nuevos. El teléfono debe **reemplazar** su lista con ella (una lista vacía significa "todo disponible").

> ### Cambios del bloque B1 (mesas y cuentas)
>
> Solo se **agregó** contenido o se **precisó** lo que no estaba definido; ningún mensaje existente cambió de forma.
>
> 1. **Nuevo mensaje `task:accepted` Server → Phone**: cuando el reloj acepta una tarea, los phones **del mismo mesero** reciben `{ "task": AcceptedTask }`. Usa el mismo `type` que el mensaje del reloj (igual que `order:new` y `order:status`). Ver sección 4.
> 2. **`task:accepted` (Watch → Server)**: solo el mesero dueño puede aceptar (`FORBIDDEN`); un pedido solo se acepta si está `ready` (`INVALID_TRANSITION`); reenviarlo responde `ack` otra vez sin volver a avisar al phone.
> 3. **`table:request`**: `note` es opcional (por defecto `""`). El `ack` trae `data.tableRequest`. Mesa inexistente → `NOT_FOUND`; mesa `free` → `INVALID_TRANSITION` (no hay mesero a quien avisar). `kind: "bill"` pasa la mesa a `awaiting_bill`.
> 4. **`Table.waiterId` es `null`** cuando la mesa está `free`. Las mesas son 8 fijas (1–8). El `sync` trae `tables` **solo para phones** (reloj y TV reciben `[]`).
> 5. **`Bill` tiene campos nuevos**: `tipPercent`, `splitBetween`, `method`, `createdAt`, `paidAt`. Ver modelo en la sección 5.
> 6. **`bill:create`**: `tipPercent` (0–30, por defecto 0) y `splitBetween` (1–10, por defecto 1). Si la mesa ya tiene una cuenta abierta, se **recalcula con el mismo `id`**. `perPerson` se redondea **hacia arriba** al centavo.
> 7. **`bill:paid`**: el `ack` trae `data.bill` pagada. Cuenta ya pagada o **desactualizada** (llegó o se canceló un pedido después del `bill:create`) → `INVALID_TRANSITION`; hay que mandar `bill:create` otra vez.

> ### Cambios del bloque B3 (reloj)
>
> Solo se **agregaron** campos y destinatarios; ningún mensaje existente cambió de forma. Un cliente que no conoce los campos nuevos los ignora.
>
> 1. **`sync` trae `serverTime`** (para todos): la hora del servidor al armar el `sync`, para que cada dispositivo corrija su propio reloj. Ver sección 3.
> 2. **`sync` del reloj trae `tableRequests` y `acceptedTasks`**: las solicitudes de mesa **pendientes** de su mesero y los pedidos que ya aceptó y siguen `ready`. Así el reloj reconstruye su lista tras reiniciarse o reconectarse. Ver sección 3.
> 3. **`TableRequest` trae `createdAt`** (en el `ack` al phone, en `table:request` al reloj y en el `sync`). Ver modelo en la sección 5.
> 4. **`task:accepted` también llega a los demás relojes del mismo mesero** (no al que lo aceptó), con la misma forma que el aviso al phone. Así una solicitud aceptada en un reloj desaparece de los otros. Ver sección 4.
> 5. **`table:status` también llega al reloj del mesero de la mesa**; cuando la mesa se libera, al reloj de quien la atendía. **Pagar una mesa cierra sus solicitudes pendientes**: ya no vuelven en el `sync`. Ver sección 4.

> ### Reglas del ciclo de la mesa
>
> Ningún mensaje cambió de forma: solo hay **errores nuevos** para lo que antes se dejaba pasar.
>
> 1. **Cada mesero atiende solo sus mesas.** En una mesa con mesero, solo ese mesero puede mandar `order:new`, `table:request`, `bill:create` y `bill:paid`; otro → `FORBIDDEN`. Una mesa `free` la toma cualquiera con su primer pedido.
> 2. **No se cobra lo que no se ha entregado.** `bill:create`, `bill:paid` y `table:request` con `kind: "bill"` exigen que **todos** los pedidos de la mesa estén `delivered` o `cancelled`; si no → `INVALID_TRANSITION` (el `message` dice cuántos y cuáles faltan).
> 3. **Solo existen las mesas 1 a 8.** `order:new` a otra mesa → `NOT_FOUND`, sin tocar el inventario.
> 4. **La cocina no entrega.** `order:status` con `status: "delivered"` → `FORBIDDEN`: la entrega solo la confirma el reloj (`delivery:confirmed`).
> 5. **Primero se acepta, luego se entrega.** `delivery:confirmed` de un pedido `ready` sin `task:accepted` previo → `INVALID_TRANSITION`.
> 6. **Una mesa con todos sus pedidos cancelados se libera sola** (→ `free`, con `table:status`): no hay nada que entregar ni que cobrar.
> 7. **Liberar una mesa cierra sus solicitudes** (al pagar o al cancelarse todo). Aceptar una solicitud cerrada → `INVALID_TRANSITION`.

---

## 1. Conexión

| Desde | URL |
|---|---|
| Emulador de Android | `ws://10.0.2.2:3000` |
| Celular / reloj / TV físicos | `ws://<IP-de-la-compu>:3000` (verla con `ipconfig`) |
| Pruebas en la misma compu | `ws://localhost:3000` |

> En el emulador, `localhost` es el propio emulador, no tu computadora. Usa `10.0.2.2`.

---

## 2. Formato de todos los mensajes

Todo mensaje es un JSON con esta forma:

```json
{
  "type": "event:name",
  "requestId": "optional-for-replies",
  "data": { }
}
```

- `type`: nombre del evento (sección 4).
- `requestId`: lo pone el cliente cuando espera respuesta; el servidor lo devuelve igual en `ack` o `error`.
- `data`: contenido del evento.

### Reglas generales

- **Fechas:** milisegundos desde 1970 (`Date.now()` / `System.currentTimeMillis()`).
- **Dinero:** en **centavos** y como entero (`$85.50` → `8550`), para evitar errores con decimales.
- **Ids:** texto (`"o-0007"`, `"burger"`, `"waiter-1"`).
- **Nombres de campos:** `camelCase`. **Valores fijos** (estados, roles): `snake_case`.

### Respuestas del servidor

Si todo salió bien:

```json
{ "type": "ack", "requestId": "abc123", "data": { "ok": true } }
```

Si algo falló:

```json
{
  "type": "error",
  "requestId": "abc123",
  "data": { "code": "OUT_OF_STOCK", "message": "Not enough beef for 2 burgers" }
}
```

| `code` | Cuándo |
|---|---|
| `INVALID_MESSAGE` | JSON mal formado o faltan campos |
| `NOT_REGISTERED` | Se mandó un evento antes de `register` |
| `OUT_OF_STOCK` | No alcanzan los ingredientes |
| `INVALID_TRANSITION` | Cambio de estado no permitido (ej. `pending` → `delivered`) |
| `NOT_FOUND` | El pedido, mesa o platillo no existe |
| `FORBIDDEN` | El rol que mandó el mensaje no puede usar ese evento (ej. un `phone` mandando `order:status`, o un `watch` confirmando el pedido de otro mesero) |

---

## 3. Registro (lo primero al conectarse)

Cada dispositivo, al abrir el WebSocket, dice quién es:

```json
{
  "type": "register",
  "requestId": "r1",
  "data": { "role": "phone", "deviceId": "phone-1", "waiterId": "waiter-1" }
}
```

- `role`: `"phone"` | `"watch"` | `"tv"`
- `waiterId`: obligatorio para `phone` y `watch`, así el servidor sabe a qué reloj avisar. La TV no lo manda.

El servidor responde con el estado actual para que la pantalla no arranque vacía (`tables` y `menu` solo llegan llenos al phone; `tableRequests` y `acceptedTasks` solo al watch):

```json
{
  "type": "sync",
  "requestId": "r1",
  "data": {
    "orders": [ /* Order[] activos */ ],
    "tables": [ /* Table[] */ ],
    "menu":   [ /* Dish[] (solo phone) */ ],
    "serverTime": 1733700950000,
    "tableRequests": [ /* TableRequest[] pendientes (solo watch) */ ],
    "acceptedTasks": [ /* AcceptedTask[] de pedidos ready ya aceptados (solo watch) */ ]
  }
}
```

- `serverTime`: hora del servidor (ms) al armar el `sync`. Con ella un dispositivo calcula cuánto se desfasa su reloj y convierte `readyAt`, `createdAt`, etc. a su propia hora.
- `tableRequests` (watch): las solicitudes que se mandaron a **ese mesero** y siguen pendientes: nadie las aceptó (`task:accepted`) y la mesa **no se pagó** después de pedirlas. De la más vieja a la más nueva.
- `acceptedTasks` (watch): las tareas `kind: "order"` que ese mesero aceptó y cuyo pedido sigue `ready` (va "en camino"). Un pedido entregado ya no aparece.

---

## 4. Eventos

### Resumen

| Evento | Ruta | Dueño |
|---|---|---|
| `order:new` | Phone → Server → TV | A |
| `order:status` | TV → Server → Phone y Watch | A |
| `order:ready` | Server → Watch del mesero | A |
| `task:accepted` | Watch → Server → Phone y los otros Watch del mesero | B |
| `delivery:confirmed` | Watch → Server → Phone y TV | B |
| `table:request` | Phone → Server → Watch | B |
| `table:status` | Server → Phones y Watch del mesero de la mesa | B |
| `bill:create` | Phone → Server → Phone | B |
| `bill:paid` | Phone → Server → Phones | B |
| `inventory:depleted` | Server → Phones | A |
| `order:late` | Server → TV | A |

---

### `order:new`: Phone → Server

```json
{
  "type": "order:new",
  "requestId": "r2",
  "data": {
    "clientOrderId": "phone-1-1733700000000-3",
    "table": 4,
    "priority": "normal",
    "items": [
      { "dishId": "burger", "quantity": 2, "notes": "no onion" },
      { "dishId": "lemonade", "quantity": 1 }
    ]
  }
}
```

- `clientOrderId` lo genera el teléfono (`deviceId-fecha-contador`). Si el teléfono reenvía el mismo, el servidor **no lo duplica**; solo vuelve a contestar.
- `priority`: `"normal"` | `"high"`.

Respuesta al teléfono: `ack` con el pedido creado (`data.order`), o `error`:

- `OUT_OF_STOCK`: no alcanza el inventario.
- `NOT_FOUND`: la mesa no existe (solo hay mesas 1 a 8).
- `FORBIDDEN`: la mesa la atiende **otro** mesero. Una mesa `free` la toma quien mande su primer pedido.

Un pedido rechazado no descuenta inventario.

El servidor reenvía a la **TV**:

```json
{ "type": "order:new", "data": { "order": { /* Order */ } } }
```

---

### `order:status`: TV → Server

La TV pide mover un pedido:

```json
{
  "type": "order:status",
  "requestId": "r3",
  "data": { "orderId": "o-0007", "status": "preparing" }
}
```

El servidor valida la transición y avisa a **phones y watches** (y a las demás TVs). La TV puede mandar `preparing`, `ready` y `cancelled`; `delivered` → `FORBIDDEN`, porque la entrega solo la confirma el reloj (`delivery:confirmed`).

```json
{ "type": "order:status", "data": { "order": { /* Order actualizado */ } } }
```

---

### `order:ready`: Server → Watch

Se manda automáticamente cuando un pedido pasa a `ready`, **solo al reloj del mesero** que lo levantó:

```json
{
  "type": "order:ready",
  "data": { "orderId": "o-0007", "table": 4, "summary": "2× Burger, 1× Lemonade" }
}
```

---

### `task:accepted`: Watch → Server

El mesero acepta ir por el pedido o atender la solicitud:

```json
{
  "type": "task:accepted",
  "requestId": "r4",
  "data": { "kind": "order", "id": "o-0007" }
}
```

- `kind`: `"order"` | `"request"`
- `id`: el `orderId` (`o-0007`) o el `tableRequestId` (`tr-0002`).

Reglas:

- Solo el **mesero dueño** puede aceptar: el del pedido, o el de la mesa al que se mandó la solicitud. Otro → `FORBIDDEN`.
- Un pedido solo se acepta si está `ready`; si no → `INVALID_TRANSITION`. Id inexistente → `NOT_FOUND`.
- Una solicitud **cerrada** (su mesa se liberó después de pedirla) → `INVALID_TRANSITION`.
- Si el reloj **reenvía** una tarea ya aceptada, recibe `ack` con la misma tarea y el phone **no** recibe un segundo aviso.

Respuesta al reloj: `ack` con `data.task` (un `AcceptedTask`).

El servidor avisa a los **phones del mismo mesero** y a sus **otros relojes** (no al que la aceptó, que ya tiene el `ack`) con el mismo `type`:

```json
{
  "type": "task:accepted",
  "data": {
    "task": { "kind": "request", "id": "tr-0002", "table": 4, "waiterId": "waiter-1", "acceptedAt": 1733700300000 }
  }
}
```

Un reloj que recibe este aviso quita la solicitud de su lista (o marca el pedido "en camino"): otro reloj del mismo mesero ya la atendió.

---

### `delivery:confirmed`: Watch → Server

```json
{
  "type": "delivery:confirmed",
  "requestId": "r5",
  "data": { "orderId": "o-0007" }
}
```

El servidor pasa el pedido a `delivered` y avisa con `order:status` a todos.

- Solo el mesero del pedido; otro → `FORBIDDEN`.
- El pedido debe estar `ready` **y aceptado** antes (`task:accepted`); si no → `INVALID_TRANSITION`.

---

### `table:request`: Phone → Server → Watch

```json
{
  "type": "table:request",
  "requestId": "r6",
  "data": { "table": 4, "kind": "bill", "note": "" }
}
```

- `kind`: `"bill"` | `"waiter"` | `"cutlery"` | `"other"`
- `note`: opcional, hasta 200 caracteres (por defecto `""`).
- `kind: "bill"` además pasa la mesa de `occupied` a `awaiting_bill`.

Respuesta al phone: `ack` con `data.tableRequest` (un `TableRequest`). Errores:

- Mesa inexistente → `NOT_FOUND`.
- Mesa `free` → `INVALID_TRANSITION`.
- Mesa de **otro** mesero → `FORBIDDEN`.
- `kind: "bill"` con pedidos sin entregar (`pending`, `preparing` o `ready`) → `INVALID_TRANSITION`.

Solo el **reloj del mesero de esa mesa** recibe lo mismo, más un id propio de la solicitud (`tableRequestId`, consecutivo `tr-0001`, `tr-0002`, ...) y la hora del servidor en que se pidió (`createdAt`):

```json
{ "type": "table:request", "data": { "tableRequestId": "tr-0002", "table": 4, "kind": "bill", "note": "", "createdAt": 1733700240000 } }
```

La solicitud queda **pendiente** hasta que el reloj la acepta (`task:accepted`) o la mesa se libera (`bill:paid`, o se cancelaron todos sus pedidos). Las pendientes vuelven en el `sync` del reloj.

---

### `table:status`: Server → Phones y Watch

```json
{ "type": "table:status", "data": { "table": { "number": 4, "capacity": 4, "status": "awaiting_bill", "waiterId": "waiter-1" } } }
```

Se manda a **todos los phones** cada vez que una mesa cambia de estado: el primer `order:new` de una mesa `free` (→ `occupied`, con el `waiterId` de ese pedido), `table:request` con `kind: "bill"` o `bill:create` (→ `awaiting_bill`) y `bill:paid` (→ `free`, `waiterId: null`). También pasa a `free` cuando se cancela el último pedido de una mesa que ya no tiene nada que entregar ni cobrar. Trae el `Table` completo.

También le llega a los **relojes del mesero de esa mesa**. Cuando la mesa pasa a `free` (ya no tiene `waiterId`), le llega al reloj del mesero que **la atendía**: para el reloj, `free` significa "la mesa se fue" (pagó o se canceló todo), y quita las solicitudes pendientes de esa mesa (el servidor también las cierra).

---

### `bill:create`: Phone → Server

```json
{
  "type": "bill:create",
  "requestId": "r7",
  "data": { "table": 4, "tipPercent": 10, "splitBetween": 2 }
}
```

Respuesta:

```json
{
  "type": "ack",
  "requestId": "r7",
  "data": {
    "bill": {
      "id": "b-0003",
      "table": 4,
      "lines": [
        { "description": "Burger (no onion)", "quantity": 2, "unitPrice": 12000, "amount": 24000 },
        { "description": "Lemonade", "quantity": 1, "unitPrice": 4500, "amount": 4500 }
      ],
      "subtotal": 28500,
      "tip": 2850,
      "total": 31350,
      "perPerson": 15675,
      "tipPercent": 10,
      "splitBetween": 2,
      "paid": false,
      "method": null,
      "createdAt": 1733700600000,
      "paidAt": null
    }
  }
}
```

- `tipPercent`: entero de 0 a 30 (por defecto 0). `splitBetween`: entero de 1 a 10 (por defecto 1).
- Entran los pedidos de la mesa que **no** están `cancelled` y que **no** pertenecen a una cuenta ya pagada.
- Las líneas se agrupan por **platillo + notas** (`description` = nombre, más las notas entre paréntesis).
- `tip` = `subtotal × tipPercent / 100` redondeado al centavo; `perPerson` = `total / splitBetween` redondeado **hacia arriba**.
- Si la mesa ya tiene una cuenta **abierta**, se **recalcula** y conserva su `id`: nunca hay dos cuentas abiertas para una mesa.
- La mesa pasa a `awaiting_bill` (y se manda `table:status`).
- Errores:
  - Mesa inexistente o sin pedidos → `NOT_FOUND`.
  - Mesa `free` → `INVALID_TRANSITION`.
  - Mesa de **otro** mesero → `FORBIDDEN`.
  - Algún pedido sin entregar (`pending`, `preparing` o `ready`) → `INVALID_TRANSITION`. Primero se entrega todo, luego se cobra.

---

### `bill:paid`: Phone → Server

```json
{
  "type": "bill:paid",
  "requestId": "r8",
  "data": { "billId": "b-0003", "method": "card" }
}
```

- `method`: `"cash"` | `"card"` (cobro simulado)

Respuesta: `ack` con `data.bill` (ya con `paid: true`, `method` y `paidAt`).

El servidor libera la mesa (`free`) y manda `table:status` a todos los teléfonos. Los pedidos de esa cuenta quedan **cerrados**: los siguientes clientes de la mesa empiezan de cero.

Errores:

- Cuenta inexistente → `NOT_FOUND`.
- Cuenta ya pagada → `INVALID_TRANSITION`.
- Mesa de **otro** mesero → `FORBIDDEN`.
- Algún pedido de la mesa sin entregar → `INVALID_TRANSITION`.
- Cuenta **desactualizada** (después del `bill:create` llegó un pedido nuevo o se canceló uno) → `INVALID_TRANSITION`. Manda `bill:create` otra vez y paga la cuenta nueva.

---

### `inventory:depleted`: Server → Phones

```json
{ "type": "inventory:depleted", "data": { "dishIds": ["burger"] } }
```

El teléfono oculta o deshabilita esos platillos en el menú.

> **Lista completa:** `dishIds` trae **todos** los platillos que hoy no están disponibles, no solo los que se acaban de agotar. El teléfono debe **reemplazar** su lista actual con esta. Así también funciona cuando se repone inventario o se cancela un pedido: llega la lista sin esos platillos (vacía si todo volvió a estar disponible). Solo se manda cuando la lista **cambia**.
> El `menu` del `sync` ya viene con `available` calculado con el inventario real.

---

### `order:late`: Server → TV

Se manda **una sola vez** por pedido, cuando un pedido en `preparing` lleva más tiempo que su `estimatedMinutes`:

```json
{ "type": "order:late", "data": { "orderId": "o-0007", "minutesLate": 2 } }
```

- `minutesLate`: minutos de atraso al momento del aviso (mínimo 1).
- No lleva `requestId`: lo manda el servidor por su cuenta.

---

## 5. Modelos

### Order

```json
{
  "id": "o-0007",
  "clientOrderId": "phone-1-1733700000000-3",
  "table": 4,
  "waiterId": "waiter-1",
  "items": [
    { "dishId": "burger", "name": "Burger", "quantity": 2, "notes": "no onion" }
  ],
  "priority": "normal",
  "status": "pending",
  "createdAt": 1733700000000,
  "startedAt": null,
  "readyAt": null,
  "deliveredAt": null,
  "estimatedMinutes": 15
}
```

**Estados y transiciones permitidas:**

```
pending ──► preparing ──► ready ──► delivered
   │
   └──► cancelled
```

### Dish

```json
{
  "id": "burger",
  "name": "Burger",
  "category": "mains",
  "price": 12000,
  "photo": "burger.jpg",
  "ingredients": { "bun": 1, "beef": 1, "cheese": 1, "lettuce": 1 },
  "allergens": ["gluten", "dairy"],
  "prepTimeMinutes": 15,
  "available": true
}
```

- `ingredients`: cuánto usa **una** porción de cada ingrediente. El servidor lo multiplica por `quantity` para descontar inventario.

### Table

```json
{ "number": 4, "capacity": 4, "status": "occupied", "waiterId": "waiter-1" }
```

- `status`: `"free"` | `"occupied"` | `"awaiting_bill"`
- `waiterId`: el mesero que atiende la mesa; `null` cuando está `free`.
- Son **8 mesas fijas**, números 1 a 8: capacidad 2 (mesas 1–2), 4 (mesas 3–6) y 6 (mesas 7–8).

```
free ──► occupied ──► awaiting_bill ──► free
             │                          ▲
             └── todos cancelados ──────┘
```

- `occupied → awaiting_bill` solo con todos los pedidos entregados (o cancelados).
- Mientras la mesa no está `free`, solo su `waiterId` la atiende.

### Bill

```json
{
  "id": "b-0003",
  "table": 4,
  "lines": [ { "description": "Burger (no onion)", "quantity": 2, "unitPrice": 12000, "amount": 24000 } ],
  "subtotal": 24000,
  "tip": 2400,
  "total": 26400,
  "perPerson": 13200,
  "tipPercent": 10,
  "splitBetween": 2,
  "paid": false,
  "method": null,
  "createdAt": 1733700600000,
  "paidAt": null
}
```

- Todo el dinero en **centavos** (enteros).
- `method`: `null` hasta que se paga; luego `"cash"` | `"card"`. `paidAt`: `null` hasta que se paga.

### TableRequest

```json
{ "tableRequestId": "tr-0002", "table": 4, "kind": "bill", "note": "", "createdAt": 1733700240000 }
```

- `kind`: `"bill"` | `"waiter"` | `"cutlery"` | `"other"`. `note`: hasta 200 caracteres, `""` si no hay.
- `createdAt`: hora del servidor en que el phone la pidió.

### AcceptedTask

```json
{ "kind": "order", "id": "o-0007", "table": 4, "waiterId": "waiter-1", "acceptedAt": 1733700300000 }
```

---

## 6. Flujo de la demostración

1. **Phone** manda varios `order:new`.
2. **TV** los recibe y los mueve con `order:status` (`preparing` → `ready`).
3. **Watch** recibe `order:ready`, manda `task:accepted` y luego `delivery:confirmed`.
4. **Phone** manda `bill:create` y `bill:paid`.