import type { Order } from "@/types";

/** high first, then oldest first. The id is the tie-breaker (ids grow with time). */
export function compareOrders(a: Order, b: Order): number {
  if (a.priority !== b.priority) return a.priority === "high" ? -1 : 1;
  if (a.createdAt !== b.createdAt) return a.createdAt - b.createdAt;
  return a.id < b.id ? -1 : a.id > b.id ? 1 : 0;
}

/** Kitchen queue: `pending` and `preparing` orders in the order they should be cooked. */
export function getQueue(orders: Iterable<Order>): Order[] {
  return [...orders]
    .filter((order) => order.status === "pending" || order.status === "preparing")
    .sort(compareOrders);
}
