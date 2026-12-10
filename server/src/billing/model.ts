import type { TableRequestKind, TableStatus } from "@/types";

/** The 8 fixed tables of the restaurant: number -> capacity. Seeded once into SQLite. */
export const TABLE_LAYOUT: ReadonlyArray<{ number: number; capacity: number }> = [
  { number: 1, capacity: 2 },
  { number: 2, capacity: 2 },
  { number: 3, capacity: 4 },
  { number: 4, capacity: 4 },
  { number: 5, capacity: 4 },
  { number: 6, capacity: 4 },
  { number: 7, capacity: 6 },
  { number: 8, capacity: 6 },
];

/**
 * free -> occupied -> awaiting_bill -> free. The ONLY source of truth for tables.
 * occupied/awaiting_bill -> free without a bill only when every order of the table was cancelled.
 */
export const TABLE_TRANSITIONS: Record<TableStatus, readonly TableStatus[]> = {
  free: ["occupied"],
  occupied: ["awaiting_bill", "free"],
  awaiting_bill: ["free"],
};

export function canTableTransition(current: TableStatus, next: TableStatus): boolean {
  return TABLE_TRANSITIONS[current].includes(next);
}

export const TABLE_STATUSES: readonly TableStatus[] = ["free", "occupied", "awaiting_bill"];
export const REQUEST_KINDS: readonly TableRequestKind[] = ["bill", "waiter", "cutlery", "other"];

export const MAX_TIP_PERCENT = 30;
export const MAX_SPLIT = 10;
export const MAX_NOTE_LENGTH = 200;

/** Formats a consecutive number as an id: ("b", 3) -> "b-0003". */
export function formatId(prefix: string, n: number): string {
  return `${prefix}-${String(n).padStart(4, "0")}`;
}
