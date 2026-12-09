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

El servidor responde con el estado actual para que la pantalla no arranque vacía:

```json
{
  "type": "sync",
  "requestId": "r1",
  "data": {
    "orders": [ /* Order[] activos */ ],
    "tables": [ /* Table[] */ ],
    "menu":   [ /* Dish[] (solo phone) */ ]
  }
}
```

---

## 4. Eventos

### Resumen

| Evento | Ruta | Dueño |
|---|---|---|
| `order:new` | Phone → Server → TV | A |
| `order:status` | TV → Server → Phone y Watch | A |
| `order:ready` | Server → Watch del mesero | A |
| `task:accepted` | Watch → Server → Phone | B |
| `delivery:confirmed` | Watch → Server → Phone y TV | B |
| `table:request` | Phone → Server → Watch | B |
| `table:status` | Server → Phones | B |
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

Respuesta al teléfono: `ack` con el pedido creado (`data.order`), o `error` con `OUT_OF_STOCK`.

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

El servidor valida la transición y avisa a **phones y watches** (y a las demás TVs):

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

El reloj recibe lo mismo, más un `requestId` propio de la solicitud (`tableRequestId`):

```json
{ "type": "table:request", "data": { "tableRequestId": "tr-0002", "table": 4, "kind": "bill", "note": "" } }
```

---

### `table:status`: Server → Phones

```json
{ "type": "table:status", "data": { "table": { "number": 4, "status": "awaiting_bill", "waiterId": "waiter-1" } } }
```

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
      "paid": false
    }
  }
}
```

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

El servidor libera la mesa y manda `table:status` a todos los teléfonos.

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

---

## 6. Flujo de la demostración

1. **Phone** manda varios `order:new`.
2. **TV** los recibe y los mueve con `order:status` (`preparing` → `ready`).
3. **Watch** recibe `order:ready`, manda `task:accepted` y luego `delivery:confirmed`.
4. **Phone** manda `bill:create` y `bill:paid`.