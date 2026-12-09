import type { BillLine, Order } from "@/types";

/**
 * PURE functions: no database, no sockets. Every amount is an integer number of cents.
 * See docs/bloque-b1-cuentas.pdf (bill calculation) for a worked example.
 */

/** Price in cents of one portion of a dish, or undefined if the dish no longer exists. */
export type PriceOf = (dishId: string) => number | undefined;

/**
 * Groups every item of the orders by dish + notes, keeping the order in which each
 * group first appears. "2x Tacos (no onion)" + "1x Tacos (no onion)" -> one line of 3.
 * Items with no notes and items with empty notes are the same group.
 */
export function groupLines(orders: readonly Order[], priceOf: PriceOf): BillLine[] {
  const groups = new Map<string, BillLine>();
  for (const order of orders) {
    for (const item of order.items) {
      const notes = item.notes?.trim() ?? "";
      const key = `${item.dishId}\u0000${notes}`; // \u0000 never appears in a dishId
      const line = groups.get(key);
      if (line) {
        line.quantity += item.quantity;
        line.amount = line.unitPrice * line.quantity;
        continue;
      }
      const unitPrice = priceOf(item.dishId) ?? 0;
      groups.set(key, {
        description: notes === "" ? item.name : `${item.name} (${notes})`,
        quantity: item.quantity,
        unitPrice,
        amount: unitPrice * item.quantity,
      });
    }
  }
  return [...groups.values()];
}

export interface Totals {
  subtotal: number;
  tip: number;
  total: number;
  perPerson: number;
}

/**
 * subtotal = sum of the lines
 * tip      = subtotal * tipPercent / 100, rounded to the nearest cent (half up)
 * total    = subtotal + tip
 * perPerson = total / splitBetween, rounded UP to the cent, so the sum never falls short
 */
export function computeTotals(lines: readonly BillLine[], tipPercent: number, splitBetween: number): Totals {
  const subtotal = lines.reduce((sum, line) => sum + line.amount, 0);
  const tip = Math.round((subtotal * tipPercent) / 100);
  const total = subtotal + tip;
  const perPerson = Math.ceil(total / splitBetween);
  return { subtotal, tip, total, perPerson };
}
