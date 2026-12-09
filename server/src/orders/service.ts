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
      for (const listener of createdListeners) {
        // A bug in a listener must not turn a saved order into an error for the phone.
        try {
          listener(result.order);
        } catch (error) {
          console.error("[orders] onOrderCreated listener threw:", error);
        }
      }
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
    return { ok: true, order: updated, duplicate: false };
  }

  function confirmDelivery(waiterId: string, orderId: string): OrderResult {
    const order = getOrder(orderId);
    if (!order) return fail("NOT_FOUND", `Order ${orderId} does not exist`);
    if (order.waiterId !== waiterId) return fail("FORBIDDEN", "This order belongs to another waiter");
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
    getSyncData,
    getStock: () => repo.getStock(),
    setStock(entries) {
      repo.setStock(entries);
      refreshAvailability();
    },
  };
}
