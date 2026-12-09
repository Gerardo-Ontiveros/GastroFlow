import type { PaymentMethod, TableRequestKind, TaskKind } from "@/types";
import { isIntInRange, isObject } from "@/util/guards";
import { MAX_NOTE_LENGTH, MAX_SPLIT, MAX_TIP_PERCENT, REQUEST_KINDS } from "@/billing/model";

export type Parsed<T> = { ok: true; value: T } | { ok: false; message: string };

const fail = (message: string): { ok: false; message: string } => ({ ok: false, message });

/** Only the SHAPE is checked here (integer > 0). Whether the table exists is the service's job (NOT_FOUND). */
function isTableNumber(value: unknown): value is number {
  return isIntInRange(value, 1, Number.MAX_SAFE_INTEGER);
}

export interface TableRequestInput {
  table: number;
  kind: TableRequestKind;
  note: string;
}

export function parseTableRequest(data: unknown): Parsed<TableRequestInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { table, kind, note } = data;
  if (!isTableNumber(table)) return fail("table must be an integer greater than 0");
  if (typeof kind !== "string" || !REQUEST_KINDS.includes(kind as TableRequestKind)) {
    return fail(`kind must be one of: ${REQUEST_KINDS.join(", ")}`);
  }
  if (note !== undefined && (typeof note !== "string" || note.length > MAX_NOTE_LENGTH)) {
    return fail(`note must be a string of up to ${MAX_NOTE_LENGTH} characters`);
  }
  return { ok: true, value: { table, kind: kind as TableRequestKind, note: note ?? "" } };
}

export interface TaskAcceptedInput {
  kind: TaskKind;
  id: string;
}

export function parseTaskAccepted(data: unknown): Parsed<TaskAcceptedInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { kind, id } = data;
  if (kind !== "order" && kind !== "request") return fail('kind must be "order" or "request"');
  if (typeof id !== "string" || id === "") return fail("id must be a non-empty string");
  return { ok: true, value: { kind, id } };
}

export interface BillCreateInput {
  table: number;
  tipPercent: number;
  splitBetween: number;
}

/** tipPercent defaults to 0 and splitBetween to 1 when they are missing. */
export function parseBillCreate(data: unknown): Parsed<BillCreateInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { table, tipPercent = 0, splitBetween = 1 } = data;
  if (!isTableNumber(table)) return fail("table must be an integer greater than 0");
  if (!isIntInRange(tipPercent, 0, MAX_TIP_PERCENT)) {
    return fail(`tipPercent must be an integer between 0 and ${MAX_TIP_PERCENT}`);
  }
  if (!isIntInRange(splitBetween, 1, MAX_SPLIT)) {
    return fail(`splitBetween must be an integer between 1 and ${MAX_SPLIT}`);
  }
  return { ok: true, value: { table, tipPercent, splitBetween } };
}

export interface BillPaidInput {
  billId: string;
  method: PaymentMethod;
}

export function parseBillPaid(data: unknown): Parsed<BillPaidInput> {
  if (!isObject(data)) return fail("data must be an object");
  const { billId, method } = data;
  if (typeof billId !== "string" || billId === "") return fail("billId must be a non-empty string");
  if (method !== "cash" && method !== "card") return fail('method must be "cash" or "card"');
  return { ok: true, value: { billId, method } };
}
