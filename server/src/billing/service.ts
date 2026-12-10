import type { AcceptedTask, Bill, Client, ErrorCode, Order, Table, TableRequest, TableStatus } from "@/types";
import type { OrderRules } from "@/orders/service";
import type { SyncData } from "@/ws/server";
import { findMenuDish } from "@/menu/catalog";
import { computeTotals, groupLines } from "@/billing/calc";
import { canTableTransition } from "@/billing/model";
import type { BillingRepository } from "@/billing/repository";
import type {
  BillCreateInput, BillPaidInput, TableRequestInput, TaskAcceptedInput,
} from "@/billing/validation";

export type Failure = { ok: false; code: ErrorCode; message: string };
const fail = (code: ErrorCode, message: string): Failure => ({ ok: false, code, message });

export type RequestResult = Failure | { ok: true; request: TableRequest; waiterId: string };
/** `duplicate`: the task had already been accepted (the phone is NOT notified again). */
export type AcceptResult = Failure | { ok: true; task: AcceptedTask; duplicate: boolean };
export type BillResult = Failure | { ok: true; bill: Bill };

/** What billing needs from orders/. OrderService fits it as is. */
export interface OrdersPort {
  getOrder(orderId: string): Order | undefined;
  getOrdersByTable(table: number): Order[];
}

export interface BillingEvents {
  /**
   * Called after every change of status (or waiter) of a table, once it is saved.
   * `previousWaiterId`: who served it before the change (a table that was just freed has none now).
   */
  onTableChanged(table: Table, previousWaiterId: string | null): void;
}

export interface BillingService {
  /** Listener for orders' onOrderCreated: a free table becomes occupied. */
  handleOrderCreated(order: Order): void;
  /** Listener for orders' onOrderChanged: a table whose orders were ALL cancelled becomes free. */
  handleOrderChanged(order: Order): void;
  /** What billing requires from orders: the table's waiter, and accepting before delivering. */
  orderRules: OrderRules;
  createTableRequest(waiterId: string, input: TableRequestInput): RequestResult;
  acceptTask(waiterId: string, input: TaskAcceptedInput): AcceptResult;
  createBill(waiterId: string, input: BillCreateInput): BillResult;
  payBill(waiterId: string, input: BillPaidInput): BillResult;
  getTables(): Table[];
  getSyncData(client: Client): Partial<SyncData>;
}

/** The request as devices see it (without the internal waiterId). */
const publicRequest = ({ tableRequestId, table, kind, note, createdAt }: TableRequest): TableRequest =>
  ({ tableRequestId, table, kind, note, createdAt });

/** Orders the kitchen or the waiter still has to finish. */
const isActive = (order: Order): boolean =>
  order.status === "pending" || order.status === "preparing" || order.status === "ready";

const sameIds = (a: readonly string[], b: readonly string[]): boolean =>
  a.length === b.length && [...a].sort().join(",") === [...b].sort().join(",");

export function createBillingService(
  repo: BillingRepository,
  orders: OrdersPort,
  events: BillingEvents,
  now: () => number = Date.now,
): BillingService {
  /**
   * Moves a table to `next` (inside the caller's transaction). Returns the updated table,
   * or undefined when nothing changed. Throws if the state machine forbids it: callers
   * check first, so a throw here is a bug and the transaction is rolled back.
   */
  function moveTable(table: Table, next: TableStatus, waiterId: string | null): Table | undefined {
    if (table.status === next) return undefined;
    if (!canTableTransition(table.status, next)) {
      throw new Error(`Table ${table.number}: ${table.status} -> ${next} is not allowed`);
    }
    const updated: Table = { ...table, status: next, waiterId: next === "free" ? null : waiterId };
    repo.updateTable(updated);
    if (next === "free") repo.insertRelease(table.number, now()); // closes its pending requests
    return updated;
  }

  /** Only the waiter who serves a table may act on it. A free table has no waiter yet. */
  function checkOwner(table: Table, waiterId: string): Failure | undefined {
    if (table.waiterId === null || table.waiterId === waiterId) return undefined;
    return fail("FORBIDDEN", `Table ${table.number} is served by ${table.waiterId}`);
  }

  /** The bill can only be asked for or paid once every order was delivered (or cancelled). */
  function checkAllDelivered(tableNumber: number): Failure | undefined {
    const pending = billableOrders(tableNumber).filter(isActive);
    if (pending.length === 0) return undefined;
    const ids = pending.map((order) => order.id).join(", ");
    return fail("INVALID_TRANSITION", `Table ${tableNumber} still has ${pending.length} order(s) to deliver: ${ids}`);
  }

  /** Orders that go into the bill: not cancelled and not covered by a PAID bill. */
  function billableOrders(table: number): Order[] {
    const closed = repo.findClosedOrderIds(table);
    return orders
      .getOrdersByTable(table)
      .filter((order) => order.status !== "cancelled" && !closed.has(order.id));
  }

  function handleOrderCreated(order: Order): void {
    const table = repo.findTable(order.table);
    // Tables 9+ do not exist; an already occupied table keeps its first waiter.
    if (!table || table.status !== "free") return;
    const changed = repo.transaction(() => moveTable(table, "occupied", order.waiterId));
    if (changed) events.onTableChanged(changed, table.waiterId);
  }

  function handleOrderChanged(order: Order): void {
    if (order.status !== "cancelled") return;
    const table = repo.findTable(order.table);
    if (!table || table.status === "free") return;
    // Nothing left to deliver or to charge: the customers left before eating. Free the table.
    if (billableOrders(order.table).length > 0) return;
    const changed = repo.transaction(() => moveTable(table, "free", null));
    if (changed) events.onTableChanged(changed, table.waiterId);
  }

  const orderRules: OrderRules = {
    canCreate(waiterId, tableNumber) {
      const table = repo.findTable(tableNumber);
      if (!table) return fail("NOT_FOUND", `Table ${tableNumber} does not exist`);
      return checkOwner(table, waiterId);
    },
    canDeliver(order) {
      if (repo.findAcceptedTask("order", order.id)) return undefined;
      return fail("INVALID_TRANSITION", `Order ${order.id} must be accepted (task:accepted) before it is delivered`);
    },
  };

  function createTableRequest(sender: string, input: TableRequestInput): RequestResult {
    const table = repo.findTable(input.table);
    if (!table) return fail("NOT_FOUND", `Table ${input.table} does not exist`);
    if (table.status === "free" || table.waiterId === null) {
      return fail("INVALID_TRANSITION", `Table ${input.table} is free: no waiter to notify`);
    }
    const notServed = checkOwner(table, sender) ?? (input.kind === "bill" ? checkAllDelivered(input.table) : undefined);
    if (notServed) return notServed;
    const waiterId = table.waiterId;

    const { request, changed } = repo.transaction(() => {
      const stored = {
        tableRequestId: repo.nextRequestId(),
        table: input.table,
        kind: input.kind,
        note: input.note,
        waiterId,
        createdAt: now(),
      };
      repo.insertRequest(stored);
      // Asking for the bill also moves the table (occupied -> awaiting_bill).
      const moved = input.kind === "bill" ? moveTable(table, "awaiting_bill", waiterId) : undefined;
      return { request: publicRequest(stored), changed: moved };
    });
    if (changed) events.onTableChanged(changed, table.waiterId);
    return { ok: true, request, waiterId };
  }

  function acceptTask(waiterId: string, input: TaskAcceptedInput): AcceptResult {
    let table: number;
    let owner: string;
    let order: Order | undefined;

    if (input.kind === "request") {
      const request = repo.findRequest(input.id);
      if (!request) return fail("NOT_FOUND", `Table request ${input.id} does not exist`);
      table = request.table;
      owner = request.waiterId;
    } else {
      order = orders.getOrder(input.id);
      if (!order) return fail("NOT_FOUND", `Order ${input.id} does not exist`);
      table = order.table;
      owner = order.waiterId;
    }
    if (owner !== waiterId) return fail("FORBIDDEN", "This task belongs to another waiter");

    // Accepting twice (the watch resent it) is not an error: same answer, no new notice.
    const existing = repo.findAcceptedTask(input.kind, input.id);
    if (existing) return { ok: true, task: existing, duplicate: true };

    const request = input.kind === "request" ? repo.findRequest(input.id) : undefined;
    if (request && repo.isRequestClosed(request)) {
      return fail("INVALID_TRANSITION", `Table request ${input.id} is closed: table ${table} was already freed`);
    }

    if (order && order.status !== "ready") {
      return fail("INVALID_TRANSITION", `Order ${order.id} is ${order.status}: only a ready order can be accepted`);
    }

    const task: AcceptedTask = { kind: input.kind, id: input.id, table, waiterId, acceptedAt: now() };
    repo.transaction(() => repo.insertAcceptedTask(task));
    return { ok: true, task, duplicate: false };
  }

  function createBill(waiterId: string, input: BillCreateInput): BillResult {
    const table = repo.findTable(input.table);
    if (!table) return fail("NOT_FOUND", `Table ${input.table} does not exist`);

    const covered = billableOrders(input.table);
    if (covered.length === 0) return fail("NOT_FOUND", `Table ${input.table} has no orders to bill`);
    if (table.status === "free") {
      return fail("INVALID_TRANSITION", `Table ${input.table} is free: it cannot ask for the bill`);
    }
    const refused = checkOwner(table, waiterId) ?? checkAllDelivered(input.table);
    if (refused) return refused;

    const lines = groupLines(covered, (dishId) => findMenuDish(dishId)?.price);
    const totals = computeTotals(lines, input.tipPercent, input.splitBetween);

    const { bill, changed } = repo.transaction(() => {
      // An open bill for this table is RECALCULATED (same id), never duplicated.
      const open = repo.findOpenBillByTable(input.table);
      const bill: Bill = {
        id: open?.id ?? repo.nextBillId(),
        table: input.table,
        lines,
        ...totals,
        tipPercent: input.tipPercent,
        splitBetween: input.splitBetween,
        paid: false,
        method: null,
        createdAt: open?.createdAt ?? now(),
        paidAt: null,
      };
      repo.saveBill(bill, covered.map((order) => order.id));
      return { bill, changed: moveTable(table, "awaiting_bill", table.waiterId) };
    });
    if (changed) events.onTableChanged(changed, table.waiterId);
    return { ok: true, bill };
  }

  function payBill(waiterId: string, input: BillPaidInput): BillResult {
    const bill = repo.findBill(input.billId);
    if (!bill) return fail("NOT_FOUND", `Bill ${input.billId} does not exist`);
    if (bill.paid) return fail("INVALID_TRANSITION", `Bill ${bill.id} is already paid`);
    const table = repo.findTable(bill.table);
    const refused = (table ? checkOwner(table, waiterId) : undefined) ?? checkAllDelivered(bill.table);
    if (refused) return refused;

    // If orders were added or cancelled after bill:create, the amount is no longer right.
    const current = billableOrders(bill.table).map((order) => order.id);
    if (!sameIds(current, repo.findBillOrderIds(bill.id))) {
      return fail("INVALID_TRANSITION", `Bill ${bill.id} is outdated: send bill:create again`);
    }

    const { paid, changed, previousWaiterId } = repo.transaction(() => {
      const paid: Bill = { ...bill, paid: true, method: input.method, paidAt: now() };
      repo.saveBill(paid, current); // its orders, and its pending table requests, are now closed
      const table = repo.findTable(bill.table);
      const changed = table && table.status !== "free" ? moveTable(table, "free", null) : undefined;
      return { paid, changed, previousWaiterId: table?.waiterId ?? null };
    });
    if (changed) events.onTableChanged(changed, previousWaiterId);
    return { ok: true, bill: paid };
  }

  return {
    handleOrderCreated,
    handleOrderChanged,
    orderRules,
    createTableRequest,
    acceptTask,
    createBill,
    payBill,
    getTables: () => repo.listTables(),
    getSyncData(client) {
      if (client.role === "phone") return { tables: repo.listTables() };
      if (client.role !== "watch" || client.waiterId === undefined) return {};
      // The watch rebuilds its list from these after a restart or a reconnection.
      const waiterId = client.waiterId;
      return {
        tableRequests: repo.listPendingRequests(waiterId).map(publicRequest),
        // An accepted order stays a task ("on the way") until it is delivered.
        acceptedTasks: repo
          .listAcceptedTasks(waiterId, "order")
          .filter((task) => orders.getOrder(task.id)?.status === "ready"),
      };
    },
  };
}
