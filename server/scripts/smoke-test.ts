import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { WebSocket, type WebSocketServer } from "ws";
import { inventory as INITIAL_STOCK } from "@/orders/model";
import { openDatabase, type Database } from "@/db";
import { setupOrders, type OrdersModule, type OrdersOptions } from "@/orders";
import { setupBilling, type BillingModule } from "@/billing";
import { broadcast, getClientCount, sendToWaiter, startServer } from "@/ws/server";
import type { AcceptedTask, Bill, Dish, Message, Order, Role, Table, TableRequest } from "@/types";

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
  tables: Table[];
  menu?: Dish[];
  serverTime: number;
  tableRequests?: TableRequest[];
  acceptedTasks?: AcceptedTask[];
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
const isError = (m: Message, code: string): boolean => m.type === "error" && errorCode(m) === code;
const orderOf = (m: Message): Order => (m.data as { order: Order }).order;
const ofType = (c: Conn, type: string): Message[] => c.received.filter((m) => m.type === type);

// ===== Server lifecycle =====

interface Run {
  db: Database;
  wss: WebSocketServer;
  orders: OrdersModule;
  billing: BillingModule;
  sockets: WebSocket[];
}

let run: Run;
let seq = 0;

/** Same wiring as src/index.ts: ONE connection, shared by orders and billing. */
function startRun(options: Omit<OrdersOptions, "db"> & { dbPath: string }): void {
  const { dbPath, ...ordersOptions } = options;
  const db = openDatabase(dbPath);
  const orders = setupOrders({ ...ordersOptions, db });
  const billing = setupBilling(orders.service, { db });
  run = { db, wss: startServer(PORT), orders, billing, sockets: [] };
}

async function stopRun(): Promise<void> {
  for (const s of run.sockets) s.terminate();
  run.orders.stop();
  run.billing.stop();
  await new Promise<void>((resolve) => run.wss.close(() => resolve()));
  run.db.close(); // the owner of the connection closes it, after everything else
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

/** The whole cycle of an order: kitchen (preparing, ready), then the watch (accept, deliver). */
async function serve(tv: Conn, watch: Conn, orderId: string): Promise<void> {
  for (const status of ["preparing", "ready"]) {
    const m = await request(tv, "order:status", { orderId, status });
    assert(m.type === "ack", `${orderId} -> ${status}: ${JSON.stringify(m)}`);
  }
  assert((await request(watch, "task:accepted", { kind: "order", id: orderId })).type === "ack", `accept ${orderId}`);
  const delivered = await request(watch, "delivery:confirmed", { orderId });
  assert(delivered.type === "ack", `deliver ${orderId}: ${JSON.stringify(delivered)}`);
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
  // Each waiter at its own table (a waiter cannot order for another waiter's table).
  const replies = await Promise.all(
    ([[phone1, 4], [phone2, 7], [phone3, 8]] as const).flatMap(([phone, table]) =>
      Array.from({ length: 10 }, () => sendOrder(phone, [item("quesadilla")], { table })),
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

await test("17. The TV cannot deliver (FORBIDDEN); pending -> delivered -> INVALID_TRANSITION; unknown id -> NOT_FOUND", async () => {
  const tv = await request(tv1, "order:status", { orderId: firstOrder?.id, status: "delivered" });
  assert(isError(tv, "FORBIDDEN"), `the kitchen must not deliver: ${JSON.stringify(tv)}`);
  const a = await request(watch1, "delivery:confirmed", { orderId: firstOrder?.id });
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

await test("20. delivery:confirmed: only after task:accepted; right watch -> delivered, other waiter -> FORBIDDEN", async () => {
  const id = firstOrder?.id;
  const early = await request(watch1, "delivery:confirmed", { orderId: id });
  assert(isError(early, "INVALID_TRANSITION"), `delivering without accepting: ${JSON.stringify(early)}`);
  assert((await request(watch1, "task:accepted", { kind: "order", id })).type === "ack", "accept");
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

// ----- Billing: tables, table requests, tasks and bills (same database, restarted) -----
const tableOf = (m: Message): Table => (m.data as { table: Table }).table;
const billOf = (m: Message): Bill => (m.data as { bill: Bill }).bill;
const taskOf = (m: Message): AcceptedTask => (m.data as { task: AcceptedTask }).task;
const tableEvents = (c: Conn, n: number): Table[] => ofType(c, "table:status").map(tableOf).filter((t) => t.number === n);
const tableNow = (n: number): Table | undefined => run.billing.service.getTables().find((t) => t.number === n);
const plentyOfStock = () =>
  run.orders.service.setStock({ tortilla: 200, pastor: 50, cheese: 50, horchata: 50, pineapple: 50, onion: 50, cilantro: 50 });
const noted = (dishId: string, quantity: number, notes: string) => ({ dishId, quantity, notes });

startRun({ dbPath: mainDb });
plentyOfStock();
const tvB = await join("tv", "tv-billing");
const phoneA = await join("phone", "phone-a", "waiter-1");
const phoneB = await join("phone", "phone-b", "waiter-2");
const watchA = await join("watch", "watch-a", "waiter-1");
const watchB = await join("watch", "watch-b", "waiter-2");

let table5Order: Order | undefined;
await test("23. Phone sync has the 8 tables; the first order occupies a free table", async () => {
  const tables = phoneA.sync.tables;
  assert(tables.length === 8, `${tables.length} tables`);
  assert(same(tables.map((t) => t.capacity), [2, 2, 4, 4, 4, 4, 6, 6]), "wrong capacities");
  assert(same(tables.find((t) => t.number === 5), { number: 5, capacity: 4, status: "free", waiterId: null }), "table 5 should be free");
  assert(watchA.sync.tables.length === 0 && tvB.sync.tables.length === 0, "only phones get tables in the sync");

  const first = await sendOrder(phoneA, [item("quesadilla")], { table: 5 });
  assert(first.type === "ack", "order failed");
  table5Order = orderOf(first);
  for (const phone of [phoneA, phoneB]) {
    const t = await waitFor(() => tableEvents(phone, 5)[0]);
    assert(t.status === "occupied" && t.waiterId === "waiter-1", `got ${JSON.stringify(t)}`);
  }
  // ANOTHER waiter cannot order for this table: only its waiter serves it.
  const stockBefore = run.orders.service.getStock();
  assert(isError(await sendOrder(phoneB, [item("quesadilla")], { table: 5 }), "FORBIDDEN"), "other waiter's order");
  // A table that does not exist: refused before touching the stock.
  assert(isError(await sendOrder(phoneA, [item("quesadilla")], { table: 99 }), "NOT_FOUND"), "table 99");
  assert(same(run.orders.service.getStock(), stockBefore), "refused orders must not use stock");
  await sleep(100);
  assert(tableEvents(phoneB, 5).length === 1, "an occupied table must not be announced again");
  assert(tableNow(5)?.waiterId === "waiter-1", "the table keeps its first waiter");
});

await test("24. table:request reaches ONLY the watch of the table's waiter; bill -> awaiting_bill", async () => {
  // Only the waiter of the table can send its requests.
  assert(isError(await request(phoneB, "table:request", { table: 5, kind: "waiter" }), "FORBIDDEN"), "other waiter's table");
  const reply = await request(phoneA, "table:request", { table: 5, kind: "cutlery", note: "2 forks" });
  assert(reply.type === "ack", `got ${JSON.stringify(reply)}`);
  const acked = (reply.data as { tableRequest: TableRequest }).tableRequest;
  assert(typeof acked.createdAt === "number", `createdAt missing: ${JSON.stringify(acked)}`);
  const expected: TableRequest = { tableRequestId: "tr-0001", table: 5, kind: "cutlery", note: "2 forks", createdAt: acked.createdAt };
  assert(same(acked, expected), `ack ${JSON.stringify(reply.data)}`);
  const got = await waitFor(() => ofType(watchA, "table:request")[0]);
  assert(same(got.data, expected) && got.requestId === undefined, `watch got ${JSON.stringify(got)}`);

  // Asking for the bill waits, like bill:create, until everything was delivered.
  const early = await request(phoneA, "table:request", { table: 5, kind: "bill" });
  assert(isError(early, "INVALID_TRANSITION"), `bill request before delivering: ${JSON.stringify(early)}`);
  if (table5Order) await serve(tvB, watchA, table5Order.id);
  const bill = await request(phoneA, "table:request", { table: 5, kind: "bill" }); // note is optional
  assert(bill.type === "ack", `got ${JSON.stringify(bill)}`);
  await waitFor(() => ofType(watchA, "table:request").find((m) => (m.data as TableRequest).tableRequestId === "tr-0002"));
  const t = await waitFor(() => tableEvents(phoneB, 5).find((x) => x.status === "awaiting_bill"));
  assert(t.waiterId === "waiter-1", "awaiting_bill keeps the waiter");

  await sleep(100);
  assert(ofType(watchB, "table:request").length === 0, "the watch of waiter-2 received a request");
  assert(ofType(phoneA, "table:request").length === 0, "a phone received a table:request");
  assert(isError(await request(phoneA, "table:request", { table: 1, kind: "waiter" }), "INVALID_TRANSITION"), "free table");
  assert(isError(await request(phoneA, "table:request", { table: 9, kind: "waiter" }), "NOT_FOUND"), "table 9");
  assert(isError(await request(phoneA, "table:request", { table: 5, kind: "pizza" }), "INVALID_MESSAGE"), "bad kind");
});

await test("25. task:accepted marks the task and notifies the phone of the same waiter", async () => {
  const wrong = await request(watchB, "task:accepted", { kind: "request", id: "tr-0001" });
  assert(isError(wrong, "FORBIDDEN"), `other waiter: ${JSON.stringify(wrong)}`);

  const ok = await request(watchA, "task:accepted", { kind: "request", id: "tr-0001" });
  assert(ok.type === "ack", `got ${JSON.stringify(ok)}`);
  const notice = taskOf(await waitFor(() => ofType(phoneA, "task:accepted").find((m) => taskOf(m).id === "tr-0001")));
  assert(notice.kind === "request" && notice.id === "tr-0001" && notice.table === 5 && notice.waiterId === "waiter-1",
    `phone got ${JSON.stringify(notice)}`);
  assert(typeof notice.acceptedAt === "number", "acceptedAt missing");

  const again = await request(watchA, "task:accepted", { kind: "request", id: "tr-0001" });
  assert(again.type === "ack" && same(taskOf(again), notice), "a resend returns the same task");
  assert(isError(await request(watchA, "task:accepted", { kind: "request", id: "tr-9999" }), "NOT_FOUND"), "unknown id");

  // kind "order": only a READY order of that waiter can be accepted.
  const order = orderOf(await sendOrder(phoneA, [item("quesadilla")], { table: 5 }));
  assert((await request(tvB, "order:status", { orderId: order.id, status: "preparing" })).type === "ack", "preparing");
  assert(isError(await request(watchA, "task:accepted", { kind: "order", id: order.id }), "INVALID_TRANSITION"), "not ready yet");
  assert((await request(tvB, "order:status", { orderId: order.id, status: "ready" })).type === "ack", "ready");
  assert(isError(await request(watchB, "task:accepted", { kind: "order", id: order.id }), "FORBIDDEN"), "other waiter's order");
  assert((await request(watchA, "task:accepted", { kind: "order", id: order.id })).type === "ack", "accept order");
  await waitFor(() => ofType(phoneA, "task:accepted").find((m) => taskOf(m).id === order.id));

  await sleep(100);
  // 3 = the order served in test 24 + tr-0001 + this order.
  assert(ofType(phoneA, "task:accepted").length === 3, `phoneA got ${ofType(phoneA, "task:accepted").length} notices`);
  assert(ofType(phoneB, "task:accepted").length === 0, "the phone of waiter-2 was notified");
});

let firstBill: Bill | undefined;

await test("26. bill:create groups by dish + notes, ignores cancelled, tip and split checked by hand", async () => {
  // Order A: 2x tacos (sin cebolla) + 1x horchata
  const a = orderOf(await sendOrder(phoneA, [noted("tacos_pastor", 2, "sin cebolla"), item("agua_horchata")], { table: 6 }));
  // Order B: 1x tacos (sin cebolla) + 1x tacos (no notes) + 1x horchata
  const b = orderOf(await sendOrder(phoneA, [noted("tacos_pastor", 1, "sin cebolla"), item("tacos_pastor"), item("agua_horchata")], { table: 6 }));
  // Order C: cancelled -> must NOT appear
  const cancelled = orderOf(await sendOrder(phoneA, [item("quesadilla")], { table: 6 }));
  assert((await request(tvB, "order:status", { orderId: cancelled.id, status: "cancelled" })).type === "ack", "cancel");

  // No bill while A and B are still in the kitchen.
  const early = await request(phoneA, "bill:create", { table: 6 });
  assert(isError(early, "INVALID_TRANSITION"), `bill before delivering: ${JSON.stringify(early)}`);
  assert(String((early.data as { message: string }).message).includes(a.id), "the error names what is missing");
  assert(tableNow(6)?.status === "occupied", "a refused bill must not touch the table");
  await serve(tvB, watchA, a.id);
  await serve(tvB, watchA, b.id);

  const reply = await request(phoneA, "bill:create", { table: 6, tipPercent: 15, splitBetween: 3 });
  assert(reply.type === "ack", `got ${JSON.stringify(reply)}`);
  const bill = billOf(reply);
  firstBill = bill;
  // By hand: tacos (sin cebolla) 2+1 = 3 x 9500 = 28500 · horchata 1+1 = 2 x 4000 = 8000 · tacos 1 x 9500 = 9500
  assert(same(bill.lines, [
    { description: "Tacos al pastor (orden de 4) (sin cebolla)", quantity: 3, unitPrice: 9500, amount: 28500 },
    { description: "Agua de horchata (1 L)", quantity: 2, unitPrice: 4000, amount: 8000 },
    { description: "Tacos al pastor (orden de 4)", quantity: 1, unitPrice: 9500, amount: 9500 },
  ]), `lines ${JSON.stringify(bill.lines)}`);
  assert(bill.subtotal === 46000, `subtotal ${bill.subtotal}`); // 28500 + 8000 + 9500
  assert(bill.tip === 6900, `tip ${bill.tip}`); // 46000 x 15 / 100
  assert(bill.total === 52900, `total ${bill.total}`); // 46000 + 6900
  assert(bill.perPerson === 17634, `perPerson ${bill.perPerson}`); // 52900 / 3 = 17633.33 -> UP -> 17634
  assert(bill.id === "b-0001" && bill.table === 6 && bill.paid === false && bill.method === null, `bill ${JSON.stringify(bill)}`);
  const t = await waitFor(() => tableEvents(phoneB, 6).find((x) => x.status === "awaiting_bill"));
  assert(t.waiterId === "waiter-1", "table 6 belongs to waiter-1");
});

await test("27. bill:create again recalculates the SAME bill; a stale bill cannot be paid", async () => {
  const again = billOf(await request(phoneA, "bill:create", { table: 6, tipPercent: 10, splitBetween: 2 }));
  assert(again.id === firstBill?.id && again.createdAt === firstBill.createdAt, `id ${again.id}`);
  assert(again.subtotal === 46000 && again.tip === 4600 && again.total === 50600 && again.perPerson === 25300,
    `recalc ${JSON.stringify(again)}`);

  // A dessert arrives after asking for the bill: the bill is outdated until bill:create again.
  const late = orderOf(await sendOrder(phoneA, [item("quesadilla")], { table: 6 }));
  const stale = await request(phoneA, "bill:paid", { billId: "b-0001", method: "cash" });
  assert(isError(stale, "INVALID_TRANSITION"), `stale bill: ${JSON.stringify(stale)}`);
  await serve(tvB, watchA, late.id);
  const stillStale = await request(phoneA, "bill:paid", { billId: "b-0001", method: "cash" });
  assert(isError(stillStale, "INVALID_TRANSITION"), "delivered, but the bill still lacks the dessert");

  const fresh = billOf(await request(phoneA, "bill:create", { table: 6, tipPercent: 10, splitBetween: 2 }));
  // 46000 + 4500 = 50500 · tip 5050 · total 55550 · per person 27775
  assert(fresh.id === "b-0001" && fresh.lines.length === 4, `fresh ${JSON.stringify(fresh)}`);
  assert(fresh.subtotal === 50500 && fresh.tip === 5050 && fresh.total === 55550 && fresh.perPerson === 27775,
    `fresh totals ${JSON.stringify(fresh)}`);
});

await test("28. bill:paid frees the table and closes its orders for the next customers", async () => {
  const before = tableEvents(phoneB, 6).length;
  const reply = await request(phoneA, "bill:paid", { billId: "b-0001", method: "card" });
  assert(reply.type === "ack", `got ${JSON.stringify(reply)}`);
  const paid = billOf(reply);
  assert(paid.paid && paid.method === "card" && typeof paid.paidAt === "number" && paid.total === 55550, `paid ${JSON.stringify(paid)}`);
  for (const phone of [phoneA, phoneB]) {
    const t = await waitFor(() => tableEvents(phone, 6).slice(phone === phoneB ? before : 0).find((x) => x.status === "free"));
    assert(t.waiterId === null, "a free table has no waiter");
  }
  assert(isError(await request(phoneA, "bill:create", { table: 6 }), "NOT_FOUND"), "paid orders must not be billed again");

  // New customers, new waiter: they start from zero and get a NEW bill (b-0002 -> b-0001 was not duplicated).
  const fresh = orderOf(await sendOrder(phoneB, [item("quesadilla")], { table: 6 }));
  await waitFor(() => tableEvents(phoneA, 6).find((x) => x.status === "occupied" && x.waiterId === "waiter-2"));
  await serve(tvB, watchB, fresh.id);
  assert(isError(await request(phoneA, "bill:create", { table: 6 }), "FORBIDDEN"), "only the table's waiter bills it");
  const next = billOf(await request(phoneB, "bill:create", { table: 6 }));
  assert(next.id === "b-0002" && next.lines.length === 1 && next.subtotal === 4500, `next ${JSON.stringify(next)}`);
  assert(next.tip === 0 && next.total === 4500 && next.perPerson === 4500, "defaults: tip 0, split 1");
});

await test("29. Paying a bill twice -> INVALID_TRANSITION; unknown bill -> NOT_FOUND; another waiter -> FORBIDDEN", async () => {
  const twice = await request(phoneA, "bill:paid", { billId: "b-0001", method: "cash" });
  assert(isError(twice, "INVALID_TRANSITION"), `got ${JSON.stringify(twice)}`);
  assert(isError(await request(phoneA, "bill:paid", { billId: "b-9999", method: "cash" }), "NOT_FOUND"), "unknown bill");
  assert(isError(await request(phoneA, "bill:paid", { billId: "b-0002", method: "cash" }), "FORBIDDEN"), "table 6 is waiter-2's");
  assert(tableNow(6)?.status === "awaiting_bill", "the failed payment must not touch the table");
});

await test("30. Wrong roles -> FORBIDDEN", async () => {
  const cases: Array<[Conn, string, unknown]> = [
    [watchA, "table:request", { table: 5, kind: "waiter" }],
    [tvB, "table:request", { table: 5, kind: "waiter" }],
    [phoneA, "task:accepted", { kind: "request", id: "tr-0001" }],
    [tvB, "task:accepted", { kind: "request", id: "tr-0001" }],
    [watchA, "bill:create", { table: 6 }],
    [tvB, "bill:create", { table: 6 }],
    [watchA, "bill:paid", { billId: "b-0002", method: "cash" }],
    [tvB, "bill:paid", { billId: "b-0002", method: "cash" }],
  ];
  for (const [conn, type, data] of cases) {
    const m = await request(conn, type, data);
    assert(isError(m, "FORBIDDEN"), `${type}: ${JSON.stringify(m)}`);
  }
  assert(tableNow(6)?.status === "awaiting_bill", "b-0002 must still be unpaid");
});

await test("31. Invalid bill data -> INVALID_MESSAGE; unknown table or no orders -> NOT_FOUND", async () => {
  for (const data of [
    { table: 6, tipPercent: 31 }, { table: 6, tipPercent: -1 }, { table: 6, tipPercent: 10.5 },
    { table: 6, splitBetween: 0 }, { table: 6, splitBetween: 11 }, { table: "6" },
  ]) {
    const m = await request(phoneA, "bill:create", data);
    assert(isError(m, "INVALID_MESSAGE"), `${JSON.stringify(data)}: ${JSON.stringify(m)}`);
  }
  assert(isError(await request(phoneA, "bill:paid", { billId: "b-0002", method: "bitcoin" }), "INVALID_MESSAGE"), "method");
  assert(isError(await request(phoneA, "bill:create", { table: 9 }), "NOT_FOUND"), "table 9");
  assert(isError(await request(phoneA, "bill:create", { table: 3 }), "NOT_FOUND"), "table without orders");
});

await test("32. Restart with the same database -> tables, bills, requests and tasks survive", async () => {
  const before = (await join("phone", "phone-before", "waiter-1")).sync.tables;
  await stopRun();

  startRun({ dbPath: mainDb });
  const phone = await join("phone", "phone-after", "waiter-1");
  const phone2 = await join("phone", "phone-after-2", "waiter-2"); // table 6 is served by waiter-2
  const watch2 = await join("watch", "watch-after-2", "waiter-2");
  const watch1 = await join("watch", "watch-after-1", "waiter-1");
  assert(same(phone.sync.tables, before), `before ${JSON.stringify(before)} / after ${JSON.stringify(phone.sync.tables)}`);
  assert(phone.sync.tables.find((t) => t.number === 6)?.status === "awaiting_bill", "table 6 should be awaiting_bill");

  assert(isError(await request(phone, "bill:paid", { billId: "b-0001", method: "cash" }), "INVALID_TRANSITION"), "b-0001 stays paid");
  const recalc = billOf(await request(phone2, "bill:create", { table: 6, tipPercent: 20, splitBetween: 1 }));
  assert(recalc.id === "b-0002" && recalc.total === 5400, `open bill ${JSON.stringify(recalc)}`); // 4500 + 900

  const req = await request(phone2, "table:request", { table: 6, kind: "waiter" });
  const id = (req.data as { tableRequest: TableRequest }).tableRequest.tableRequestId;
  assert(id === "tr-0003", `request id ${id} should continue after tr-0002`);
  await waitFor(() => ofType(watch2, "table:request")[0]); // table 6 is served by waiter-2

  const resend = await request(watch1, "task:accepted", { kind: "request", id: "tr-0001" });
  assert(resend.type === "ack", "accepted task must be found after restart");
  await sleep(100);
  assert(ofType(phone, "task:accepted").length === 0, "an already accepted task must not notify again");

  const pay = await request(phone2, "bill:paid", { billId: "b-0002", method: "cash" });
  assert(pay.type === "ack" && billOf(pay).paid, `pay ${JSON.stringify(pay)}`);
  await waitFor(() => tableEvents(phone, 6).find((t) => t.status === "free"));
});
await stopRun();

// ----- Watch: its sync rebuilds the task list; it hears about other watches and paid tables -----
startRun({ dbPath: path.join(tmpDir, "watch.db") });
plentyOfStock();
const tvW = await join("tv", "tv-w");
const phoneW = await join("phone", "phone-w", "waiter-1");
const watchW1 = await join("watch", "watch-w1", "waiter-1");
const watchW2 = await join("watch", "watch-w2", "waiter-1"); // a second watch of the SAME waiter
const watchOther = await join("watch", "watch-w3", "waiter-2");
let readyOrder: Order | undefined;
let firstW: Order | undefined;

await test("33. Every sync has serverTime; only the watch gets tableRequests and acceptedTasks", async () => {
  for (const c of [tvW, phoneW, watchW1]) {
    assert(typeof c.sync.serverTime === "number" && Math.abs(c.sync.serverTime - Date.now()) < 5000, `serverTime ${c.sync.serverTime}`);
  }
  assert(same(watchW1.sync.tableRequests, []) && same(watchW1.sync.acceptedTasks, []), "a new watch starts empty");
  assert(phoneW.sync.tableRequests === undefined && tvW.sync.acceptedTasks === undefined, "only the watch gets tasks");
});

await test("34. task:accepted reaches the OTHER watches of the waiter, not the sender; the sync keeps what is pending", async () => {
  firstW = orderOf(await sendOrder(phoneW, [item("quesadilla")], { table: 3 }));
  await waitFor(() => tableEvents(watchW1, 3).find((t) => t.status === "occupied"));
  await request(phoneW, "table:request", { table: 3, kind: "cutlery" }); // tr-0001
  await serve(tvW, watchW1, firstW.id); // the bill can only be asked for once everything was delivered
  assert((await request(phoneW, "table:request", { table: 3, kind: "bill" })).type === "ack", "tr-0002"); // tr-0002
  readyOrder = orderOf(await sendOrder(phoneW, [item("quesadilla")], { table: 3 }));
  await request(tvW, "order:status", { orderId: readyOrder.id, status: "preparing" });
  await request(tvW, "order:status", { orderId: readyOrder.id, status: "ready" });

  assert((await request(watchW1, "task:accepted", { kind: "order", id: readyOrder.id })).type === "ack", "accept order");
  assert((await request(watchW1, "task:accepted", { kind: "request", id: "tr-0001" })).type === "ack", "accept tr-0001");
  await waitFor(() => ofType(watchW2, "task:accepted").find((m) => taskOf(m).id === "tr-0001"));
  await sleep(100);
  // 3 = firstW + the ready order + tr-0001.
  assert(ofType(watchW2, "task:accepted").length === 3, `watch 2 got ${ofType(watchW2, "task:accepted").length}`);
  assert(ofType(watchW1, "task:accepted").length === 0, "the watch that accepted must not get its own notice");
  assert(ofType(watchOther, "task:accepted").length === 0, "another waiter's watch was notified");
  assert(ofType(phoneW, "task:accepted").length === 3, "the phone keeps getting the notice");
  await request(watchW2, "task:accepted", { kind: "request", id: "tr-0001" }); // resend from watch 2
  await sleep(100);
  assert(ofType(watchW1, "task:accepted").length === 0, "a resend must not notify again");

  const restarted = await join("watch", "watch-w1-again", "waiter-1");
  const pending = restarted.sync.tableRequests ?? [];
  assert(same(pending.map((r) => r.tableRequestId), ["tr-0002"]), `pending ${JSON.stringify(pending)}`);
  assert(pending[0]?.kind === "bill" && typeof pending[0]?.createdAt === "number", "the request comes complete");
  const accepted = restarted.sync.acceptedTasks ?? [];
  assert(same(accepted.map((t) => t.id), [readyOrder.id]) && accepted[0]?.kind === "order", `accepted ${JSON.stringify(accepted)}`);
  assert(same((await join("watch", "w2-sync", "waiter-2")).sync.tableRequests, []), "waiter-2 has no requests");

  assert((await request(watchW1, "delivery:confirmed", { orderId: readyOrder.id })).type === "ack", "deliver");
  assert(same((await join("watch", "after-delivery", "waiter-1")).sync.acceptedTasks, []), "a delivered order is no longer a task");
});

await test("35. table:status reaches the table's watch; paying closes its pending requests", async () => {
  const bill = billOf(await request(phoneW, "bill:create", { table: 3 }));
  assert((await request(phoneW, "bill:paid", { billId: bill.id, method: "cash" })).type === "ack", "pay");
  for (const watch of [watchW1, watchW2]) {
    const freed = await waitFor(() => tableEvents(watch, 3).find((t) => t.status === "free"));
    assert(freed.waiterId === null, "a free table has no waiter");
  }
  assert(tableEvents(watchOther, 3).length === 0, "another waiter's watch got table:status");
  assert(same((await join("watch", "after-pay", "waiter-1")).sync.tableRequests, []), "the paid table's request is closed");

  // New customers: a request made AFTER the payment is pending again.
  assert((await sendOrder(phoneW, [item("quesadilla")], { table: 3 })).type === "ack", "new order");
  await request(phoneW, "table:request", { table: 3, kind: "waiter" }); // tr-0003
  const fresh = (await join("watch", "after-new", "waiter-1")).sync.tableRequests ?? [];
  assert(same(fresh.map((r) => r.tableRequestId), ["tr-0003"]), `fresh ${JSON.stringify(fresh)}`);
});

await test("36. Cancelling every order frees the table and closes its requests; a closed request cannot be accepted", async () => {
  const order = orderOf(await sendOrder(phoneW, [item("quesadilla")], { table: 2 }));
  await waitFor(() => tableEvents(phoneW, 2).find((t) => t.status === "occupied"));
  const req = await request(phoneW, "table:request", { table: 2, kind: "waiter" });
  const id = (req.data as { tableRequest: TableRequest }).tableRequest.tableRequestId;

  assert((await request(tvW, "order:status", { orderId: order.id, status: "cancelled" })).type === "ack", "cancel");
  for (const c of [phoneW, watchW1]) {
    const freed = await waitFor(() => tableEvents(c, 2).find((t) => t.status === "free"));
    assert(freed.waiterId === null, "a free table has no waiter");
  }
  const pending = (await join("watch", "after-cancel", "waiter-1")).sync.tableRequests ?? [];
  assert(!pending.some((r) => r.tableRequestId === id), `the request of the emptied table is closed: ${JSON.stringify(pending)}`);
  assert(isError(await request(watchW1, "task:accepted", { kind: "request", id }), "INVALID_TRANSITION"), "closed request");
  assert(isError(await request(phoneW, "bill:create", { table: 2 }), "NOT_FOUND"), "nothing to bill");

  // The table is free again: anyone (here waiter-2) can seat new customers.
  const phoneOther = await join("phone", "phone-w-other", "waiter-2");
  assert((await sendOrder(phoneOther, [item("quesadilla")], { table: 2 })).type === "ack", "new customers");
  assert(tableNow(2)?.waiterId === "waiter-2", "the table changed waiter");
});
await stopRun();

// ----- Shared connection (src/db.ts) -----
await test("37. One shared connection: a nested transaction joins the outer one (commit and rollback together)", async () => {
  const db = openDatabase(path.join(tmpDir, "shared.db"));
  try {
    db.connection.exec("CREATE TABLE t (n INTEGER)");
    const count = (): unknown => db.connection.prepare("SELECT COUNT(*) AS n FROM t").get()?.n;
    const insert = (): void => { db.connection.prepare("INSERT INTO t (n) VALUES (1)").run(); };

    // A nested call (e.g. billing reacting inside an orders transaction) must NOT open a second BEGIN.
    db.transaction(() => { insert(); db.transaction(insert); });
    assert(count() === 2, `committed ${String(count())} rows, expected 2`);

    let threw = false;
    try {
      db.transaction(() => { insert(); db.transaction(insert); throw new Error("boom"); });
    } catch {
      threw = true;
    }
    assert(threw && count() === 2, `after rollback there are ${String(count())} rows, expected 2`);

    db.transaction(insert); // the connection is usable again after a rollback
    assert(count() === 3, "a new transaction must work after a rollback");
  } finally {
    db.close();
  }
});

fs.rmSync(tmpDir, { recursive: true, force: true });
log(failed === 0 ? "\nAll tests passed" : `\n${failed} test(s) failed`);
process.exit(failed === 0 ? 0 : 1);
