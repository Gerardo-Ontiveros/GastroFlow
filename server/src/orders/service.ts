import type { Client, ErrorCode, Order, OrderStatus } from "@/types";
import type { SyncData } from "@/ws/server";
import { canTransition } from "@/orders/model";
import {
  findDish, findShortages, menuWithAvailability, requiredIngredients, unavailableDishIds,
  type Stock,
} from "@/orders/inventory";
import { compareOrders, getQueue } from "@/orders/queue";
import type { Repository } from "@/orders/repository";
import type { NewOrderInput } from "@/orders/validation";

export type Failure = { ok: false; code: ErrorCode; message: string };
export type OrderResult = Failure | { ok: true; order: Order; duplicate: boolean };

export interface OrderEvents {
  /** Called with the COMPLETE list of unavailable dishes whenever that list changes. */
  onDepletedChanged(dishIds: string[]): void;
}

/** Called once for every NEW order (not for a repeated clientOrderId). */
export type OrderCreatedListener = (order: Order) => void;

/** Called after every change of status of an order, once it is saved. */
export type OrderChangedListener = (order: Order) => void;

/**
 * Rules that other modules impose on orders (billing knows the tables and the accepted tasks).
 * Each returns a Failure to refuse, or undefined to allow. They must be synchronous.
 */
export interface OrderRules {
  /** order:new, checked inside its transaction (after the duplicate check, before touching stock). */
  canCreate(waiterId: string, table: number): Failure | undefined;
  /** delivery:confirmed, checked after the owner check. */
  canDeliver(order: Order): Failure | undefined;
}

export interface OrderService {
  createOrder(waiterId: string, input: NewOrderInput): OrderResult;
  changeStatus(orderId: string, next: OrderStatus): OrderResult;
  /** `watch` confirms a delivery: only the waiter that owns the order may do it. */
  confirmDelivery(waiterId: string, orderId: string): OrderResult;
  getOrder(orderId: string): Order | undefined;
  getPreparingOrders(): Order[];
  /** Every order of a table (any status), oldest first. Used by billing. */
  getOrdersByTable(table: number): Order[];
  /** Subscribes to new orders. Used by billing to occupy tables. */
  onOrderCreated(listener: OrderCreatedListener): void;
  /** Subscribes to status changes. Used by billing to free a table whose orders were all cancelled. */
  onOrderChanged(listener: OrderChangedListener): void;
  /** Sets the rules of another module (billing). Without rules everything is allowed. */
  setRules(rules: OrderRules): void;
  getSyncData(client: Client): Partial<SyncData>;
  getStock(): Stock;
  /** Upserts stock levels (restock / tests) and re-announces availability if it changed. */
  setStock(entries: Stock): void;
}

const fail = (code: ErrorCode, message: string): Failure => ({ ok: false, code, message });

export function createOrderService(
  repo: Repository,
  events: OrderEvents,
  now: () => number = Date.now,
): OrderService {
  /** Active orders (pending / preparing / ready), loaded from SQLite at startup. */
  const active = new Map<string, Order>();
  for (const order of repo.loadActiveOrders()) active.set(order.id, order);

  const createdListeners: OrderCreatedListener[] = [];
  const changedListeners: OrderChangedListener[] = [];
  let rules: OrderRules | undefined;

  /** Runs listeners after the change is saved: a bug in one must not turn a saved change into an error. */
  function notify<T>(listeners: Array<(value: T) => void>, value: T, what: string): void {
    for (const listener of listeners) {
      try {
        listener(value);
      } catch (error) {
        console.error(`[orders] ${what} listener threw:`, error);
      }
    }
  }

  let lastUnavailable = unavailableDishIds(repo.getStock());

  /** Recomputes availability; notifies only if the set of unavailable dishes changed. */
  function refreshAvailability(): void {
    const current = unavailableDishIds(repo.getStock());
    if (current.join(",") === lastUnavailable.join(",")) return;
    lastUnavailable = current;
    events.onDepletedChanged(current);
  }

  function getOrder(orderId: string): Order | undefined {
    return active.get(orderId) ?? repo.findOrderById(orderId);
  }

  function track(order: Order): void {
    const isActive = order.status === "pending" || order.status === "preparing" || order.status === "ready";
    if (isActive) active.set(order.id, order);
    else active.delete(order.id);
  }

  function createOrder(waiterId: string, input: NewOrderInput): OrderResult {
    // NO `await` between the check and the write: see docs/bloque-2-pedidos.pdf.
    const result = repo.transaction((): OrderResult => {
      const existing = repo.findOrderByClientOrderId(input.clientOrderId);
      if (existing) return { ok: true, order: existing, duplicate: true };

      // The table must exist and be free or served by this waiter (billing decides).
      const refused = rules?.canCreate(waiterId, input.table);
      if (refused) return refused;

      const required = requiredIngredients(input.items);
      const missing = findShortages(required, repo.getStock());
      if (missing.length > 0) return fail("OUT_OF_STOCK", `Not enough: ${missing.join(", ")}`);

      const negated: Stock = {};
      for (const [ingredient, amount] of Object.entries(required)) negated[ingredient] = -amount;
      repo.addStock(negated);

      const order: Order = {
        id: repo.nextOrderId(),
        clientOrderId: input.clientOrderId,
        table: input.table,
        waiterId,
        items: input.items.map((item) => {
          const line = { dishId: item.dishId, name: findDish(item.dishId)?.name ?? item.dishId, quantity: item.quantity };
          return item.notes !== undefined ? { ...line, notes: item.notes } : line;
        }),
        priority: input.priority,
        status: "pending",
        createdAt: now(),
        startedAt: null,
        readyAt: null,
        deliveredAt: null,
        estimatedMinutes: Math.max(...input.items.map((item) => findDish(item.dishId)?.prepTimeMinutes ?? 0)),
      };
      repo.insertOrder(order);
      return { ok: true, order, duplicate: false };
    });

    if (result.ok && !result.duplicate) {
      track(result.order);
      refreshAvailability();
      notify(createdListeners, result.order, "onOrderCreated");
    }
    return result;
  }

  function changeStatus(orderId: string, next: OrderStatus): OrderResult {
    const order = getOrder(orderId);
    if (!order) return fail("NOT_FOUND", `Order ${orderId} does not exist`);
    if (!canTransition(order.status, next)) {
      return fail("INVALID_TRANSITION", `Cannot go from ${order.status} to ${next}`);
    }

    const at = now();
    const updated: Order = { ...order, status: next };
    if (next === "preparing") updated.startedAt = at;
    if (next === "ready") updated.readyAt = at;
    if (next === "delivered") updated.deliveredAt = at;

    repo.transaction(() => {
      repo.updateOrder(updated);
      if (next === "cancelled") repo.addStock(requiredIngredients(updated.items)); // give it back
    });
    track(updated);
    if (next === "cancelled") refreshAvailability();
    notify(changedListeners, updated, "onOrderChanged");
    return { ok: true, order: updated, duplicate: false };
  }

  function confirmDelivery(waiterId: string, orderId: string): OrderResult {
    const order = getOrder(orderId);
    if (!order) return fail("NOT_FOUND", `Order ${orderId} does not exist`);
    if (order.waiterId !== waiterId) return fail("FORBIDDEN", "This order belongs to another waiter");
    // A ready order is delivered only after its task was accepted (billing keeps the tasks).
    const refused = order.status === "ready" ? rules?.canDeliver(order) : undefined;
    if (refused) return refused;
    return changeStatus(orderId, "delivered");
  }

  function getSyncData(client: Client): Partial<SyncData> {
    const orders = [...active.values()];
    if (client.role === "tv") {
      const ready = orders.filter((o) => o.status === "ready").sort(compareOrders);
      return { orders: [...getQueue(orders), ...ready] };
    }
    const mine = orders
      .filter((o) => o.waiterId === client.waiterId)
      .sort((a, b) => a.createdAt - b.createdAt || (a.id < b.id ? -1 : 1));
    return client.role === "phone"
      ? { orders: mine, menu: menuWithAvailability(repo.getStock()) }
      : { orders: mine };
  }

  return {
    createOrder,
    changeStatus,
    confirmDelivery,
    getOrder,
    getPreparingOrders: () => [...active.values()].filter((o) => o.status === "preparing"),
    getOrdersByTable: (table) => repo.findOrdersByTable(table),
    onOrderCreated(listener) {
      createdListeners.push(listener);
    },
    onOrderChanged(listener) {
      changedListeners.push(listener);
    },
    setRules(value) {
      rules = value;
    },
    getSyncData,
    getStock: () => repo.getStock(),
    setStock(entries) {
      repo.setStock(entries);
      refreshAvailability();
    },
  };
}
