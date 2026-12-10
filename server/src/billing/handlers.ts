import { registerHandler, sendAck, sendError, sendToWaiter } from "@/ws/server";
import type { BillingService } from "@/billing/service";
import {
  parseBillCreate, parseBillPaid, parseTableRequest, parseTaskAccepted,
} from "@/billing/validation";

/**
 * One handler per event. Each one: 1) checks the role, 2) validates `data`,
 * 3) calls the service, 4) answers ack/error, 5) notifies whoever must know.
 */
export function registerBillingHandlers(service: BillingService): void {
  registerHandler("table:request", ({ ws, client, msg }) => {
    if (client.role !== "phone" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a phone can send table requests", msg.requestId);
      return;
    }
    const parsed = parseTableRequest(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.createTableRequest(client.waiterId, parsed.value);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { tableRequest: result.request });
    // Only the watch of the waiter who serves that table.
    sendToWaiter(result.waiterId, { type: "table:request", data: result.request });
  });

  registerHandler("task:accepted", ({ ws, client, msg }) => {
    if (client.role !== "watch" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a watch can accept tasks", msg.requestId);
      return;
    }
    const parsed = parseTaskAccepted(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.acceptTask(client.waiterId, parsed.value);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { task: result.task });
    // The phone(s) and the OTHER watches of the same waiter learn that the task is taken
    // (a second watch removes it from its list). Not repeated on a resend.
    if (!result.duplicate) {
      const notice = { type: "task:accepted", data: { task: result.task } };
      sendToWaiter(client.waiterId, notice, "phone");
      sendToWaiter(client.waiterId, notice, "watch", ws);
    }
  });

  registerHandler("bill:create", ({ ws, client, msg }) => {
    if (client.role !== "phone" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a phone can create bills", msg.requestId);
      return;
    }
    const parsed = parseBillCreate(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.createBill(client.waiterId, parsed.value);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { bill: result.bill });
  });

  registerHandler("bill:paid", ({ ws, client, msg }) => {
    if (client.role !== "phone" || client.waiterId === undefined) {
      sendError(ws, "FORBIDDEN", "Only a phone can register a payment", msg.requestId);
      return;
    }
    const parsed = parseBillPaid(msg.data);
    if (!parsed.ok) {
      sendError(ws, "INVALID_MESSAGE", parsed.message, msg.requestId);
      return;
    }
    const result = service.payBill(client.waiterId, parsed.value);
    if (!result.ok) {
      sendError(ws, result.code, result.message, msg.requestId);
      return;
    }
    sendAck(ws, msg.requestId, { bill: result.bill });
    // table:status (free) goes out through onTableChanged, see billing/index.ts.
  });
}
