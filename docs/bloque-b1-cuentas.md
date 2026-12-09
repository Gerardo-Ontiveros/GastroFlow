# Bloque B1 — Mesas, solicitudes y cuentas

Guía para entender cómo el servidor lleva las mesas, avisa al reloj del mesero, calcula la cuenta y la cobra, sin tocar la parte de pedidos.

---

## 1. Panorama del bloque

Gerardo ya dejó el servidor sabiendo **recibir pedidos**, cuidar el inventario y avisar a la cocina. Este bloque agrega lo que pasa **en el salón**:

1. **Mesas**: 8 mesas fijas que se ocupan solas con el primer pedido, piden la cuenta y se liberan al pagar.
2. **Solicitudes de mesa** (`table:request`): el phone pide algo para una mesa (cuenta, cubiertos, al mesero) y le llega **solo al reloj del mesero de esa mesa**.
3. **Tareas** (`task:accepted`): el reloj acepta una tarea y el phone del mismo mesero se entera.
4. **Cuentas** (`bill:create`, `bill:paid`): se agrupan los platillos, se calcula propina y división, se cobra (simulado) y la mesa queda libre para los siguientes clientes.
5. **Catálogo**: el `MENU` se mudó a su propia carpeta, `src/menu/`.

Todo vive en `server/src/billing/`, con la **misma forma** que `orders/`: un archivo por responsabilidad.

```mermaid
flowchart TB
    CL["Phone / Watch"] -->|"mensaje JSON"| SRV["ws/server.ts<br/>router de Gerardo"]
    SRV -->|"registerHandler"| HND["billing/handlers.ts<br/>quién puede mandar qué"]
    HND --> VAL["billing/validation.ts<br/>valida con unknown"]
    HND --> SVC["billing/service.ts<br/>reglas de mesas y cuentas"]
    SVC --> CALC["billing/calc.ts<br/>agrupar y sumar, funciones puras"]
    SVC --> REP["billing/repository.ts<br/>TODO el SQL de billing"]
    REP --> DB[("SQLite<br/>data/gastroflow.db")]
    ORD["orders/service.ts<br/>de Gerardo"] -->|"onOrderCreated"| SVC
    SVC -->|"getOrdersByTable, getOrder"| ORD
    CALC --> MENU["menu/catalog.ts<br/>precios"]
    SVC -->|"table:status"| SRV
```

| Archivo | Responsabilidad |
|---|---|
| `menu/catalog.ts` | El `MENU` y `findMenuDish(id)` |
| `billing/model.ts` | Las 8 mesas, la máquina de estados de la mesa, límites (propina, división) |
| `billing/validation.ts` | Revisar la forma de los datos de `table:request`, `task:accepted`, `bill:create`, `bill:paid` |
| `billing/calc.ts` | Funciones **puras**: agrupar líneas y calcular totales |
| `billing/service.ts` | Reglas: ocupar mesa, solicitudes, aceptar tareas, crear y pagar cuentas |
| `billing/repository.ts` | SQLite: tablas y consultas de billing |
| `billing/handlers.ts` | Un handler por evento: permisos, validar, responder, avisar |
| `billing/index.ts` | Arma todo (`setupBilling`) |

**La misma regla de oro que en pedidos:** las flechas solo bajan. `handlers` conoce al `service`; el `service` conoce al `repository`; **solo `repository.ts` escribe SQL**; el `service` **no manda mensajes**: avisa con una función (`onTableChanged`) que le pasa `billing/index.ts`.

## 2. Trabajar sin pisar el código de Gerardo

Somos dos personas en el mismo servidor. Si las dos editamos `ws/server.ts` o `orders/service.ts` al mismo tiempo, Git nos va a dar **conflictos** y es fácil romper lo del otro. Gerardo dejó tres "enchufes" para que eso no pase.

### 2.1 El router: `registerHandler`

`ws/server.ts` tiene una tabla `tipo de mensaje → función`. Yo **registro mis funciones** desde mi carpeta, sin editar su archivo:

```ts
// billing/handlers.ts
registerHandler("bill:create", ({ ws, client, msg }) => {
  if (client.role !== "phone") { sendError(ws, "FORBIDDEN", "...", msg.requestId); return; }
  ...
});
```

El router ya me garantiza dos cosas:

- `client` **ya está registrado** (si no, el router contesta `NOT_REGISTERED` antes de llamarme).
- Si mi handler **lanza una excepción**, el router la atrapa y contesta un error. Un bug mío no tumba el servidor de Gerardo.

### 2.2 El `sync`: `addSyncContributor`

Cuando un dispositivo se registra, el servidor le manda un `sync` con el estado actual. Cada módulo **aporta su parte**:

```ts
// orders/index.ts (Gerardo)
addSyncContributor("orders", (client) => service.getSyncData(client)); // orders y menu

// billing/index.ts (yo)
addSyncContributor("billing", (client) => service.getSyncData(client)); // tables
```

```mermaid
sequenceDiagram
    participant P as Phone
    participant S as ws/server.ts
    participant O as contributor orders
    participant B as contributor billing
    P->>S: register como phone
    S->>O: qué aporta para este cliente
    O-->>S: orders y menu
    S->>B: qué aporta para este cliente
    B-->>S: tables, las 8 mesas
    S-->>P: sync con orders, tables y menu
```

El servidor junta las partes con `Object.assign`. Como cada contributor se guarda con un **nombre**, registrarlo dos veces (por ejemplo, al reiniciar en el smoke test) **lo reemplaza** en vez de duplicarlo. Las mesas solo van al **phone**: el reloj y la TV reciben `tables: []`.

### 2.3 Un evento interno: `onOrderCreated`

La mesa se debe ocupar cuando llega su **primer pedido**. Pero el pedido lo crea el código de Gerardo. Tenía dos opciones:

| | Meter lógica de mesas en `orders/` | Evento `onOrderCreated` |
|---|---|---|
| Quién toca `orders/` | Yo, en medio de su `createOrder` | Solo agrego "avisar a quien escuche" |
| `orders/` sabe de mesas | Sí (mezcla responsabilidades) | No: avisa y ya |
| Si billing falla | Puede romper la creación del pedido | El error se atrapa y el pedido sigue bien |
| Probarlo por separado | Difícil | Fácil |

Lo que agregué en `orders/service.ts` es mínimo:

```ts
export type OrderCreatedListener = (order: Order) => void;
const createdListeners: OrderCreatedListener[] = [];

// al final de createOrder, solo si el pedido es NUEVO (no un clientOrderId repetido):
for (const listener of createdListeners) {
  try { listener(result.order); }
  catch (error) { console.error("[orders] onOrderCreated listener threw:", error); }
}
```

Y en `billing/index.ts` me suscribo:

```ts
orders.onOrderCreated((order) => service.handleOrderCreated(order));
```

Se llama **patrón observador**: `orders/` no sabe quién lo escucha. Mañana otro módulo podría suscribirse sin tocar `orders/` otra vez.

### 2.4 Todo lo que toqué fuera de `billing/`

| Archivo | Cambio | Por qué |
|---|---|---|
| `orders/model.ts` | Se quitó `MENU` | Se mudó a `menu/catalog.ts` |
| `orders/inventory.ts` | Un `import` | Ahora lee `MENU` de `@/menu/catalog` |
| `orders/service.ts` | `onOrderCreated(listener)` y `getOrdersByTable(table)` | Ocupar mesas y leer los pedidos de una mesa |
| `orders/repository.ts` | `findOrdersByTable(table)` (un `SELECT`); recibe la conexión compartida en vez de abrir la suya | Leer los pedidos de una mesa; una sola conexión (sección 8) |
| `orders/index.ts` | `setupOrders({ db })` en vez de `dbPath`; `stop()` ya no cierra la base | La conexión la abre y la cierra `src/index.ts` |
| `db.ts` (nuevo) | `openDatabase()`: la conexión y el único `transaction()` | Lo comparten `orders/` y `billing/` |
| `ws/server.ts` | `sendToWaiter` acepta un `role` opcional (por defecto `"watch"`) | Para avisar al **phone** de un mesero; las llamadas de Gerardo no cambian |
| `types/index.ts` | Tipos `Table`, `Bill`, `BillLine`, `TableRequest`, `AcceptedTask` | Son tipos del protocolo, compartidos |
| `index.ts` | Abre la base una vez y se la pasa a los dos módulos | Arrancar y detener todo en orden |

Billing **no lee las tablas SQL de Gerardo**: comparte la **conexión**, pero pide los pedidos a su `OrderService`. Si él cambia cómo guarda los pedidos, mi código no se entera.

## 3. Máquina de estados de la mesa

Una mesa solo puede estar en tres estados y moverse en un círculo:

```mermaid
stateDiagram-v2
    [*] --> free: al sembrar las 8 mesas
    free --> occupied: primer order:new de la mesa, guarda su waiterId
    occupied --> awaiting_bill: bill:create, o table:request con kind bill
    awaiting_bill --> free: bill:paid, waiterId vuelve a null
```

La tabla de transiciones vive en `billing/model.ts` y es la **única fuente de verdad**:

```ts
export const TABLE_TRANSITIONS: Record<TableStatus, readonly TableStatus[]> = {
  free: ["occupied"],
  occupied: ["awaiting_bill"],
  awaiting_bill: ["free"],
};
```

Qué pasa en cada caso:

| Situación | Resultado |
|---|---|
| `order:new` en una mesa `free` | → `occupied`, con el `waiterId` **de ese pedido** |
| `order:new` en una mesa `occupied` o `awaiting_bill` | Nada: la mesa conserva a su **primer** mesero |
| `order:new` en la mesa 9 o más | Nada: esa mesa no existe (los pedidos los valida Gerardo) |
| `bill:create` o `table:request` con `kind: "bill"` | `occupied` → `awaiting_bill` (si ya estaba, no cambia) |
| `bill:paid` | → `free` y `waiterId: null` |

**Cada cambio** se guarda en SQLite y luego se avisa a **todos los phones**:

```json
{ "type": "table:status", "data": { "table": { "number": 4, "capacity": 4, "status": "awaiting_bill", "waiterId": "waiter-1" } } }
```

Si el estado **no cambió**, no se manda nada (no tiene caso molestar a los phones).

> La base también se protege sola: la tabla tiene `CHECK ((status = 'free') = (waiter_id IS NULL))`. Una mesa libre **no puede** tener mesero, y una ocupada **tiene** que tenerlo.

Las 8 mesas: capacidad **2** (mesas 1 y 2), **4** (mesas 3 a 6) y **6** (mesas 7 y 8). Se siembran la primera vez que arranca el servidor.

## 4. Solicitudes de mesa y tareas

### 4.1 `table:request` → `task:accepted`

```mermaid
sequenceDiagram
    participant P as Phone de waiter-2
    participant S as Servidor
    participant D as SQLite
    participant WA as Watch de waiter-1
    participant WB as Watch de waiter-2
    participant PA as Phone de waiter-1
    Note over S: la mesa 5 la atiende waiter-1
    P->>S: table:request mesa 5, kind cutlery
    alt rol no es phone
        S-->>P: FORBIDDEN
    else mesa no existe
        S-->>P: NOT_FOUND
    else mesa free
        S-->>P: INVALID_TRANSITION
    else todo bien
        S->>D: guarda tr-0001 con waiterId waiter-1
        S-->>P: ack con tableRequest
        S->>WA: table:request tr-0001
        Note over WB: no recibe nada
    end
    WA->>S: task:accepted kind request, id tr-0001
    S->>D: guarda la tarea como aceptada
    S-->>WA: ack con task
    S->>PA: task:accepted con task
```

Puntos importantes:

- La solicitud va al reloj del **mesero de la mesa**, no al de quien la pidió. En el diagrama, el phone de `waiter-2` pide para la mesa 5, pero quien la atiende es `waiter-1`.
- `tableRequestId` es consecutivo (`tr-0001`, `tr-0002`...) y sale de `MAX(seq) + 1` en la base, igual que los pedidos: **sobrevive reinicios**.
- Una mesa `free` no tiene mesero, así que no hay a quién avisar: `INVALID_TRANSITION`.
- `kind: "bill"` además pasa la mesa a `awaiting_bill`.

### 4.2 El mensaje nuevo para el phone

El protocolo decía que `task:accepted` iba "Watch → Server → Phone", pero no decía **qué** recibe el phone. Propuse usar **el mismo `type`**, como ya hace Gerardo con `order:new` y `order:status`:

```json
{
  "type": "task:accepted",
  "data": {
    "task": { "kind": "request", "id": "tr-0001", "table": 5, "waiterId": "waiter-1", "acceptedAt": 1733700300000 }
  }
}
```

- Se manda solo a los **phones del mismo mesero** que aceptó (`sendToWaiter(waiterId, msg, "phone")`).
- Trae `table` para que el phone pueda marcar la mesa sin buscar nada.

### 4.3 Reglas de `task:accepted`

| Situación | Respuesta |
|---|---|
| Lo manda un `phone` o una `tv` | `FORBIDDEN` |
| La tarea es de **otro mesero** | `FORBIDDEN` |
| El id no existe | `NOT_FOUND` |
| `kind: "order"` y el pedido no está `ready` | `INVALID_TRANSITION` |
| El reloj la **reenvía** (ya estaba aceptada) | `ack` con la misma tarea, **sin** avisar otra vez al phone |
| Todo bien | `ack` y `task:accepted` al phone |

¿Por qué el reenvío no es un error? Por la misma razón que `clientOrderId` en pedidos: si el `ack` se pierde por el wifi, el reloj reintenta. Responder lo mismo sin repetir el efecto es **idempotencia**.

## 5. Cuentas: de `bill:create` a `bill:paid`

```mermaid
sequenceDiagram
    participant P as Phone
    participant S as Servidor
    participant O as OrderService
    participant D as SQLite
    participant PH as Todos los phones
    P->>S: bill:create mesa 6, tip 15, split 3
    S->>O: getOrdersByTable 6
    O-->>S: pedidos de la mesa
    Note over S: quita cancelled y los de cuentas pagadas
    alt sin pedidos o mesa inexistente
        S-->>P: NOT_FOUND
    else hay pedidos
        Note over S: agrupa líneas y calcula totales
        S->>D: BEGIN
        alt ya hay cuenta abierta
            S->>D: recalcula b-0001, mismo id
        else no hay
            S->>D: crea b-0001
        end
        S->>D: mesa pasa a awaiting_bill, COMMIT
        S-->>P: ack con bill
        S->>PH: table:status awaiting_bill
    end
    P->>S: bill:paid b-0001, card
    alt ya pagada
        S-->>P: INVALID_TRANSITION
    else desactualizada
        S-->>P: INVALID_TRANSITION, manda bill:create otra vez
    else todo bien
        S->>D: BEGIN, cuenta pagada, mesa free, COMMIT
        S-->>P: ack con bill pagada
        S->>PH: table:status free
    end
```

### 5.1 Qué pedidos entran

```ts
function billableOrders(table: number): Order[] {
  const closed = repo.findClosedOrderIds(table);   // pedidos de cuentas YA pagadas
  return orders
    .getOrdersByTable(table)
    .filter((order) => order.status !== "cancelled" && !closed.has(order.id));
}
```

- Los `cancelled` no se cobran.
- Los que ya están en una cuenta **pagada** están "cerrados": los siguientes clientes de la mesa empiezan de cero.
- Los demás sí entran, estén `pending`, `preparing`, `ready` o `delivered`.

¿Cómo sabe qué pedidos cubre cada cuenta? La tabla `bill_orders` guarda los pares `(cuenta, pedido)`. Cuando la cuenta se paga, esos pedidos quedan cerrados.

### 5.2 Recalcular en vez de duplicar

Si el phone manda `bill:create` otra vez (cambió la propina, o pidieron postre), el servidor busca la cuenta **abierta** de esa mesa y la **reescribe con el mismo `id`**. Por eso nunca hay dos cuentas abiertas para la misma mesa. La base también lo garantiza:

```sql
CREATE UNIQUE INDEX idx_bills_one_open_per_table ON bills(table_number) WHERE paid = 0;
```

Es un **índice parcial**: solo aplica a las filas con `paid = 0`. Puede haber muchas cuentas pagadas de la mesa 6, pero **una sola abierta**.

> Ojo: cada `bill:create` manda sus propios `tipPercent` y `splitBetween`. Si no los mandas, valen 0 y 1; **no** se copian de la cuenta anterior.

### 5.3 La cuenta desactualizada

Imagina: el cliente pide la cuenta, el phone manda `bill:create`, y luego el cliente pide un postre. Si se cobrara la cuenta vieja, el postre quedaría **sin pagar** y aparecería en la cuenta de los siguientes clientes. Por eso `bill:paid` revisa que los pedidos de la mesa sigan siendo **exactamente** los de la cuenta:

```ts
const current = billableOrders(bill.table).map((order) => order.id);
if (!sameIds(current, repo.findBillOrderIds(bill.id))) {
  return fail("INVALID_TRANSITION", `Bill ${bill.id} is outdated: send bill:create again`);
}
```

Lo mismo si se **canceló** un pedido después del `bill:create`. La solución para el phone es sencilla: mandar `bill:create` otra vez y cobrar la cuenta nueva.

### 5.4 Pagar

`bill:paid` hace todo **dentro de una transacción**: marca la cuenta pagada (`method`, `paidAt`) y pasa la mesa a `free` con `waiterId: null`. Si algo falla en medio, se deshace todo: nunca queda una cuenta pagada con la mesa ocupada. Pagar una cuenta ya pagada → `INVALID_TRANSITION`.

## 6. Cálculo de la cuenta paso a paso

### 6.1 Las fórmulas

```ts
subtotal  = suma de amount de todas las líneas
tip       = Math.round(subtotal * tipPercent / 100)   // al centavo más cercano
total     = subtotal + tip
perPerson = Math.ceil(total / splitBetween)           // SIEMPRE hacia arriba
```

### 6.2 El ejemplo

Mesa 6. Precios: tacos al pastor **9500** (= $95.00), horchata **4000** (= $40.00), quesadilla **4500**.

| Pedido | Contenido | Estado |
|---|---|---|
| A | 2× tacos "sin cebolla", 1× horchata | `pending` |
| B | 1× tacos "sin cebolla", 1× tacos (sin notas), 1× horchata | `pending` |
| C | 1× quesadilla | **`cancelled`** |

El phone manda `bill:create` con `tipPercent: 15` y `splitBetween: 3`.

**Paso 1: quitar lo que no se cobra.** C está cancelado: fuera. Quedan A y B.

**Paso 2: agrupar por platillo + notas.** La llave de cada grupo es `dishId + notas`:

| Llave | Viene de | Cantidad |
|---|---|---|
| `tacos_pastor` + "sin cebolla" | A (2) + B (1) | **3** |
| `agua_horchata` + "" | A (1) + B (1) | **2** |
| `tacos_pastor` + "" | B (1) | **1** |

Los tacos "sin cebolla" y los tacos sin notas son **líneas distintas**: en cocina son platos distintos y el cliente quiere verlos así. Las líneas salen en el orden en que aparece cada grupo por primera vez.

**Paso 3: importe de cada línea** (`amount = unitPrice × quantity`):

| `description` | `quantity` | `unitPrice` | `amount` |
|---|---|---|---|
| Tacos al pastor (orden de 4) (sin cebolla) | 3 | 9500 | 3 × 9500 = **28500** |
| Agua de horchata (1 L) | 2 | 4000 | 2 × 4000 = **8000** |
| Tacos al pastor (orden de 4) | 1 | 9500 | 1 × 9500 = **9500** |

**Paso 4: subtotal.** 28500 + 8000 + 9500 = **46000** ($460.00).

**Paso 5: propina.** 46000 × 15 / 100 = 690000 / 100 = **6900** ($69.00). Aquí la división es exacta; si no lo fuera, `Math.round` la lleva al centavo más cercano.

**Paso 6: total.** 46000 + 6900 = **52900** ($529.00).

**Paso 7: por persona.** 52900 / 3 = 17633.33… centavos. No existe un tercio de centavo. Con `Math.ceil` → **17634** ($176.34).

Comprobación: 3 × 17634 = 52902. Entre los tres pagan **2 centavos de más**, que es mejor que quedarse cortos. Si redondeáramos hacia abajo (17633), juntarían 52899: **faltaría 1 centavo** y la cuenta no cuadraría.

La respuesta:

```json
{
  "type": "ack",
  "requestId": "r7",
  "data": {
    "ok": true,
    "bill": {
      "id": "b-0001", "table": 6,
      "lines": [
        { "description": "Tacos al pastor (orden de 4) (sin cebolla)", "quantity": 3, "unitPrice": 9500, "amount": 28500 },
        { "description": "Agua de horchata (1 L)", "quantity": 2, "unitPrice": 4000, "amount": 8000 },
        { "description": "Tacos al pastor (orden de 4)", "quantity": 1, "unitPrice": 9500, "amount": 9500 }
      ],
      "subtotal": 46000, "tip": 6900, "total": 52900, "perPerson": 17634,
      "tipPercent": 15, "splitBetween": 3,
      "paid": false, "method": null, "createdAt": 1733700600000, "paidAt": null
    }
  }
}
```

Estos números exactos están comprobados en el smoke test (caso 26).

### 6.3 Si piden postre

El cliente pide una quesadilla más (4500). La cuenta queda **desactualizada** y `bill:paid` la rechaza. El phone manda otra vez `bill:create` con `tipPercent: 10` y `splitBetween: 2`:

| Concepto | Cálculo | Resultado |
|---|---|---|
| subtotal | 46000 + 4500 | 50500 |
| tip | 50500 × 10 / 100 | 5050 |
| total | 50500 + 5050 | 55550 |
| perPerson | 55550 / 2 | 27775 (exacto) |

El `id` sigue siendo `b-0001` (caso 27 del smoke test).

### 6.4 ¿De dónde sale el precio?

Del `MENU` **actual** (`findMenuDish(dishId).price`). Los pedidos guardan el nombre del platillo pero no su precio, así que si el precio cambiara entre el pedido y la cuenta, se cobraría el nuevo. Para un proyecto escolar es suficiente; en un restaurante real se guardaría el precio en cada pedido.

## 7. Por qué todo va en centavos

Las computadoras guardan los números con decimales en **binario**, y muchos decimales "redondos" no tienen representación exacta. Pruébalo en la consola de Node:

```js
0.1 + 0.2          // 0.30000000000000004
4.35 * 100         // 434.99999999999994   ¡convertir $4.35 a centavos falla!
(1.005).toFixed(2) // "1.00"               ¡redondea mal!
```

Con dinero eso es un problema serio:

- Una cuenta de `0.30000000000000004` no es igual a `0.3`: una comparación `===` falla.
- Sumar muchas líneas acumula errorcitos.
- El phone (Kotlin) y el servidor (JavaScript) podrían redondear distinto y mostrar totales diferentes.

**Con enteros no hay ese problema.** Un entero (hasta 2^53, unos 9 mil billones) se guarda **exacto**. `28500 + 8000 + 9500` es exactamente `46000`, siempre, en cualquier lenguaje.

Por eso:

| Dónde | Cómo |
|---|---|
| Protocolo | Todo el dinero viaja en centavos enteros (`$85.50` → `8550`) |
| Servidor | Suma, multiplica y redondea **en centavos** |
| SQLite | Columnas `INTEGER`, con `CHECK (... >= 0)` |
| Phone | Solo **al mostrar** divide entre 100: `"$%.2f".format(cents / 100.0)` |

Las únicas dos divisiones del cálculo (propina y por persona) **se redondean de inmediato** a un entero, con una regla clara (`Math.round` y `Math.ceil`). Así el resultado nunca arrastra decimales.

## 8. Tablas de SQLite

### 8.1 Una sola conexión, tablas separadas

Todo el servidor usa **un archivo** (`server/data/gastroflow.db`) y **una sola conexión** a él. La abre `src/db.ts`, y `src/index.ts` se la pasa a los dos módulos:

```ts
// src/index.ts
const db = openDatabase(DB_PATH);                       // UNA conexión
const orders = setupOrders({ db });
const billing = setupBilling(orders.service, { db });   // la MISMA
...
db.close();                                             // al apagar, al final
```

```mermaid
flowchart LR
    IDX["src/index.ts<br/>abre y cierra"] --> DBTS["src/db.ts<br/>conexión + transaction"]
    DBTS --> OREP["orders/repository.ts<br/>orders, order_items, inventory"]
    DBTS --> BREP["billing/repository.ts<br/>dining_tables, bills, ..."]
    OREP --> FILE[("gastroflow.db")]
    BREP --> FILE
```

**Compartir la conexión no es compartir las tablas.** Cada repository sigue siendo el único que escribe SQL sobre **sus** tablas: billing jamás hace un `SELECT` sobre `orders`; le pide los pedidos al `OrderService` de Gerardo. Ninguna tabla de billing tiene llave foránea hacia `orders`.

¿Por qué una sola conexión y no una por módulo?

| | Una conexión por módulo | Una conexión compartida |
|---|---|---|
| Configuración (`PRAGMA foreign_keys`, carpeta `data/`) | Repetida en cada repository | En **un** lugar: `db.ts` |
| `transaction()` | Copiada en cada repository | **Una** función |
| Transacción que abarca a los dos módulos | Imposible: son conexiones distintas | Posible: es la misma |
| Bloqueos de SQLite | Una conexión puede encontrar el archivo bloqueado por la otra (`SQLITE_BUSY`) | No hay "otra" conexión |
| Cerrar al apagar | Cada módulo cierra la suya | La cierra **quien la abrió** (`index.ts`), al final |

La regla de **quién la cierra** es importante: si `orders.stop()` cerrara la conexión, billing se quedaría usando una conexión cerrada (`statement has been finalized`). Por eso los módulos **no** la cierran; solo `index.ts` (y el smoke test, que hace lo mismo).

### 8.2 Transacciones anidadas

SQLite permite **una transacción a la vez por conexión**. Con dos conexiones eso no importaba; con una compartida sí: si una transacción de orders llamara a algo de billing que también abre una transacción, el segundo `BEGIN` fallaría con *cannot start a transaction within a transaction*.

`db.ts` lo resuelve con un contador: si ya hay una transacción abierta, la llamada interna **se une** a la de afuera en vez de abrir otra.

```ts
transaction<T>(fn: () => T): T {
  if (depth > 0) {             // ya hay una abierta: me uno a ella
    depth++;
    try { return fn(); } finally { depth--; }
  }
  connection.exec("BEGIN IMMEDIATE");
  depth = 1;
  try {
    const result = fn();
    connection.exec("COMMIT");      // solo la de AFUERA hace COMMIT...
    return result;
  } catch (error) {
    connection.exec("ROLLBACK");    // ...o ROLLBACK de TODO, también lo de adentro
    throw error;
  } finally {
    depth = 0;
  }
}
```

(El código real además rechaza callbacks `async`, igual que antes.) Hoy ningún flujo anida transacciones: `onOrderCreated` se llama **después** del `COMMIT` del pedido. El contador es una red de seguridad para el futuro. El caso 33 del smoke test lo comprueba: lo de adentro se guarda junto con lo de afuera, y un error deshace las dos cosas.

### 8.3 Las tablas de billing

```mermaid
erDiagram
    dining_tables ||--o{ table_requests : "recibe"
    dining_tables ||--o{ bills : "tiene"
    bills ||--|{ bill_lines : "tiene"
    bills ||--|{ bill_orders : "cubre"
    dining_tables {
        int number PK "1 a 8"
        int capacity "2, 4 o 6"
        text status "free, occupied, awaiting_bill"
        text waiter_id "null si esta free"
    }
    table_requests {
        int seq PK "consecutivo"
        text id UK "tr-0001"
        int table_number FK
        text kind "bill, waiter, cutlery, other"
        text note
        text waiter_id "a quien se mando"
        int created_at
    }
    accepted_tasks {
        text kind PK "order o request"
        text task_id PK "o-0007 o tr-0001"
        int table_number
        text waiter_id
        int accepted_at
    }
    bills {
        int seq PK "consecutivo"
        text id UK "b-0001"
        int table_number FK "una sola abierta por mesa"
        int subtotal "centavos"
        int tip_percent "0 a 30"
        int tip "centavos"
        int total "centavos"
        int split_between "1 a 10"
        int per_person "centavos"
        int paid "0 o 1"
        text method "cash, card o null"
        int created_at
        int paid_at "nullable"
    }
    bill_lines {
        text bill_id PK
        int position PK
        text description
        int quantity
        int unit_price "centavos"
        int amount "centavos"
    }
    bill_orders {
        text bill_id PK
        text order_id PK "pedido de Gerardo"
    }
```

| Tabla | Para qué |
|---|---|
| `dining_tables` | Las 8 mesas y su estado. Se llama así porque `tables` confunde (en SQL "table" es otra cosa) |
| `table_requests` | Cada solicitud con su id `tr-NNNN` y a qué mesero se mandó |
| `accepted_tasks` | Qué tareas aceptó cada reloj. La llave `(kind, task_id)` impide aceptar dos veces |
| `bills` | Una fila por cuenta, con sus totales |
| `bill_lines` | Las líneas agrupadas de cada cuenta |
| `bill_orders` | Qué pedidos cubre cada cuenta. Con esto se sabe cuáles están **cerrados** |

**Cinturones de seguridad en la propia base:**

- `CHECK` en dinero (`>= 0`), propina (0 a 30), división (1 a 10), capacidad (2, 4, 6) y estado.
- `CHECK ((status = 'free') = (waiter_id IS NULL))` en las mesas.
- Índice único parcial: una sola cuenta abierta por mesa.

**Arranque:** `openDatabase` crea la carpeta y activa las llaves foráneas; cada repository corre su `CREATE TABLE IF NOT EXISTS` sobre esa conexión, y si `dining_tables` está vacía, se siembran las 8 mesas libres. Para empezar limpio: `pnpm db:reset` (borra el archivo completo, también lo de billing).

## 9. Recorrido del código

### 9.1 `menu/catalog.ts`

```ts
export const MENU: readonly Dish[] = [ ... ];
const BY_ID = new Map<string, Dish>(MENU.map((dish) => [dish.id, dish]));
export function findMenuDish(dishId: string): Dish | undefined { return BY_ID.get(dishId); }
```

`readonly` evita que alguien haga `MENU.push(...)` por accidente. El `Map` encuentra un platillo por id sin recorrer la lista.

### 9.2 `billing/validation.ts`

Igual que la de Gerardo: entra `unknown`, sale un `Parsed<T>` (unión discriminada `ok: true | false`). Ejemplo:

```ts
export function parseBillCreate(data: unknown): Parsed<BillCreateInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { table, tipPercent = 0, splitBetween = 1 } = data;   // valores por defecto
  if (!isTableNumber(table)) return fail("table must be an integer greater than 0");
  if (!isIntInRange(tipPercent, 0, MAX_TIP_PERCENT)) return fail("tipPercent must be ...");
  if (!isIntInRange(splitBetween, 1, MAX_SPLIT)) return fail("splitBetween must be ...");
  return { ok: true, value: { table, tipPercent, splitBetween } };
}
```

- `= 0` en la desestructuración solo aplica si el campo **no viene** (`undefined`). Un `null` o `"10"` llegan tal cual y fallan la validación.
- Aquí solo se revisa la **forma** (entero > 0). Si la mesa **existe** lo decide el service (`NOT_FOUND`).
- `isIntInRange(10.5, 0, 30)` es `false`: una propina de 10.5 % es `INVALID_MESSAGE`.

### 9.3 `billing/calc.ts` (funciones puras)

```ts
export function groupLines(orders: readonly Order[], priceOf: PriceOf): BillLine[] {
  const groups = new Map<string, BillLine>();
  for (const order of orders) {
    for (const item of order.items) {
      const notes = item.notes?.trim() ?? "";
      const key = `${item.dishId}\u0000${notes}`;
      const line = groups.get(key);
      if (line) { line.quantity += item.quantity; line.amount = line.unitPrice * line.quantity; continue; }
      ...
    }
  }
  return [...groups.values()];
}
```

- `\u0000` es un carácter invisible que nunca aparece en un `dishId`: separa platillo y notas sin ambigüedad.
- Un `Map` **recuerda el orden de inserción**: las líneas salen en el orden en que apareció cada grupo.
- `priceOf` llega como **parámetro**: `calc.ts` no importa el menú. Por eso es fácil de probar con precios inventados.

### 9.4 `billing/repository.ts`

Mismo estilo que el de Gerardo: `str()`/`num()` revisan el tipo de cada columna en ejecución. No abre ni cierra nada: recibe la conexión compartida y su `transaction` es la de `db.ts`:

```ts
export function createBillingRepository(database: Database): BillingRepository {
  const db = database.connection;   // la MISMA que usa orders/
  db.exec(SCHEMA);                  // solo SUS tablas
  ...
  return { transaction: (fn) => database.transaction(fn), ... };
}
```

Lo nuevo:

```ts
saveBill(bill, orderIds) {
  if (selectBill.get(bill.id)) {
    updateBillRow.run(...);          // ya existe: actualiza totales
    deleteLines.run(bill.id);        // y reemplaza líneas y pedidos cubiertos
    deleteBillOrders.run(bill.id);
  } else {
    insertBillRow.run(...);
  }
  bill.lines.forEach((line, position) => insertLine.run(bill.id, position, ...));
  for (const orderId of orderIds) insertBillOrder.run(bill.id, orderId);
}
```

Siempre se llama **dentro** de `repo.transaction(...)`: si falla a la mitad, no queda una cuenta sin líneas.

### 9.5 `billing/service.ts`

```ts
function moveTable(table: Table, next: TableStatus, waiterId: string | null): Table | undefined {
  if (table.status === next) return undefined;            // nada que hacer
  if (!canTableTransition(table.status, next)) throw new Error(...);   // bug: ROLLBACK
  const updated = { ...table, status: next, waiterId: next === "free" ? null : waiterId };
  repo.updateTable(updated);
  return updated;
}
```

- Devuelve la mesa **solo si cambió**. Quien llama, **después del COMMIT**, hace `if (changed) events.onTableChanged(changed)`. Así nunca se anuncia un cambio que luego se deshizo.
- `OrdersPort` es lo único que billing necesita de pedidos (`getOrder`, `getOrdersByTable`). El `OrderService` de Gerardo cumple esa interfaz tal cual.
- Los resultados son uniones discriminadas (`BillResult`, `AcceptResult`...), como `OrderResult`.

### 9.6 `billing/handlers.ts`

Cuatro `registerHandler`, todos con los mismos cinco pasos: **rol → validar → service → `ack`/`error` → avisar**.

```ts
sendAck(ws, msg.requestId, { task: result.task });
if (!result.duplicate) {
  sendToWaiter(client.waiterId, { type: "task:accepted", data: { task: result.task } }, "phone");
}
```

### 9.7 `billing/index.ts` — `setupBilling`

```ts
export function setupBilling(orders: OrdersSource, options: BillingOptions): BillingModule {
  const repo = createBillingRepository(options.db);   // la conexión compartida
  repo.seedTablesIfEmpty(TABLE_LAYOUT);
  const service = createBillingService(repo, orders, {
    onTableChanged: (table) => broadcast("phone", { type: "table:status", data: { table } }),
  });
  registerBillingHandlers(service);
  addSyncContributor("billing", (client) => service.getSyncData(client));
  orders.onOrderCreated((order) => service.handleOrderCreated(order));
  return { service, stop() { /* la conexión la cierra index.ts */ } };
}
```

Y en `src/index.ts`:

```ts
const db = openDatabase(DB_PATH);
const orders = setupOrders({ db });
const billing = setupBilling(orders.service, { db });
```

El orden importa: primero la conexión, y billing **necesita** el service de pedidos para suscribirse.

## 10. Cómo probarlo

### 10.1 Smoke test automático

```bash
cd server
pnpm test:smoke
```

Necesitas **Node 22.13 o superior**: `node:sqlite` no existe en Node 20. Los casos 1 a 22 son los de Gerardo y siguen igual (el test ahora abre **una** conexión por arranque y se la pasa a los dos módulos, como `index.ts`). Los nuevos:

| # | Qué comprueba |
|---|---|
| 23 | El `sync` del phone trae las 8 mesas (2, 2, 4, 4, 4, 4, 6, 6); el primer pedido ocupa la mesa y un segundo mesero no la cambia |
| 24 | `table:request` llega **solo** al reloj del mesero de la mesa; `kind: "bill"` → `awaiting_bill`; mesa libre / inexistente / `kind` inválido |
| 25 | `task:accepted` avisa al phone del mismo mesero; otro mesero → `FORBIDDEN`; reenvío sin doble aviso; pedido no `ready` → `INVALID_TRANSITION` |
| 26 | Cuenta con agrupación, cancelado excluido, propina 15 % y división entre 3 (números de la sección 6) |
| 27 | `bill:create` otra vez → **mismo id** recalculado; cuenta desactualizada no se puede pagar |
| 28 | `bill:paid` libera la mesa y cierra sus pedidos; los siguientes clientes reciben `b-0002` |
| 29 | Pagar dos veces → `INVALID_TRANSITION`; cuenta inexistente → `NOT_FOUND` |
| 30 | Roles equivocados en los 4 eventos → `FORBIDDEN` |
| 31 | Propina / división fuera de rango → `INVALID_MESSAGE`; mesa 9 o sin pedidos → `NOT_FOUND` |
| 32 | **Reinicio:** mesas, cuentas, solicitudes y tareas aceptadas sobreviven; los ids continúan |
| 33 | **Conexión compartida:** una transacción anidada se une a la de afuera (se guardan y se deshacen juntas) |

### 10.2 Demostración manual en Postman

**Preparación:**

```bash
cd server
pnpm db:reset
pnpm dev
```

En Postman (**New → WebSocket**, `ws://localhost:3000`) abre **5 pestañas** y registra cada una:

**Phone 1** (mesero 1)

```json
{ "type": "register", "requestId": "r1", "data": { "role": "phone", "deviceId": "phone-1", "waiterId": "waiter-1" } }
```

**Phone 2** (mesero 2)

```json
{ "type": "register", "requestId": "r1", "data": { "role": "phone", "deviceId": "phone-2", "waiterId": "waiter-2" } }
```

**Watch 1** y **Watch 2**: igual, con `"role": "watch"`, `deviceId` `watch-1`/`watch-2` y `waiterId` `waiter-1`/`waiter-2`.

**TV**

```json
{ "type": "register", "requestId": "r1", "data": { "role": "tv", "deviceId": "tv-1" } }
```

El `sync` de los phones trae `tables` con las 8 mesas en `free`.

**Paso 1 — Phone 1 pide para la mesa 6.** Ambos phones reciben `table:status` con la mesa 6 `occupied` y `waiterId: "waiter-1"`.

```json
{
  "type": "order:new", "requestId": "r2",
  "data": {
    "clientOrderId": "demo-1", "table": 6,
    "items": [
      { "dishId": "tacos_pastor", "quantity": 2, "notes": "sin cebolla" },
      { "dishId": "agua_horchata", "quantity": 1 }
    ]
  }
}
```

**Paso 2 — Segundo pedido de la mesa 6.** No llega `table:status`: la mesa ya estaba ocupada.

```json
{
  "type": "order:new", "requestId": "r3",
  "data": {
    "clientOrderId": "demo-2", "table": 6,
    "items": [
      { "dishId": "tacos_pastor", "quantity": 1, "notes": "sin cebolla" },
      { "dishId": "tacos_pastor", "quantity": 1 },
      { "dishId": "agua_horchata", "quantity": 1 }
    ]
  }
}
```

**Paso 3 — Phone 2 pide cubiertos para la mesa 6.** Solo **Watch 1** recibe el `table:request` con `tr-0001` (la mesa es de waiter-1).

```json
{ "type": "table:request", "requestId": "r3", "data": { "table": 6, "kind": "cutlery", "note": "2 tenedores" } }
```

**Paso 4 — Watch 1 acepta.** Phone 1 recibe `task:accepted`; Phone 2 no.

```json
{ "type": "task:accepted", "requestId": "r4", "data": { "kind": "request", "id": "tr-0001" } }
```

Prueba lo mismo desde **Watch 2**: `FORBIDDEN`.

**Paso 5 — La cuenta.** Desde Phone 1. Debe dar 46000 / 6900 / 52900 / 17634, como en la sección 6. Los phones reciben `table:status` con `awaiting_bill`.

```json
{ "type": "bill:create", "requestId": "r5", "data": { "table": 6, "tipPercent": 15, "splitBetween": 3 } }
```

**Paso 6 — Recalcular.** Mándalo otra vez con `"tipPercent": 10, "splitBetween": 2`: mismo `b-0001`, total 50600.

**Paso 7 — Pagar.**

```json
{ "type": "bill:paid", "requestId": "r7", "data": { "billId": "b-0001", "method": "card" } }
```

`ack` con `paid: true`; los phones reciben `table:status` con la mesa 6 `free` y `waiterId: null`. Mándalo de nuevo: `INVALID_TRANSITION`.

**Paso 8 — Persistencia.** `Ctrl+C` y `pnpm dev` (sin `db:reset`). Registra un phone: el `sync` trae las mesas como las dejaste. Un `bill:create` en la mesa 6 da `NOT_FOUND`: sus pedidos ya están pagados.

## 11. Errores comunes

| Síntoma | Causa probable | Solución |
|---|---|---|
| `No such built-in module: node:sqlite` | Estás en Node 20 | Instala Node 22.13+ (`nvm install 22`, `nvm use 22`) |
| `FORBIDDEN` en `bill:create` | La pestaña está registrada como `watch` o `tv` | Solo un `phone` crea y cobra cuentas |
| `FORBIDDEN` en `task:accepted` | El reloj es de otro mesero, o la pestaña es un phone | Usa el reloj del mesero de la mesa (o del pedido) |
| `INVALID_TRANSITION` en `table:request` | La mesa está `free`: no hay mesero a quien avisar | Primero manda un `order:new` a esa mesa |
| `INVALID_TRANSITION` en `task:accepted` de un pedido | El pedido aún no está `ready` | La TV debe pasarlo a `ready` primero |
| `INVALID_TRANSITION: ... is outdated` en `bill:paid` | Llegó o se canceló un pedido después de `bill:create` | Manda `bill:create` otra vez y paga esa |
| `NOT_FOUND: Table 6 has no orders to bill` | Todos sus pedidos están cancelados o ya pagados | Es correcto: la mesa no debe nada |
| `INVALID_MESSAGE` con `tipPercent` | Fuera de 0–30, decimal (`10.5`) o como texto (`"10"`) | Manda un entero |
| `perPerson × splitBetween` no da el `total` exacto | Es a propósito: se redondea hacia arriba | Pueden sobrar hasta `splitBetween − 1` centavos, nunca faltar |
| Una mesa sale `free` pero tiene pedidos de antes | La base se creó antes de billing (pedidos viejos sin mesa ocupada) | `pnpm db:reset` después de actualizar |
| `database is not open` o `statement has been finalized` | Algún módulo cerró la conexión compartida, o se usó después de `db.close()` | Solo quien la abre la cierra (`index.ts`), y al final |
| `cannot start a transaction within a transaction` | Se abrió un `BEGIN` a mano, fuera de `db.transaction` | Usa siempre `repo.transaction(...)`: se une a la de afuera |
| `table:status` no llega al reloj | Es solo para phones | El reloj recibe `table:request` y `order:ready` |

## 12. Qué sigue: las apps de phone y reloj

**Phone** (`register` como `phone`) → `sync` con `orders`, `menu` y **`tables`**.

| Evento | Dirección | Qué hace el phone |
|---|---|---|
| `sync` | Server → Phone | Pinta el plano de mesas (color por `status`) y el menú |
| `table:status` | Server → Phone | **Reemplaza** esa mesa en su lista |
| `task:accepted` | Server → Phone | Marca la solicitud o el pedido como "en camino" |
| `table:request` | Phone → Server | Botones "cuenta / mesero / cubiertos / otro" en cada mesa ocupada |
| `bill:create` | Phone → Server | Pantalla de cuenta: selector de propina (0–30 %) y personas (1–10) |
| `bill:paid` | Phone → Server | Botones "efectivo / tarjeta". Si responde *outdated*, vuelve a pedir la cuenta |

**Reloj** (`register` como `watch`):

| Evento | Dirección | Qué hace el reloj |
|---|---|---|
| `order:ready` | Server → Watch | Vibra y muestra "Mesa 4: 2× Tacos..." |
| `table:request` | Server → Watch | Vibra y muestra "Mesa 6 pide cubiertos" |
| `task:accepted` | Watch → Server | Botón "Voy" (`kind` `order` o `request`) |
| `delivery:confirmed` | Watch → Server | Botón "Entregado" |

Recuerda: el dinero llega en centavos; **divide entre 100 solo al mostrarlo**.
