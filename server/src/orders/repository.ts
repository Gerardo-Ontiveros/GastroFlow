import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import type { Order, OrderItem, OrderStatus, Priority } from "@/types";
import type { Stock } from "@/orders/inventory";

/**
 * The ONLY file that contains SQL. Everything here is synchronous on purpose:
 * see docs/bloque-2-pedidos.pdf (concurrency).
 */

const SCHEMA = `
CREATE TABLE IF NOT EXISTS inventory (
  ingredient TEXT PRIMARY KEY,
  quantity   INTEGER NOT NULL CHECK (quantity >= 0)
);
CREATE TABLE IF NOT EXISTS orders (
  seq              INTEGER PRIMARY KEY,
  id               TEXT NOT NULL UNIQUE,
  client_order_id  TEXT NOT NULL UNIQUE,
  table_number     INTEGER NOT NULL,
  waiter_id        TEXT NOT NULL,
  priority         TEXT NOT NULL,
  status           TEXT NOT NULL,
  created_at       INTEGER NOT NULL,
  started_at       INTEGER,
  ready_at         INTEGER,
  delivered_at     INTEGER,
  estimated_minutes INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS order_items (
  order_id TEXT NOT NULL REFERENCES orders(id),
  position INTEGER NOT NULL,
  dish_id  TEXT NOT NULL,
  name     TEXT NOT NULL,
  quantity INTEGER NOT NULL,
  notes    TEXT,
  PRIMARY KEY (order_id, position)
);
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status);
`;

// node:sqlite returns SQLOutputValue (string | number | bigint | null | ...). These
// helpers check the type at runtime instead of casting.
function str(value: unknown, column: string): string {
  if (typeof value !== "string") throw new Error(`Column ${column} is not a string`);
  return value;
}
function num(value: unknown, column: string): number {
  if (typeof value !== "number") throw new Error(`Column ${column} is not a number`);
  return value;
}
function numOrNull(value: unknown, column: string): number | null {
  return value === null ? null : num(value, column);
}

export interface Repository {
  /** Runs `fn` inside BEGIN/COMMIT (ROLLBACK if it throws). `fn` must be synchronous. */
  transaction<T>(fn: () => T): T;
  getStock(): Stock;
  /** Sets the quantity of each given ingredient (creates it if missing). */
  setStock(entries: Stock): void;
  /** Adds deltas to the stock (negative numbers consume). */
  addStock(deltas: Stock): void;
  seedInventoryIfEmpty(initial: Stock): void;
  /** Next consecutive id, e.g. "o-0001". Call it inside the same transaction as insertOrder. */
  nextOrderId(): string;
  insertOrder(order: Order): void;
  updateOrder(order: Order): void;
  findOrderById(id: string): Order | undefined;
  findOrderByClientOrderId(clientOrderId: string): Order | undefined;
  loadActiveOrders(): Order[];
  /** Every order of a table (any status), oldest first. */
  findOrdersByTable(table: number): Order[];
  close(): void;
}

export function createRepository(dbPath: string): Repository {
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const db = new DatabaseSync(dbPath);
  db.exec("PRAGMA foreign_keys = ON");
  db.exec(SCHEMA);

  const selectStock = db.prepare("SELECT ingredient, quantity FROM inventory");
  const upsertStock = db.prepare(
    "INSERT INTO inventory (ingredient, quantity) VALUES (?, ?) " +
      "ON CONFLICT(ingredient) DO UPDATE SET quantity = excluded.quantity",
  );
  // Plain UPDATE: an INSERT ... ON CONFLICT would run the CHECK on the proposed (negative)
  // row before resolving the conflict, and fail.
  const addToStock = db.prepare("UPDATE inventory SET quantity = quantity + ? WHERE ingredient = ?");
  const maxSeq = db.prepare("SELECT COALESCE(MAX(seq), 0) AS n FROM orders");
  const insertOrderRow = db.prepare(
    "INSERT INTO orders (seq, id, client_order_id, table_number, waiter_id, priority, status, " +
      "created_at, started_at, ready_at, delivered_at, estimated_minutes) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
  );
  const insertItemRow = db.prepare(
    "INSERT INTO order_items (order_id, position, dish_id, name, quantity, notes) VALUES (?, ?, ?, ?, ?, ?)",
  );
  const updateOrderRow = db.prepare(
    "UPDATE orders SET status = ?, started_at = ?, ready_at = ?, delivered_at = ? WHERE id = ?",
  );
  const selectById = db.prepare("SELECT * FROM orders WHERE id = ?");
  const selectByClientId = db.prepare("SELECT * FROM orders WHERE client_order_id = ?");
  const selectActive = db.prepare(
    "SELECT * FROM orders WHERE status IN ('pending', 'preparing', 'ready') ORDER BY seq",
  );
  const selectByTable = db.prepare("SELECT * FROM orders WHERE table_number = ? ORDER BY seq");
  const selectItems = db.prepare(
    "SELECT dish_id, name, quantity, notes FROM order_items WHERE order_id = ? ORDER BY position",
  );

  function toOrder(row: Record<string, unknown>): Order {
    const id = str(row.id, "id");
    const items: OrderItem[] = selectItems.all(id).map((item) => {
      const notes = item.notes;
      const result: OrderItem = {
        dishId: str(item.dish_id, "dish_id"),
        name: str(item.name, "name"),
        quantity: num(item.quantity, "quantity"),
      };
      if (typeof notes === "string") result.notes = notes;
      return result;
    });
    return {
      id,
      clientOrderId: str(row.client_order_id, "client_order_id"),
      table: num(row.table_number, "table_number"),
      waiterId: str(row.waiter_id, "waiter_id"),
      items,
      priority: str(row.priority, "priority") as Priority,
      status: str(row.status, "status") as OrderStatus,
      createdAt: num(row.created_at, "created_at"),
      startedAt: numOrNull(row.started_at, "started_at"),
      readyAt: numOrNull(row.ready_at, "ready_at"),
      deliveredAt: numOrNull(row.delivered_at, "delivered_at"),
      estimatedMinutes: num(row.estimated_minutes, "estimated_minutes"),
    };
  }

  function getStock(): Stock {
    const stock: Stock = {};
    for (const row of selectStock.all()) {
      stock[str(row.ingredient, "ingredient")] = num(row.quantity, "quantity");
    }
    return stock;
  }

  return {
    transaction<T>(fn: () => T): T {
      db.exec("BEGIN IMMEDIATE");
      try {
        const result = fn();
        if (result instanceof Promise) {
          throw new Error("transaction callback must be synchronous (no async/await)");
        }
        db.exec("COMMIT");
        return result;
      } catch (error) {
        db.exec("ROLLBACK");
        throw error;
      }
    },

    getStock,

    setStock(entries) {
      for (const [ingredient, quantity] of Object.entries(entries)) {
        upsertStock.run(ingredient, quantity);
      }
    },

    addStock(deltas) {
      for (const [ingredient, delta] of Object.entries(deltas)) {
        const { changes } = addToStock.run(delta, ingredient);
        if (changes === 0 && delta > 0) upsertStock.run(ingredient, delta);
      }
    },

    seedInventoryIfEmpty(initial) {
      if (Object.keys(getStock()).length === 0) this.setStock(initial);
    },

    nextOrderId() {
      const row = maxSeq.get();
      const next = num(row?.n, "n") + 1;
      return `o-${String(next).padStart(4, "0")}`;
    },

    insertOrder(order) {
      const seq = Number(order.id.slice(2));
      insertOrderRow.run(
        seq, order.id, order.clientOrderId, order.table, order.waiterId, order.priority,
        order.status, order.createdAt, order.startedAt, order.readyAt, order.deliveredAt,
        order.estimatedMinutes,
      );
      order.items.forEach((item, position) => {
        insertItemRow.run(order.id, position, item.dishId, item.name, item.quantity, item.notes ?? null);
      });
    },

    updateOrder(order) {
      updateOrderRow.run(order.status, order.startedAt, order.readyAt, order.deliveredAt, order.id);
    },

    findOrderById(id) {
      const row = selectById.get(id);
      return row ? toOrder(row) : undefined;
    },

    findOrderByClientOrderId(clientOrderId) {
      const row = selectByClientId.get(clientOrderId);
      return row ? toOrder(row) : undefined;
    },

    loadActiveOrders() {
      return selectActive.all().map(toOrder);
    },

    findOrdersByTable(table) {
      return selectByTable.all(table).map(toOrder);
    },

    close() {
      db.close();
    },
  };
}
