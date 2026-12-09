#!/usr/bin/env node
/**
 * GastroFlow demo client: plays the PHONE and the TV against the real server, so the watch can be
 * tested with a single emulator. No dependencies: Node 22+ has WebSocket built in.
 *
 *   node demo.mjs full [table]                    phone orders → TV readies it → waits for the WATCH
 *                                                 to accept and deliver → phone charges the bill
 *   node demo.mjs order [table]                   one order, straight to "ready" (the watch buzzes)
 *   node demo.mjs request [table] [kind] [note]   kind: bill | waiter | cutlery | other
 *   node demo.mjs pay [table]                     bill:create (10 %, 2 people) + bill:paid in cash
 *
 * Server: GASTROFLOW_URL (default ws://localhost:3000). Waiter: GASTROFLOW_WAITER (default waiter-1).
 */

const URL = process.env.GASTROFLOW_URL ?? "ws://localhost:3000";
const WAITER = process.env.GASTROFLOW_WAITER ?? "waiter-1";
const WAIT_FOR_WATCH_MS = 10 * 60_000;

const t0 = Date.now();
const log = (who, text) =>
  console.log(`${((Date.now() - t0) / 1000).toFixed(1).padStart(6)} s  ${who.padEnd(6)} ${text}`);

class Client {
  constructor(role, deviceId, waiterId) {
    Object.assign(this, { role, deviceId, waiterId, seq: 0, pending: new Map(), listeners: new Set() });
  }

  /** Opens the socket, registers, and resolves with the sync. */
  connect() {
    return new Promise((resolve, reject) => {
      this.ws = new WebSocket(URL);
      this.ws.onerror = () => reject(new Error(`No server at ${URL}. Start it with: cd server && pnpm dev`));
      this.ws.onmessage = (event) => this.#handle(JSON.parse(event.data));
      this.ws.onopen = () => {
        const data = { role: this.role, deviceId: this.deviceId };
        if (this.waiterId) data.waiterId = this.waiterId;
        this.#send("register", data).then(resolve, reject);
      };
    });
  }

  /** Sends a request and resolves with the ack's data (rejects with the server's error). */
  request(type, data) {
    return this.#send(type, data);
  }

  /** Resolves with the first pushed message of [type] whose data passes [test]. */
  waitFor(type, test = () => true, timeoutMs = WAIT_FOR_WATCH_MS) {
    return new Promise((resolve, reject) => {
      const listener = (msg) => {
        if (msg.type !== type || !test(msg.data)) return;
        clearTimeout(timer);
        this.listeners.delete(listener);
        resolve(msg.data);
      };
      const timer = setTimeout(() => {
        this.listeners.delete(listener);
        reject(new Error(`Timed out waiting for ${type}`));
      }, timeoutMs);
      this.listeners.add(listener);
    });
  }

  close() {
    this.ws?.close();
  }

  #send(type, data) {
    const requestId = `${this.role}-${++this.seq}`;
    return new Promise((resolve, reject) => {
      this.pending.set(requestId, { resolve, reject });
      this.ws.send(JSON.stringify({ type, requestId, data }));
    });
  }

  #handle(msg) {
    const waiting = msg.requestId && this.pending.get(msg.requestId);
    if (waiting) {
      this.pending.delete(msg.requestId);
      if (msg.type === "error") waiting.reject(new Error(`${msg.data.code}: ${msg.data.message}`));
      else waiting.resolve(msg.data);
      return;
    }
    for (const listener of [...this.listeners]) listener(msg);
  }
}

async function connectPhone() {
  const phone = new Client("phone", "demo-phone", WAITER);
  phone.menu = (await phone.connect()).menu ?? [];
  log("phone", `registered as ${WAITER}`);
  return phone;
}

async function connectTv() {
  const tv = new Client("tv", "demo-tv");
  await tv.connect();
  log("tv", "registered");
  return tv;
}

/** Two dishes that are still available: tacos and horchata when there is stock, else the next ones. */
function pickItems(menu) {
  const available = menu.filter((dish) => dish.available);
  const food = available.find((d) => d.id === "tacos_pastor") ?? available.find((d) => d.category !== "drinks");
  const drink = available.find((d) => d.id === "agua_horchata") ?? available.find((d) => d.category === "drinks");
  const items = [];
  if (food) items.push({ dishId: food.id, quantity: 1, notes: "sin cebolla", name: food.name });
  if (drink) items.push({ dishId: drink.id, quantity: 1, name: drink.name });
  if (items.length === 0) throw new Error("Nothing is available: restart the server with a clean database (pnpm db:reset)");
  return items;
}

/** The phone orders for [table]; the TV moves it to preparing and then to ready. */
async function orderToReady(phone, tv, table) {
  const picked = pickItems(phone.menu);
  const items = picked.map(({ name, ...item }) => item);
  const summary = picked.map((item) => `${item.quantity}× ${item.name}`).join(", ");
  const clientOrderId = `demo-phone-${Date.now()}-1`;
  const { order } = await phone.request("order:new", { clientOrderId, table, priority: "normal", items });
  log("phone", `order:new → ${order.id} for table ${table} (${summary})`);
  await tv.request("order:status", { orderId: order.id, status: "preparing" });
  log("tv", `${order.id} → preparing`);
  await tv.request("order:status", { orderId: order.id, status: "ready" });
  log("tv", `${order.id} → ready   ⇒ the watch of ${WAITER} gets order:ready and buzzes`);
  return order;
}

async function pay(phone, table) {
  const { bill } = await phone.request("bill:create", { table, tipPercent: 10, splitBetween: 2 });
  const money = (cents) => `$${(cents / 100).toFixed(2)}`;
  log("phone", `bill:create → ${bill.id}: total ${money(bill.total)}, ${money(bill.perPerson)} each`);
  const freed = phone.waitFor("table:status", (d) => d.table.number === table && d.table.status === "free", 5000);
  await phone.request("bill:paid", { billId: bill.id, method: "cash" });
  await freed;
  log("phone", `bill:paid in cash → table ${table} is free again`);
}

async function main() {
  const [mode = "full", tableArg = "4", ...rest] = process.argv.slice(2);
  const table = Number(tableArg);

  if (mode === "request") {
    const [kind = "bill", ...note] = rest;
    const phone = await connectPhone();
    const { tableRequest } = await phone.request("table:request", { table, kind, note: note.join(" ") });
    log("phone", `table:request ${kind} for table ${table} → ${tableRequest.tableRequestId}   ⇒ the watch buzzes`);
    phone.close();
    return;
  }

  if (mode === "pay") {
    const phone = await connectPhone();
    await pay(phone, table);
    phone.close();
    return;
  }

  const phone = await connectPhone();
  const tv = await connectTv();
  const order = await orderToReady(phone, tv, table);
  if (mode === "order") {
    phone.close();
    tv.close();
    return;
  }

  log("phone", "waiting for the WATCH: open the task and tap “Aceptar” …");
  const accepted = await phone.waitFor("task:accepted", (d) => d.task.id === order.id);
  log("phone", `task:accepted ← ${accepted.task.id} (the waiter is on the way)`);
  log("phone", "waiting for the WATCH: “Confirmar entrega” …");
  const delivered = await phone.waitFor(
    "order:status",
    (d) => d.order.id === order.id && d.order.status === "delivered",
  );
  log("phone", `order:status ← ${delivered.order.id} delivered`);
  await pay(phone, table);
  log("demo", "complete: phone → server → TV → server → watch → server → phone");
  phone.close();
  tv.close();
}

main().catch((error) => {
  console.error(`\n✗ ${error.message}`);
  process.exit(1);
});
