import type { Order } from "@/types";
import { broadcast, broadcastAll, registerHandler, sendAck, sendError, sendToWaiter } from "@/ws/server";
import type { OrderService } from "@/orders/service";
import { parseDelivery, parseNewOrder, parseStatusChange } from "@/orders/validation";

function summaryOf(order: Order): string {
  return order.items.map((item) => `${item.quantity}× ${item.name}`).join(", ");
}

/** Tells everybody about a new status; waiters get `order:ready` when it is ready. */
function publishStatus(order: Order): void {
  broadcastAll({ type: "order:status", data: { order } });
  if (order.status === "ready") {
    sendToWaiter(order.waiterId, {
      type: "order:ready",
      data: { orderId: order.id, table: order.table, summary: summaryOf(order) },
    });
  }
}

export function registerOrderHandlers(service: OrderService): void {
  registerHandler("order:new", ({ ws, client, msg }) => {
    if (client.role !== "phone" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a phone can create orders", msg.requestId);
      return;
    }
    const parsed = parseNewOrder(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.createOrder(client.waiterId, parsed.value);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { order: result.order });
    // A repeated clientOrderId only gets its ack again: the kitchen already knows.
    if (!result.duplicate) broadcast("tv", { type: "order:new", data: { order: result.order } });
  });

  registerHandler("order:status", ({ ws, client, msg }) => {
    if (client.role !== "tv") {
      sendError(ws, "FORBIDDEN", "Only a tv can change the status of an order", msg.requestId);
      return;
    }
    const parsed = parseStatusChange(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    // The kitchen does not deliver: only the waiter's watch confirms it (delivery:confirmed).
    if (parsed.value.status === "delivered") {
      sendError(ws, "FORBIDDEN", "Only the waiter's watch confirms a delivery (delivery:confirmed)", msg.requestId);
      return;
    }
    const result = service.changeStatus(parsed.value.orderId, parsed.value.status);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { order: result.order });
    publishStatus(result.order);
  });

  registerHandler("delivery:confirmed", ({ ws, client, msg }) => {
    if (client.role !== "watch" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a watch can confirm a delivery", msg.requestId);
      return;
    }
    const parsed = parseDelivery(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.confirmDelivery(client.waiterId, parsed.value.orderId);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { order: result.order });
    publishStatus(result.order);
  });
}
