# Paso 2 — El servidor WebSocket base

Guía para entender cómo funciona `server/src/ws/server.ts`

---

## 1. Panorama

GastroFlow tiene tres tipos de dispositivos que necesitan **hablar en tiempo real**:

- **TV** (cocina): ve los pedidos nuevos y los mueve de estado.
- **Phone** (mesero): levanta pedidos y cuentas.
- **Watch** (mesero): recibe avisos como "pedido listo".

Ninguno habla directamente con otro. **Todos hablan con el servidor**, y el servidor decide a quién reenviar cada mensaje. Este paso construye justo eso: la "central telefónica" que sabe **quién está conectado** y **sabe mandarle mensajes a quien corresponda**.

```mermaid
flowchart TB
    S(("Servidor<br/>WebSocket :3000"))
    TV1["TV cocina<br/>tv-1"]
    TV2["TV cocina<br/>tv-2"]
    PH["Phone<br/>phone-1 / waiter-1"]
    W1["Watch<br/>watch-1 / waiter-1"]
    W2["Watch<br/>watch-2 / waiter-2"]
    TV1 <--> S
    TV2 <--> S
    PH <--> S
    W1 <--> S
    W2 <--> S
```

**Qué hace este paso (y qué no):**

| Sí hace | Todavía no hace |
|---|---|
| Aceptar conexiones | Crear pedidos (`order:new`, paso 3) |
| Validar mensajes y responder errores | Validar transiciones de estado |
| Registrar quién es cada dispositivo (`register`) | Inventario, cuentas, mesas |
| Responder `sync` con el estado inicial | Mandar pedidos reales (`orders` va vacío) |
| Mandar a todos los de un rol o al reloj de un mesero | |

> Piensa en este paso como **el sistema de cableado** del restaurante. Aún no pasa ningún pedido por los cables, pero ya están instalados y probados.

---

## 2. Qué es un WebSocket (vs HTTP)

**HTTP** funciona como una carta: el cliente pregunta, el servidor responde, y la conversación termina. Si el servidor quiere avisarle algo al cliente por su cuenta ("¡el pedido está listo!"), **no puede**: tendría que esperar a que el cliente vuelva a preguntar.

**WebSocket** funciona como una llamada telefónica: se hace **un solo** "marcado" (el *handshake*), la línea queda abierta, y **ambos lados pueden hablar cuando quieran** hasta que alguien cuelga.

| | HTTP | WebSocket |
|---|---|---|
| Quién inicia cada mensaje | Siempre el cliente | Cliente **o** servidor |
| Conexión | Se cierra tras cada respuesta | Se mantiene abierta |
| Ideal para | Páginas, APIs | Chat, notificaciones, tiempo real |
| URL | `http://...` | `ws://...` |

Esto es lo que necesita GastroFlow: la cocina marca "ready" y el reloj del mesero debe vibrar **sin que nadie pregunte**.

```mermaid
sequenceDiagram
    participant C as Cliente (phone)
    participant S as Servidor
    C->>S: HTTP GET con "Upgrade: websocket"
    S-->>C: 101 Switching Protocols
    Note over C,S: Handshake completado, conexión ABIERTA
    C->>S: {"type":"register", ...}
    S-->>C: {"type":"sync", ...}
    S-->>C: {"type":"order:ready", ...} (el servidor habla solo)
    C->>S: {"type":"task:accepted", ...}
    C->>S: close
    S-->>C: close
    Note over C,S: Conexión CERRADA
```

Detalles útiles:

- El *handshake* **empieza como una petición HTTP normal** que pide "cambiar de protocolo". Por eso `ws://` usa el mismo puerto que usaría HTTP.
- Cada conexión es un objeto distinto en el servidor (en la librería `ws`, un `WebSocket`). **Ese objeto es la "línea telefónica" de ese dispositivo.** Para mandarle algo a alguien hay que tener su objeto.
- Un WebSocket manda **texto** (o binario). Nosotros mandamos siempre **texto JSON**, como define `PROTOCOL.md`.

---

## 3. El mapa de clientes

### El problema

Cuando un socket se conecta, el servidor solo tiene una línea abierta. **No sabe si es una TV, un phone o un reloj.** Y cuando la cocina marque "ready", el servidor necesita encontrar *el reloj del mesero waiter-1* entre todas las conexiones.

### La solución: un `Map`

```ts
const clients = new Map<WebSocket, Client>();
```

Es una tabla donde la **llave** es el socket y el **valor** son los datos que el dispositivo declaró al registrarse:

```mermaid
flowchart LR
    H["clients : Map de socket a Client"]:::title
    A["socket A"] --> AV["role: tv  |  deviceId: tv-1  |  waiterId: (ninguno)"]
    B["socket B"] --> BV["role: phone  |  deviceId: phone-1  |  waiterId: waiter-1"]
    C["socket C"] --> CV["role: watch  |  deviceId: watch-1  |  waiterId: waiter-1"]
    D["socket D"] --> DV["role: watch  |  deviceId: watch-2  |  waiterId: waiter-2"]
    X["socket E<br/>conectado pero SIN registrar"]:::ghost -. "no está en el mapa" .-> N["(sin entrada)"]:::ghost
    classDef title fill:#e8590c,color:#fff,stroke:#e8590c
    classDef ghost fill:#f1f3f5,stroke:#adb5bd,stroke-dasharray:4 3,color:#495057
```

### ¿Por qué `Map` y no un arreglo?

| Necesidad | Con `Map` | Con arreglo |
|---|---|---|
| "¿Este socket está registrado?" | `clients.has(ws)` — directo | Recorrer buscando |
| Registrarse dos veces sin duplicar | `clients.set(ws, ...)` **reemplaza** | Hay que buscar y reemplazar a mano |
| Quitar al desconectarse | `clients.delete(ws)` | Buscar índice y `splice` |
| Recorrer todos | `for (const [ws, client] of clients)` | Igual |

Además, un `Map` acepta **objetos como llave** (el socket); un objeto `{}` normal solo acepta texto como llave.

**Los sockets conectados pero sin registrar no están en el mapa.** Por eso `clients.has(ws)` sirve como pregunta "¿ya se registró?".

---

## 4. Vida de un mensaje

Cada vez que llega texto por un socket, el servidor ejecuta este recorrido:

```mermaid
flowchart TD
    A["Llega texto crudo"] --> B["parse(raw)"]
    B --> C{"¿Es JSON válido con<br/>type string y data objeto?"}
    C -- No --> E1["sendError INVALID_MESSAGE"]
    C -- Sí --> D{"¿type === register?"}
    D -- Sí --> F{"¿data de register válida?"}
    F -- No --> E1
    F -- Sí --> G["clients.set(ws, datos)<br/>responder sync"]
    D -- No --> H{"¿clients.has(ws)?"}
    H -- No --> E2["sendError NOT_REGISTERED"]
    H -- Sí --> I["Acción del evento<br/>(pasos 3 a 7)"]
```

El **orden** importa:

1. Primero se valida que el mensaje tenga forma de mensaje. Si no, nada más tiene sentido.
2. `register` se atiende **antes** de revisar si el socket está registrado (si no, nadie podría registrarse nunca: sería el huevo y la gallina).
3. Cualquier otro evento exige estar registrado.

---

## 5. Registro y `sync`

El `requestId` es la **etiqueta** que el cliente pone para reconocer la respuesta. Si el teléfono manda tres mensajes seguidos, la respuesta con `requestId: "r1"` es la del primero.

```mermaid
sequenceDiagram
    participant P as Phone (Kotlin)
    participant S as Servidor
    P->>S: {"type":"register","requestId":"r1","data":{"role":"phone","deviceId":"phone-1","waiterId":"waiter-1"}}
    Note over S: Valida role, deviceId y waiterId
    Note over S: clients.set(socket, {role, deviceId, waiterId})
    S-->>P: {"type":"sync","requestId":"r1","data":{"orders":[],"tables":[],"menu":[...]}}
    Note over P: Ya puede pintar el menú
    P->>S: {"type":"register","requestId":"r2","data":{... otro deviceId ...}}
    Note over S: Mismo socket: se ACTUALIZAN sus datos, no se duplica
    S-->>P: {"type":"sync","requestId":"r2", ...}
```

**Reglas de validación de `register`:**

| Campo | Regla |
|---|---|
| `role` | Debe ser `"phone"`, `"watch"` o `"tv"` |
| `deviceId` | Texto no vacío |
| `waiterId` | **Obligatorio** si el rol es `phone` o `watch`; la TV no lo manda |

Si algo falla → `error` con código `INVALID_MESSAGE` (y el mismo `requestId` si venía uno).

**El `sync`** existe para que una pantalla recién conectada **no arranque vacía**. Por ahora `orders` y `tables` van vacíos (aún no existen pedidos ni mesas); el `menu` solo se manda al **phone**, porque es quien lo necesita para armar pedidos.

---

## 6. `broadcast` vs `sendToWaiter`

Hay dos formas de repartir un mensaje:

- **`broadcast(role, msg)`**: a **todos** los dispositivos de un rol. Ejemplo: un pedido nuevo debe llegar a todas las TVs.
- **`sendToWaiter(waiterId, msg)`**: **solo a los relojes** de un mesero. Ejemplo: `order:ready` solo debe vibrar en el reloj de quien levantó ese pedido.

**Caso 1: `broadcast("tv", msg)`**

```mermaid
flowchart LR
    S1(("Servidor")) ==> T1["TV tv-1 ✔ recibe"]
    S1 ==> T2["TV tv-2 ✔ recibe"]
    S1 -.-> P1["Phone ✘"]
    S1 -.-> W1["Watch ✘"]
```

**Caso 2: `sendToWaiter("waiter-1", msg)`**

```mermaid
flowchart LR
    S2(("Servidor")) ==> WA["Watch de waiter-1 ✔ recibe"]
    S2 -.-> WB["Watch de waiter-2 ✘"]
    S2 -.-> P2["Phone de waiter-1 ✘<br/>(solo watches)"]
    S2 -.-> T3["TV ✘"]
```

> Ojo: `sendToWaiter` manda solo a los **`watch`**, no al `phone` del mismo mesero, tal como pediste. Si más adelante el phone necesita un aviso, se usa `broadcast("phone", ...)` o se agrega otra función.

---

## 7. Recorrido del código

Archivo: `server/src/ws/server.ts`.

### 7.1 Tipos y mapa

```ts
interface Client {
  role: Role;
  deviceId: string;
  waiterId?: string;
}

const ROLES: readonly Role[] = ["phone", "watch", "tv"];
export const clients = new Map<WebSocket, Client>();
```

- `waiterId?` — el `?` significa **opcional**: puede no existir (la TV no lo tiene).
- `readonly Role[]` — un arreglo que no se puede modificar; lo usamos para comprobar que un texto sea un rol válido.
- `clients` se **exporta** solo para que el smoke test pueda comprobar que, al cerrar un socket, desaparece del mapa.

### 7.2 Los genéricos: `Message<T>`

En `types/index.ts`:

```ts
export interface Message<T = unknown> {
  type: string;
  requestId?: string;
  data: T;
}
```

Un **genérico** es un "hueco" en un tipo que se rellena después. Piensa en una caja: `Caja<Manzanas>` o `Caja<Libros>` tienen la misma estructura, pero distinto contenido.

Aquí, **todos los mensajes tienen la misma estructura** (`type`, `requestId`, `data`), pero **`data` cambia según el evento**:

```ts
Message<RegisterData>   // data = { role, deviceId, waiterId? }
Message<{ code: ErrorCode; message: string }>   // un error
Message                 // = Message<unknown>, data de forma desconocida
```

- `<T = unknown>` — la `T` es el hueco; `= unknown` es su **valor por defecto** si no escribes nada. Por eso `Message` a secas equivale a `Message<unknown>`.
- `unknown` significa "no sé qué es". TypeScript **te obliga a revisar** su forma antes de usarlo (a diferencia de `any`, que desactiva la revisión). Eso es lo que nos protege de datos malformados que lleguen por la red.

### 7.3 `send`

```ts
export function send(ws: WebSocket, message: Message): void {
  if (ws.readyState !== WebSocket.OPEN) return;
  ws.send(JSON.stringify(message));
}
```

- `ws.readyState` indica en qué etapa está la conexión: `CONNECTING` (0), `OPEN` (1), `CLOSING` (2), `CLOSED` (3). **Solo se puede mandar en `OPEN`.** Si intentas mandar en otro estado, `ws` lanza un error o el mensaje se pierde. Un reloj que se quedó sin batería puede tener un socket "muerto" que todavía está en el mapa unos instantes; esta línea evita que eso tire al servidor.
- `JSON.stringify` convierte el objeto en texto, que es lo que viaja por el WebSocket.

### 7.4 `sendError`

```ts
export function sendError(ws, code: ErrorCode, message: string, requestId?: string): void {
  const reply: Message<{ code: ErrorCode; message: string }> = {
    type: "error",
    data: { code, message },
  };
  if (requestId !== undefined) reply.requestId = requestId;
  send(ws, reply);
}
```

- Construye el formato exacto de `PROTOCOL.md` §2.
- `ErrorCode` es una **unión de textos** (`"INVALID_MESSAGE" | "NOT_REGISTERED" | ...`): TypeScript no te deja escribir un código que no exista (un typo como `"INVALID_MESAGE"` no compila).
- El `if` evita poner `requestId: undefined` en el objeto cuando no hay uno. (El tsconfig es estricto y además así el JSON queda limpio.)

### 7.5 `broadcast` y `sendToWaiter`

```ts
export function broadcast(role: Role, message: Message): void {
  for (const [ws, client] of clients) {
    if (client.role === role) send(ws, message);
  }
}

export function sendToWaiter(waiterId: string, message: Message): void {
  for (const [ws, client] of clients) {
    if (client.role === "watch" && client.waiterId === waiterId) {
      send(ws, message);
    }
  }
}
```

- `for (const [ws, client] of clients)` — recorrer un `Map` da pares `[llave, valor]`; con `[ws, client]` los desarmamos en dos variables (*destructuring*).
- Ambas **filtran y reutilizan `send`**, así la regla de `readyState` vive en un solo lugar.

### 7.6 `parse`

```ts
function parse(raw: string): Message | null {
  let json: unknown;
  try {
    json = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isObject(json)) return null;
  if (typeof json.type !== "string") return null;
  if (!isObject(json.data)) return null;

  const message: Message = { type: json.type, data: json.data };
  if (typeof json.requestId === "string") message.requestId = json.requestId;
  return message;
}
```

- **`try/catch`**: `JSON.parse("hola")` **lanza una excepción**. Sin `try/catch`, un solo texto basura tumbaría al servidor entero y se caerían TV, phone y reloj. Con `catch` devolvemos `null` y seguimos vivos.
- `let json: unknown;` — se declara **fuera** del `try` para poder usarlo después. `unknown` porque no sabemos qué trae.
- `isObject` (función auxiliar) es un **type guard**: devuelve `value is Record<string, unknown>`, que le dice a TypeScript "si esto devolvió `true`, trátalo como objeto". Excluye `null` y arreglos, porque en JavaScript `typeof null === "object"` (¡una rareza histórica!).
- Valida **lo que pediste**: `type` es string y `data` es objeto. `requestId` solo se copia si es string.
- Devuelve `Message | null`: el que llama **tiene que** revisar el `null` (TypeScript lo obliga).

### 7.7 `parseRegister`

```ts
function parseRegister(data: unknown): RegisterData | null {
  if (!isObject(data)) return null;
  const { role, deviceId, waiterId } = data;

  if (typeof role !== "string" || !ROLES.includes(role as Role)) return null;
  if (typeof deviceId !== "string" || deviceId.trim() === "") return null;

  const needsWaiter = role === "phone" || role === "watch";
  if (needsWaiter && (typeof waiterId !== "string" || waiterId.trim() === "")) {
    return null;
  }
  ...
}
```

- `role as Role` — un *cast*: le decimos a TypeScript "confía en mí, ya sé que es un `Role`". Se usa **solo** porque `includes` no estrecha el tipo por sí solo; justo antes ya comprobamos que sea `string`.
- `.trim() === ""` — rechaza también textos de solo espacios (`"   "`).
- Devuelve `null` si algo falla; el que llama responde `INVALID_MESSAGE`.

### 7.8 `handleRegister`

```ts
clients.set(ws, reg);   // si ws ya estaba, se REEMPLAZA

const data = {
  orders: [],
  tables: [],
  ...(reg.role === "phone" ? { menu: MENU } : {}),
};
```

- **Doble registro:** `Map.set` con una llave existente solo reemplaza el valor. No hay que hacer nada especial para "no duplicar".
- `...(condición ? { menu: MENU } : {})` — *spread* condicional: si es phone, agrega la propiedad `menu`; si no, esparce un objeto vacío (no agrega nada). Así a la TV **no** le llega ni siquiera `menu: undefined`.
- El `sync` copia el `requestId` del `register` original.

### 7.9 `startServer`

```ts
export function startServer(port: number): WebSocketServer {
  const wss = new WebSocketServer({ port });

  wss.on("connection", (ws) => {
    ws.on("message", (raw) => { ... });
    ws.on("close", () => { clients.delete(ws); });
  });
  return wss;
}
```

- `new WebSocketServer({ port })` abre el puerto y espera conexiones.
- **Eventos:** `wss.on("connection", ...)` se ejecuta por **cada** dispositivo que se conecta, y recibe su `ws`. Dentro, registramos qué hacer cuando ese `ws` manda un mensaje (`"message"`) o se cierra (`"close"`).
- `raw.toString()` — `ws` entrega el mensaje como `Buffer` (bytes); `toString()` lo convierte a texto.
- **Closures:** las funciones de `"message"` y `"close"` "recuerdan" el `ws` de su conexión. Por eso cada socket tiene su propio manejo sin mezclar datos.
- Devuelve el `WebSocketServer` para que el smoke test pueda cerrarlo (`wss.close()`) al terminar.

### 7.10 `src/index.ts`

```ts
import { startServer } from "@/ws/server";

startServer(3000);
```

`@/` es un alias definido en `tsconfig.json` (`"@/*": ["./src/*"]`) que apunta a `src/`; `tsx` lo entiende.

---

## 8. Cómo probarlo

### 8.1 Prueba automática (smoke test)

Desde `server/`:

```bash
pnpm test:smoke
```

El script levanta el servidor en el puerto **3999**, abre sockets reales con la librería `ws` y revisa 8 casos. Resultado esperado:

```text
✅ 1. Non-JSON text -> INVALID_MESSAGE
✅ 2. Message before register -> NOT_REGISTERED
✅ 3. register TV -> sync without menu, same requestId
✅ 4. register phone -> sync with menu
✅ 5. register watch without waiterId -> INVALID_MESSAGE
✅ 6. broadcast('tv') reaches both TVs and not the phone
✅ 7. sendToWaiter('waiter-1') reaches only that watch
✅ 8. Closing a socket removes it from the map
```

Si alguno falla, imprime ❌ con el motivo y el comando termina con código 1.

### 8.2 A mano con Postman

1. Arranca el servidor: `pnpm dev` (verás `GastroFlow listening on ws://localhost:3000`).
2. En Postman: **New → WebSocket** (no HTTP). URL: `ws://localhost:3000`. Clic en **Connect**.
3. Escribe los mensajes en el campo **Message** (formato **Text**, no JSON-with-schema) y presiona **Send**.

**Prueba A — texto basura** (debe dar `INVALID_MESSAGE`):

```text
hola
```

**Prueba B — mensaje sin registrarse** (debe dar `NOT_REGISTERED`):

```json
{ "type": "order:new", "requestId": "x1", "data": {} }
```

**Prueba C — registrar un phone** (debe responder `sync` con `menu`):

```json
{
  "type": "register",
  "requestId": "r1",
  "data": { "role": "phone", "deviceId": "phone-1", "waiterId": "waiter-1" }
}
```

**Prueba D — registrar una TV** (`sync` sin `menu`):

```json
{
  "type": "register",
  "requestId": "r2",
  "data": { "role": "tv", "deviceId": "tv-1" }
}
```

**Prueba E — watch sin `waiterId`** (debe dar `INVALID_MESSAGE`):

```json
{
  "type": "register",
  "requestId": "r3",
  "data": { "role": "watch", "deviceId": "watch-1" }
}
```

**Prueba F — doble registro:** en la misma pestaña, registra primero la Prueba C y luego la D. El servidor no se queja; solo actualiza los datos de esa conexión (en la consola del servidor verás dos líneas `registered`).

> Para probar `broadcast` o `sendToWaiter` con Postman necesitarías varias pestañas conectadas **y** un evento que los dispare, lo cual llega en el paso 3. Por eso esos dos casos se prueban hoy desde el smoke test, llamando las funciones directamente.

---

## 9. Errores comunes

| Síntoma | Causa probable | Solución |
|---|---|---|
| `EADDRINUSE: address already in use :::3000` | Ya hay otro servidor corriendo en el puerto 3000 (otra terminal o `tsx watch`) | Cierra la otra terminal, o cambia el puerto en `index.ts` |
| Postman responde `INVALID_MESSAGE` con un JSON que "se ve bien" | `data` falta o no es un objeto (por ejemplo `"data": "hola"` o un arreglo) | El protocolo exige que `data` sea un objeto; usa `{}` aunque no lleve nada |
| `INVALID_MESSAGE` al registrar un phone | Falta `waiterId` o `role` mal escrito (`"Phone"`, `"tv "`) | Los valores son **exactos**, en minúscula (`snake_case`) |
| `NOT_REGISTERED` aunque ya mandaste `register` | Reconectaste (Postman abrió otro socket) y el registro era del socket anterior | Cada conexión se registra por separado: manda `register` después de cada **Connect** |
| La app Android no conecta (emulador) | Usa `localhost`, que dentro del emulador es el propio emulador | Usa `ws://10.0.2.2:3000` |
| El celular físico no conecta | IP incorrecta o firewall de Windows | Usa la IP de `ipconfig` y permite Node en el firewall; ambos en la misma red Wi-Fi |
| `Cannot find module '@/types'` al correr | Ejecutaste `tsx` desde otra carpeta | Corre siempre desde `server/` (ahí está el `tsconfig.json` con el alias) |
| `pnpm check` marca `'x' is declared but never used` | `noUnusedLocals`/`noUnusedParameters` son estrictos | Borra la variable o usa `_` al inicio del nombre en parámetros |
| Cambias código y no se nota | `pnpm dev` usa `tsx watch`; con `pnpm start`/`tsx` normal no recarga | Usa `pnpm dev` mientras desarrollas |

---

## 10. Qué sigue: conexión con `order:new` (paso 3)

Hoy, dentro de `ws.on("message")`, después de pasar las dos barreras (¿mensaje válido? ¿registrado?), solo hay un comentario:

```ts
// order:new, order:status, ... will be wired here in steps 3 to 7.
```

Ese es **el punto de conexión**. En el paso 3, ahí se agregará algo así (esquema, no código final):

```ts
switch (msg.type) {
  case "order:new":
    handleOrderNew(ws, msg);   // valida, descuenta inventario, crea el Order
    break;
}
```

Y `handleOrderNew` usará justo lo construido hoy:

```mermaid
sequenceDiagram
    participant P as Phone
    participant S as Servidor
    participant T as TVs
    P->>S: order:new (requestId r2)
    Note over S: Ya registrado ✔ (barrera de hoy)
    Note over S: Valida platillos, inventario, crea Order
    S-->>P: ack con data.order (mismo requestId, usa send)
    S->>T: order:new con el Order (usa broadcast("tv", ...))
```

- La respuesta al phone usa **`send`** (con el `requestId` del phone).
- El aviso a la cocina usa **`broadcast("tv", ...)`**.
- Los errores (`OUT_OF_STOCK`, `NOT_FOUND`) usan **`sendError`** — los códigos ya están en `ErrorCode`.
- Más adelante, `order:ready` usará **`sendToWaiter(order.waiterId, ...)`**. Para eso el pedido guardará el `waiterId` del phone, que sale de `clients.get(ws)`.

Todo lo de hoy es la base: **registro, validación, y repartidores de mensajes**. Del paso 3 en adelante solo se agregan *eventos* encima.
