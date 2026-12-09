import type { OrderStatus, Priority } from "@/types";
import { isIntInRange, isObject } from "@/util/guards";
import { findDish } from "@/orders/inventory";

export type Parsed<T> = { ok: true; value: T } | { ok: false; message: string };

const fail = (message: string): { ok: false; message: string } => ({ ok: false, message });

const STATUSES: readonly OrderStatus[] = ["pending", "preparing", "ready", "delivered", "cancelled"];
const MAX_NOTES_LENGTH = 200;

export interface NewOrderItem {
  dishId: string;
  quantity: number;
  notes?: string;
}

export interface NewOrderInput {
  clientOrderId: string;
  table: number;
  priority: Priority;
  items: NewOrderItem[];
}

function parseItem(raw: unknown, index: number): Parsed<NewOrderItem> {
  if (!isObject(raw)) return fail(`items[${index}] must be an object`);
  const { dishId, quantity, notes } = raw;

  if (typeof dishId !== "string" || !findDish(dishId)) {
    return fail(`items[${index}].dishId is not a dish of the menu`);
  }
  if (!isIntInRange(quantity, 1, 20)) {
    return fail(`items[${index}].quantity must be an integer between 1 and 20`);
  }
  const item: NewOrderItem = { dishId, quantity };
  if (notes !== undefined) {
    if (typeof notes !== "string" || notes.length > MAX_NOTES_LENGTH) {
      return fail(`items[${index}].notes must be a string of up to ${MAX_NOTES_LENGTH} characters`);
    }
    item.notes = notes;
  }
  return { ok: true, value: item };
}

export function parseNewOrder(data: unknown): Parsed<NewOrderInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { clientOrderId, table, items, priority } = data;

  if (typeof clientOrderId !== "string" || clientOrderId.trim() === "") {
    return fail("clientOrderId must be a non-empty string");
  }
  if (!isIntInRange(table, 1, Number.MAX_SAFE_INTEGER)) {
    return fail("table must be an integer greater than 0");
  }
  if (priority !== undefined && priority !== "normal" && priority !== "high") {
    return fail('priority must be "normal" or "high"');
  }
  if (!Array.isArray(items) || items.length === 0) {
    return fail("items must be a non-empty array");
  }

  const parsedItems: NewOrderItem[] = [];
  for (const [index, raw] of items.entries()) {
    const item = parseItem(raw, index);
    if (!item.ok) return item;
    parsedItems.push(item.value);
  }
  return {
    ok: true,
    value: { clientOrderId, table, priority: priority ?? "normal", items: parsedItems },
  };
}

export function parseStatusChange(data: unknown): Parsed<{ orderId: string; status: OrderStatus }> {
  if (!isObject(data)) return fail("data must be an object");
  const { orderId, status } = data;
  if (typeof orderId !== "string" || orderId === "") return fail("orderId must be a non-empty string");
  if (typeof status !== "string" || !STATUSES.includes(status as OrderStatus)) {
    return fail(`status must be one of: ${STATUSES.join(", ")}`);
  }
  return { ok: true, value: { orderId, status: status as OrderStatus } };
}

export function parseDelivery(data: unknown): Parsed<{ orderId: string }> {
  if (!isObject(data)) return fail("data must be an object");
  const { orderId } = data;
  if (typeof orderId !== "string" || orderId === "") return fail("orderId must be a non-empty string");
  return { ok: true, value: { orderId } };
}
