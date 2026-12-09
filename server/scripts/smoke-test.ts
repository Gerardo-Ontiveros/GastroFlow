import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { WebSocket, type WebSocketServer } from "ws";
import { inventory as INITIAL_STOCK } from "@/orders/model";
import { setupOrders, type OrdersModule, type OrdersOptions } from "@/orders";
import { broadcast, getClientCount, sendToWaiter, startServer } from "@/ws/server";
import type { Dish, Message, Order, Role } from "@/types";

const PORT = 3999;
const URL = `ws://localhost:${PORT}`;

// Hide the server's own "[ws] ..." logs so the test output stays readable.
const log = console.log.bind(console);
console.log = (...args: unknown[]) => {
  if (typeof args[0] === "string" && args[0].startsWith("[ws]")) return;
  log(...args);
};

// ===== Helpers =====

interface Conn {
  ws: WebSocket;
  received: Message[];
}

interface SyncPayload {
  orders: Order[];
  tables: unknown[];
  menu?: Dish[];
}

const sleep = (ms: number) => new Promise<void>((r) => setTimeout(r, ms));
const assert = (condition: boolean, message: string): void => {
  if (!condition) throw new Error(message);
};
const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);

/** Polls until `fn` returns something (not undefined). */
async function waitFor<T>(fn: () => T | undefined, timeoutMs = 2000): Promise<T> {
  const start = Date.now();
  for (;;) {
    const value = fn();
    if (value !== undefined) return value;
    if (Date.now() - start > timeoutMs) throw new Error("timeout waiting for a message");
    await sleep(10);
  }
}

const errorCode = (m: Message): unknown => (m.data as { code?: unknown }).code;
const orderOf = (m: Message): Order => (m.data as { order: Order }).order;
const ofType = (c: Conn, type: string): Message[] => c.received.filter((m) => m.type === type);

// ===== Server lifecycle =====

interface Run {
  wss: WebSocketServer;
  orders: OrdersModule;
  sockets: WebSocket[];
}

let run: Run;
let seq = 0;

function startRun(options: OrdersOptions): void {
  const orders = setupOrders(options);
  run = { wss: startServer(PORT), orders, sockets: [] };
}

async function stopRun(): Promise<void> {
  for (const s of run.sockets) s.terminate();
  run.orders.stop();
  await new Promise<void>((resolve) => run.wss.close(() => resolve()));
  await sleep(50);
}

async function connect(): Promise<Conn> {
  const ws = new WebSocket(URL);
  const received: Message[] = [];
  ws.on("message", (raw) => received.push(JSON.parse(raw.toString()) as Message));
  await new Promise<void>((resolve, reject) => {
    ws.once("open", () => resolve());
    ws.once("error", reject);
  });
  run.sockets.push(ws);
  return { ws, received };
}

/** Sends a message with a fresh requestId and waits for the reply that carries it. */
async function request(c: Conn, type: string, data: unknown): Promise<Message> {
  const requestId = `q${++seq}`;
  c.ws.send(JSON.stringify({ type, requestId, data }));
  return waitFor(() => c.received.find((m) => m.requestId === requestId));
}

/** Connects and registers. Returns the connection and its `sync`. */
async function join(role: Role, deviceId: string, waiterId?: string): Promise<Conn & { sync: SyncPayload }> {
  const c = await connect();
  const reply = await request(c, "register", { role, deviceId, ...(waiterId ? { waiterId } : {}) });
  assert(reply.type === "sync", `register failed: ${JSON.stringify(reply)}`);
  return { ...c, sync: reply.data as SyncPayload };
}

let cidCounter = 0;
const nextCid = () => `cid-${++cidCounter}`;
const item = (dishId: string, quantity = 1) => ({ dishId, quantity });

function sendOrder(c: Conn, items: unknown[], extra: Record<string, unknown> = {}): Promise<Message> {
  return request(c, "order:new", { clientOrderId: nextCid(), table: 4, items, ...extra });
}

const stock = () => run.orders.service.getStock();
const resetStock = () => run.orders.service.setStock({ ...INITIAL_STOCK });

let failed = 0;
async function test(name: string, fn: () => Promise<void>): Promise<void> {
  try {
    await fn();
    log(`✅ ${name}`);
  } catch (e) {
    failed++;
    log(`❌ ${name}: ${e instanceof Error ? e.message : String(e)}`);
  }
}

// ===== Tests =====

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "gastroflow-smoke-"));
const mainDb = path.join(tmpDir, "main.db"); // never data/gastroflow.db

startRun({ dbPath: mainDb });

await test("1. Non-JSON text -> INVALID_MESSAGE", async () => {
  const c = await connect();
  c.ws.send("this is not json");
  const m = await waitFor(() => c.received[0]);
  assert(m.type === "error" && errorCode(m) === "INVALID_MESSAGE", `got ${JSON.stringify(m)}`);
});

await test("2. Message before register -> NOT_REGISTERED", async () => {
  const c = await connect();
  const m = await request(c, "order:new", {});
  assert(m.type === "error" && errorCode(m) === "NOT_REGISTERED", `got ${JSON.stringify(m)}`);
});

const tv1 = await join("tv", "tv-1");
const tv2 = await join("tv", "tv-2");
const phone1 = await join("phone", "phone-1", "waiter-1");
const phone2 = await join("phone", "phone-2", "waiter-2");
const phone3 = await join("phone", "phone-3", "waiter-3");
const watch1 = await join("watch", "watch-1", "waiter-1");
const watch2 = await join("watch", "watch-2", "waiter-2");

await test("3. register TV -> sync without menu, same requestId", async () => {
  const c = await connect();
  c.ws.send(JSON.stringify({ type: "register", requestId: "r-tv", data: { role: "tv", deviceId: "tv-x" } }));
  const m = await waitFor(() => c.received[0]);
  const data = m.data as SyncPayload;
  assert(m.type === "sync" && m.requestId === "r-tv", "bad sync");
  assert(Array.isArray(data.orders) && Array.isArray(data.tables), "orders/tables missing");
  assert(data.menu === undefined, "TV must not receive menu");
});

await test("4. register phone -> sync with menu", async () => {
  const menu = phone1.sync.menu;
  assert(Array.isArray(menu) && menu.length > 0, "menu missing");
});

await test("5. register watch without waiterId -> INVALID_MESSAGE", async () => {
  const c = await connect();
  const m = await request(c, "register", { role: "watch", deviceId: "watch-x" });
  assert(m.type === "error" && errorCode(m) === "INVALID_MESSAGE", `got ${JSON.stringify(m)}`);
});

await test("6. broadcast('tv') reaches both TVs and not the phone", async () => {
  const before = [tv1, tv2, phone1].map((c) => c.received.length);
  broadcast("tv", { type: "ping:tv", data: {} });
  await sleep(150);
  assert(tv1.received.length === (before[0] ?? 0) + 1, "TV 1 did not receive it");
  assert(tv2.received.length === (before[1] ?? 0) + 1, "TV 2 did not receive it");
  assert(phone1.received.length === before[2], "phone received it by mistake");
});

await test("7. sendToWaiter('waiter-1') reaches only that watch", async () => {
  const before = [watch1, watch2, phone1].map((c) => c.received.length);
  sendToWaiter("waiter-1", { type: "ping:waiter", data: {} });
  await sleep(150);
  assert(watch1.received.length === (before[0] ?? 0) + 1, "watch of waiter-1 did not receive it");
  assert(watch2.received.length === before[1], "watch of waiter-2 received it by mistake");
  assert(phone1.received.length === before[2], "phone received it by mistake");
});

await test("8. Closing a socket removes it from the map", async () => {
  const extra = await join("watch", "watch-tmp", "waiter-9");
  const before = getClientCount();
  extra.ws.close();
  await waitFor(() => (getClientCount() === before - 1 ? true : undefined));
});

// ----- Orders -----
resetStock();
let firstOrder: Order | undefined; // used by later tests

await test("9. Valid order -> ack to the phone and order:new to both TVs", async () => {
  const reply = await sendOrder(phone1, [item("tacos_pastor"), item("agua_horchata")]);
  assert(reply.type === "ack", `got ${JSON.stringify(reply)}`);
  const order = orderOf(reply);
  firstOrder = order;
  assert(order.id === "o-0001" && order.status === "pending", `bad order ${JSON.stringify(order)}`);
  assert(order.waiterId === "waiter-1", "waiterId must come from the registered client");
  assert(order.estimatedMinutes === 8, `estimatedMinutes ${order.estimatedMinutes}`);
  for (const tv of [tv1, tv2]) {
    const m = await waitFor(() => ofType(tv, "order:new").find((x) => orderOf(x).id === order.id));
    assert(orderOf(m).clientOrderId === order.clientOrderId, "wrong order on TV");
  }
});

await test("10. Same clientOrderId twice -> one order, inventory drops once", async () => {
  resetStock();
  const before = stock();
  const data = { clientOrderId: "dup-1", table: 2, items: [item("quesadilla")] };
  const a = await request(phone1, "order:new", data);
  const b = await request(phone1, "order:new", data);
  assert(a.type === "ack" && b.type === "ack", "both should be acks");
  assert(orderOf(a).id === orderOf(b).id, "must return the same order");
  assert(stock().tortilla === (before.tortilla ?? 0) - 1, "tortilla must drop once");
  assert(stock().cheese === (before.cheese ?? 0) - 1, "cheese must drop once");
  await sleep(100);
  const copies = ofType(tv1, "order:new").filter((m) => orderOf(m).clientOrderId === "dup-1");
  assert(copies.length === 1, `TV got ${copies.length} order:new`);
});

await test("11. Unknown dishId or quantity 0 -> INVALID_MESSAGE", async () => {
  const before = stock();
  for (const bad of [[item("nope")], [item("quesadilla", 0)], [item("quesadilla", 21)], []]) {
    const m = await sendOrder(phone1, bad);
    assert(m.type === "error" && errorCode(m) === "INVALID_MESSAGE", `got ${JSON.stringify(m)}`);
  }
  assert(same(stock(), before), "inventory must not change");
});

await test("12. Not enough inventory -> OUT_OF_STOCK, inventory unchanged", async () => {
  resetStock();
  const before = stock();
  const m = await sendOrder(phone1, [item("pozole_rojo", 3)]); // pork: 2
  assert(m.type === "error" && errorCode(m) === "OUT_OF_STOCK", `got ${JSON.stringify(m)}`);
  assert(String((m.data as { message: string }).message).includes("pork"), "message should name pork");
  assert(same(stock(), before), "inventory must not change");
});

await test("13. Concurrency: 3 phones x 10 orders, stock for 4 -> exactly 4 accepted", async () => {
  run.orders.service.setStock({ cheese: 4, tortilla: 100 });
  const replies = await Promise.all(
    [phone1, phone2, phone3].flatMap((phone) =>
      Array.from({ length: 10 }, () => sendOrder(phone, [item("quesadilla")])),
    ),
  );
  const accepted = replies.filter((m) => m.type === "ack");
  const rejected = replies.filter((m) => m.type === "error" && errorCode(m) === "OUT_OF_STOCK");
  assert(accepted.length === 4, `${accepted.length} accepted`);
  assert(rejected.length === 26, `${rejected.length} rejected`);
  assert(new Set(accepted.map((m) => orderOf(m).id)).size === 4, "ids must be unique");
  assert(Object.values(stock()).every((q) => q >= 0), "inventory went negative");
  assert(stock().cheese === 0, `cheese is ${stock().cheese}`);
});

await test("14. Pozole runs out -> phones get the COMPLETE inventory:depleted list", async () => {
  resetStock();
  await sleep(100);
  const from = phone2.received.length;
  const m = await sendOrder(phone1, [item("pozole_rojo", 2)]);
  assert(m.type === "ack", `got ${JSON.stringify(m)}`);
  for (const phone of [phone1, phone2, phone3]) {
    const msg = await waitFor(() =>
      ofType(phone, "inventory:depleted").find((x) => phone.received.indexOf(x) >= (phone === phone2 ? from : 0) &&
        same((x.data as { dishIds: string[] }).dishIds, ["pozole_rojo"])),
    );
    assert(msg !== undefined, "no depleted message");
  }
  const fresh = await join("phone", "phone-4", "waiter-1");
  const pozole = fresh.sync.menu?.find((d) => d.id === "pozole_rojo");
  assert(pozole?.available === false, "sync menu must show pozole as unavailable");
  assert(fresh.sync.menu?.find((d) => d.id === "quesadilla")?.available === true, "quesadilla should be available");
});

await test("15. Queue: a later `high` order goes before an earlier `normal` one", async () => {
  resetStock();
  const normal = orderOf(await sendOrder(phone1, [item("quesadilla")]));
  const high = orderOf(await sendOrder(phone1, [item("quesadilla")], { priority: "high" }));
  const tv = await join("tv", "tv-3");
  const ids = tv.sync.orders.map((o) => o.id);
  assert(ids.indexOf(high.id) !== -1 && ids.indexOf(high.id) < ids.indexOf(normal.id), "high must be first");
  const queue = tv.sync.orders.filter((o) => o.status === "pending" || o.status === "preparing");
  for (let i = 1; i < queue.length; i++) {
    const a = queue[i - 1], b = queue[i];
    if (!a || !b) continue;
    assert(!(a.priority === "normal" && b.priority === "high"), "a normal order precedes a high one");
    if (a.priority === b.priority) assert(a.createdAt <= b.createdAt, "same priority must be oldest first");
  }
});

await test("16. order:status from a phone -> FORBIDDEN", async () => {
  const m = await request(phone1, "order:status", { orderId: firstOrder?.id, status: "preparing" });
  assert(m.type === "error" && errorCode(m) === "FORBIDDEN", `got ${JSON.stringify(m)}`);
});

await test("17. pending -> delivered -> INVALID_TRANSITION (and unknown id -> NOT_FOUND)", async () => {
  const a = await request(tv1, "order:status", { orderId: firstOrder?.id, status: "delivered" });
  assert(a.type === "error" && errorCode(a) === "INVALID_TRANSITION", `got ${JSON.stringify(a)}`);
  const b = await request(tv1, "order:status", { orderId: "o-9999", status: "preparing" });
  assert(b.type === "error" && errorCode(b) === "NOT_FOUND", `got ${JSON.stringify(b)}`);
});

await test("18. preparing -> ready: watch of that waiter gets order:ready, the other does not", async () => {
  const id = firstOrder?.id;
  const p = await request(tv1, "order:status", { orderId: id, status: "preparing" });
  assert(p.type === "ack" && orderOf(p).startedAt !== null, "startedAt must be set");
  const r = await request(tv1, "order:status", { orderId: id, status: "ready" });
  assert(r.type === "ack" && orderOf(r).readyAt !== null, "readyAt must be set");
  const ready = await waitFor(() => ofType(watch1, "order:ready").find((m) => (m.data as { orderId: string }).orderId === id));
  assert((ready.data as { summary: string }).summary === "1× Tacos al pastor (orden de 4), 1× Agua de horchata (1 L)", `summary ${JSON.stringify(ready.data)}`);
  await sleep(100);
  assert(ofType(watch2, "order:ready").length === 0, "watch of waiter-2 received order:ready");
  for (const c of [phone2, tv2, watch2]) {
    await waitFor(() => ofType(c, "order:status").find((m) => orderOf(m).id === id && orderOf(m).status === "ready"));
  }
});

await test("19. Cancelling an order gives the inventory back", async () => {
  resetStock();
  const before = stock();
  const order = orderOf(await sendOrder(phone1, [item("enchiladas_verdes", 2)]));
  assert(stock().chicken === (before.chicken ?? 0) - 2, "chicken should have dropped");
  const m = await request(tv1, "order:status", { orderId: order.id, status: "cancelled" });
  assert(m.type === "ack", `got ${JSON.stringify(m)}`);
  assert(same(stock(), before), "inventory should be back to the start");
});

await test("20. delivery:confirmed: right watch -> delivered, other waiter -> FORBIDDEN", async () => {
  const id = firstOrder?.id;
  const wrong = await request(watch2, "delivery:confirmed", { orderId: id });
  assert(wrong.type === "error" && errorCode(wrong) === "FORBIDDEN", `got ${JSON.stringify(wrong)}`);
  const asPhone = await request(phone1, "delivery:confirmed", { orderId: id });
  assert(asPhone.type === "error" && errorCode(asPhone) === "FORBIDDEN", "phone must be FORBIDDEN");
  const ok = await request(watch1, "delivery:confirmed", { orderId: id });
  assert(ok.type === "ack" && orderOf(ok).status === "delivered" && orderOf(ok).deliveredAt !== null, `got ${JSON.stringify(ok)}`);
  await waitFor(() => ofType(tv1, "order:status").find((m) => orderOf(m).id === id && orderOf(m).status === "delivered"));
});

// ----- Persistence (restart with the same database) -----
await test("21. Restart with the same database -> TV sync has the active orders in order", async () => {
  const tvBefore = await join("tv", "tv-4");
  const before = tvBefore.sync.orders.map((o) => o.id);
  assert(before.length > 0, "there should be active orders");
  await stopRun();

  startRun({ dbPath: mainDb });
  const tvAfter = await join("tv", "tv-5");
  const after = tvAfter.sync.orders.map((o) => o.id);
  assert(same(before, after), `before ${before.join(",")} / after ${after.join(",")}`);

  const phone = await join("phone", "phone-9", "waiter-1");
  const created = orderOf(await sendOrder(phone, [item("quesadilla")]));
  const last = Math.max(...before.map((id) => Number(id.slice(2))));
  assert(Number(created.id.slice(2)) > last, `new id ${created.id} should continue after o-${last}`);
});
await stopRun();

// ----- Timers (own server, fast clock) -----
await test("22. With a high TIME_SCALE a preparing order produces ONE order:late", async () => {
  startRun({ dbPath: path.join(tmpDir, "late.db"), timeScale: 6000, lateCheckIntervalMs: 30 });
  const tv = await join("tv", "tv-late");
  const phone = await join("phone", "phone-late", "waiter-1");
  const late = orderOf(await sendOrder(phone, [item("agua_horchata")])); // 1 minute -> 10 ms
  const waiting = orderOf(await sendOrder(phone, [item("agua_horchata")])); // stays pending
  const p = await request(tv, "order:status", { orderId: late.id, status: "preparing" });
  assert(p.type === "ack", "could not start preparing");
  await waitFor(() => ofType(tv, "order:late")[0]);
  await sleep(300); // several more ticks
  const lates = ofType(tv, "order:late");
  assert(lates.length === 1, `${lates.length} order:late messages`);
  const data = lates[0]?.data as { orderId: string; minutesLate: number };
  assert(data.orderId === late.id && data.minutesLate >= 1, `bad data ${JSON.stringify(data)}`);
  assert(!lates.some((m) => (m.data as { orderId: string }).orderId === waiting.id), "pending order reported late");
  await stopRun();
});

fs.rmSync(tmpDir, { recursive: true, force: true });
log(failed === 0 ? "\nAll tests passed" : `\n${failed} test(s) failed`);
process.exit(failed === 0 ? 0 : 1);
