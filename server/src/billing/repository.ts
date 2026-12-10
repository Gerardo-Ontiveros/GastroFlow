import type { StatementSync } from "node:sqlite";
import type { Database } from "@/db";
import type {
  AcceptedTask, Bill, BillLine, PaymentMethod, Table, TableRequest, TableRequestKind, TableStatus, TaskKind,
} from "@/types";
import { formatId, REQUEST_KINDS, TABLE_STATUSES } from "@/billing/model";

/**
 * The ONLY file of billing/ that contains SQL. Same rules as orders/repository.ts:
 * everything is synchronous, so a transaction can never be interrupted by another message.
 * It uses the connection SHARED with orders/ (src/db.ts), but only touches its own tables.
 */

const SCHEMA = `
CREATE TABLE IF NOT EXISTS dining_tables (
  number    INTEGER PRIMARY KEY,
  capacity  INTEGER NOT NULL CHECK (capacity IN (2, 4, 6)),
  status    TEXT NOT NULL CHECK (status IN ('free', 'occupied', 'awaiting_bill')),
  waiter_id TEXT,
  CHECK ((status = 'free') = (waiter_id IS NULL))
);
CREATE TABLE IF NOT EXISTS table_requests (
  seq          INTEGER PRIMARY KEY,
  id           TEXT NOT NULL UNIQUE,
  table_number INTEGER NOT NULL REFERENCES dining_tables(number),
  kind         TEXT NOT NULL,
  note         TEXT NOT NULL,
  waiter_id    TEXT NOT NULL,
  created_at   INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS accepted_tasks (
  kind         TEXT NOT NULL CHECK (kind IN ('order', 'request')),
  task_id      TEXT NOT NULL,
  table_number INTEGER NOT NULL,
  waiter_id    TEXT NOT NULL,
  accepted_at  INTEGER NOT NULL,
  PRIMARY KEY (kind, task_id)
);
CREATE TABLE IF NOT EXISTS bills (
  seq           INTEGER PRIMARY KEY,
  id            TEXT NOT NULL UNIQUE,
  table_number  INTEGER NOT NULL REFERENCES dining_tables(number),
  subtotal      INTEGER NOT NULL CHECK (subtotal >= 0),
  tip_percent   INTEGER NOT NULL CHECK (tip_percent BETWEEN 0 AND 30),
  tip           INTEGER NOT NULL CHECK (tip >= 0),
  total         INTEGER NOT NULL CHECK (total >= 0),
  split_between INTEGER NOT NULL CHECK (split_between BETWEEN 1 AND 10),
  per_person    INTEGER NOT NULL CHECK (per_person >= 0),
  paid          INTEGER NOT NULL DEFAULT 0 CHECK (paid IN (0, 1)),
  method        TEXT CHECK (method IN ('cash', 'card')),
  created_at    INTEGER NOT NULL,
  paid_at       INTEGER
);
-- At most ONE open (unpaid) bill per table, guaranteed by the database itself.
CREATE UNIQUE INDEX IF NOT EXISTS idx_bills_one_open_per_table ON bills(table_number) WHERE paid = 0;
CREATE TABLE IF NOT EXISTS bill_lines (
  bill_id     TEXT NOT NULL REFERENCES bills(id),
  position    INTEGER NOT NULL,
  description TEXT NOT NULL,
  quantity    INTEGER NOT NULL CHECK (quantity > 0),
  unit_price  INTEGER NOT NULL CHECK (unit_price >= 0),
  amount      INTEGER NOT NULL CHECK (amount >= 0),
  PRIMARY KEY (bill_id, position)
);
-- Every time a table becomes free (paid, or all its orders cancelled). Closes its pending requests.
CREATE TABLE IF NOT EXISTS table_releases (
  table_number INTEGER NOT NULL REFERENCES dining_tables(number),
  released_at  INTEGER NOT NULL
);
-- Which orders a bill covers. Once the bill is paid, these orders are "closed".
CREATE TABLE IF NOT EXISTS bill_orders (
  bill_id  TEXT NOT NULL REFERENCES bills(id),
  order_id TEXT NOT NULL,
  PRIMARY KEY (bill_id, order_id)
);
`;

// node:sqlite returns loose values; these check the type at runtime instead of casting.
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
function strOrNull(value: unknown, column: string): string | null {
  return value === null ? null : str(value, column);
}
function tableStatus(value: unknown): TableStatus {
  const status = str(value, "status");
  const found = TABLE_STATUSES.find((s) => s === status);
  if (!found) throw new Error(`Unknown table status ${status}`);
  return found;
}
function requestKind(value: unknown): TableRequestKind {
  const kind = str(value, "kind");
  const found = REQUEST_KINDS.find((k) => k === kind);
  if (!found) throw new Error(`Unknown request kind ${kind}`);
  return found;
}
function paymentMethod(value: unknown): PaymentMethod | null {
  if (value === null) return null;
  if (value === "cash" || value === "card") return value;
  throw new Error("Column method is not cash/card");
}

/** A table request as stored: what the watch receives plus who it went to. */
export interface StoredTableRequest extends TableRequest {
  waiterId: string;
}

export interface BillingRepository {
  /** Runs `fn` inside BEGIN/COMMIT (ROLLBACK if it throws). `fn` must be synchronous. See src/db.ts. */
  transaction<T>(fn: () => T): T;

  seedTablesIfEmpty(layout: ReadonlyArray<{ number: number; capacity: number }>): void;
  listTables(): Table[];
  findTable(number: number): Table | undefined;
  updateTable(table: Table): void;
  /** Records that the table became free at `at`: requests made before are closed. */
  insertRelease(table: number, at: number): void;

  /** Next consecutive id, e.g. "tr-0001". Call it in the same transaction as insertRequest. */
  nextRequestId(): string;
  insertRequest(request: StoredTableRequest): void;
  findRequest(id: string): StoredTableRequest | undefined;
  /**
   * Requests sent to this waiter that are still pending: nobody accepted them and the table
   * was not paid after they were made (paying closes them). Oldest first.
   */
  listPendingRequests(waiterId: string): StoredTableRequest[];
  /** True if the table was freed (paid or emptied) after the request was made. */
  isRequestClosed(request: StoredTableRequest): boolean;

  findAcceptedTask(kind: TaskKind, id: string): AcceptedTask | undefined;
  insertAcceptedTask(task: AcceptedTask): void;
  /** Tasks of one kind accepted by this waiter, oldest first. */
  listAcceptedTasks(waiterId: string, kind: TaskKind): AcceptedTask[];

  /** Next consecutive id, e.g. "b-0001". */
  nextBillId(): string;
  findBill(id: string): Bill | undefined;
  findOpenBillByTable(table: number): Bill | undefined;
  /** Inserts the bill, or replaces it (fields, lines and covered orders) if the id exists. */
  saveBill(bill: Bill, orderIds: readonly string[]): void;
  /** Ids of the orders a bill covers. */
  findBillOrderIds(billId: string): string[];
  /** Ids of the orders of a table that are already in a PAID bill (closed orders). */
  findClosedOrderIds(table: number): Set<string>;
}

/** Uses the shared connection; it does not open or close it. */
export function createBillingRepository(database: Database): BillingRepository {
  const db = database.connection;
  db.exec(SCHEMA);

  const countTables = db.prepare("SELECT COUNT(*) AS n FROM dining_tables");
  const insertTable = db.prepare(
    "INSERT INTO dining_tables (number, capacity, status, waiter_id) VALUES (?, ?, 'free', NULL)",
  );
  const selectTables = db.prepare("SELECT * FROM dining_tables ORDER BY number");
  const selectTable = db.prepare("SELECT * FROM dining_tables WHERE number = ?");
  const updateTableRow = db.prepare("UPDATE dining_tables SET status = ?, waiter_id = ? WHERE number = ?");

  const maxRequestSeq = db.prepare("SELECT COALESCE(MAX(seq), 0) AS n FROM table_requests");
  const insertRequestRow = db.prepare(
    "INSERT INTO table_requests (seq, id, table_number, kind, note, waiter_id, created_at) " +
      "VALUES (?, ?, ?, ?, ?, ?, ?)",
  );
  const selectRequest = db.prepare("SELECT * FROM table_requests WHERE id = ?");
  // A request is closed when its table was freed after it was made. Paid bills count too, for
  // databases from before table_releases existed.
  const CLOSED =
    "(EXISTS (SELECT 1 FROM table_releases t WHERE t.table_number = r.table_number AND t.released_at >= r.created_at) " +
    "OR EXISTS (SELECT 1 FROM bills b WHERE b.table_number = r.table_number AND b.paid = 1 AND b.paid_at >= r.created_at))";
  const selectPendingRequests = db.prepare(
    "SELECT r.* FROM table_requests r WHERE r.waiter_id = ? " +
      "AND NOT EXISTS (SELECT 1 FROM accepted_tasks a WHERE a.kind = 'request' AND a.task_id = r.id) " +
      `AND NOT ${CLOSED} ORDER BY r.seq`,
  );
  const selectRequestClosed = db.prepare(`SELECT ${CLOSED} AS closed FROM table_requests r WHERE r.id = ?`);
  const insertReleaseRow = db.prepare("INSERT INTO table_releases (table_number, released_at) VALUES (?, ?)");

  const selectAccepted = db.prepare("SELECT * FROM accepted_tasks WHERE kind = ? AND task_id = ?");
  const insertAcceptedRow = db.prepare(
    "INSERT INTO accepted_tasks (kind, task_id, table_number, waiter_id, accepted_at) VALUES (?, ?, ?, ?, ?)",
  );
  const selectAcceptedByWaiter = db.prepare(
    "SELECT * FROM accepted_tasks WHERE waiter_id = ? AND kind = ? ORDER BY accepted_at, task_id",
  );

  const maxBillSeq = db.prepare("SELECT COALESCE(MAX(seq), 0) AS n FROM bills");
  const selectBill = db.prepare("SELECT * FROM bills WHERE id = ?");
  const selectOpenBill = db.prepare("SELECT * FROM bills WHERE table_number = ? AND paid = 0");
  const insertBillRow = db.prepare(
    "INSERT INTO bills (seq, id, table_number, subtotal, tip_percent, tip, total, split_between, " +
      "per_person, paid, method, created_at, paid_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
  );
  const updateBillRow = db.prepare(
    "UPDATE bills SET subtotal = ?, tip_percent = ?, tip = ?, total = ?, split_between = ?, " +
      "per_person = ?, paid = ?, method = ?, paid_at = ? WHERE id = ?",
  );
  const selectLines = db.prepare(
    "SELECT description, quantity, unit_price, amount FROM bill_lines WHERE bill_id = ? ORDER BY position",
  );
  const deleteLines = db.prepare("DELETE FROM bill_lines WHERE bill_id = ?");
  const insertLine = db.prepare(
    "INSERT INTO bill_lines (bill_id, position, description, quantity, unit_price, amount) VALUES (?, ?, ?, ?, ?, ?)",
  );
  const selectBillOrders = db.prepare("SELECT order_id FROM bill_orders WHERE bill_id = ? ORDER BY order_id");
  const deleteBillOrders = db.prepare("DELETE FROM bill_orders WHERE bill_id = ?");
  const insertBillOrder = db.prepare("INSERT INTO bill_orders (bill_id, order_id) VALUES (?, ?)");
  const selectClosedOrders = db.prepare(
    "SELECT bo.order_id FROM bill_orders bo JOIN bills b ON b.id = bo.bill_id " +
      "WHERE b.paid = 1 AND b.table_number = ?",
  );

  function toTable(row: Record<string, unknown>): Table {
    return {
      number: num(row.number, "number"),
      capacity: num(row.capacity, "capacity"),
      status: tableStatus(row.status),
      waiterId: strOrNull(row.waiter_id, "waiter_id"),
    };
  }

  function toRequest(row: Record<string, unknown>): StoredTableRequest {
    return {
      tableRequestId: str(row.id, "id"),
      table: num(row.table_number, "table_number"),
      kind: requestKind(row.kind),
      note: str(row.note, "note"),
      waiterId: str(row.waiter_id, "waiter_id"),
      createdAt: num(row.created_at, "created_at"),
    };
  }

  function toAcceptedTask(kind: TaskKind, row: Record<string, unknown>): AcceptedTask {
    return {
      kind,
      id: str(row.task_id, "task_id"),
      table: num(row.table_number, "table_number"),
      waiterId: str(row.waiter_id, "waiter_id"),
      acceptedAt: num(row.accepted_at, "accepted_at"),
    };
  }

  function toBill(row: Record<string, unknown>): Bill {
    const id = str(row.id, "id");
    const lines: BillLine[] = selectLines.all(id).map((line) => ({
      description: str(line.description, "description"),
      quantity: num(line.quantity, "quantity"),
      unitPrice: num(line.unit_price, "unit_price"),
      amount: num(line.amount, "amount"),
    }));
    return {
      id,
      table: num(row.table_number, "table_number"),
      lines,
      subtotal: num(row.subtotal, "subtotal"),
      tip: num(row.tip, "tip"),
      total: num(row.total, "total"),
      perPerson: num(row.per_person, "per_person"),
      tipPercent: num(row.tip_percent, "tip_percent"),
      splitBetween: num(row.split_between, "split_between"),
      paid: num(row.paid, "paid") === 1,
      method: paymentMethod(row.method),
      createdAt: num(row.created_at, "created_at"),
      paidAt: numOrNull(row.paid_at, "paid_at"),
    };
  }

  function nextSeq(statement: StatementSync): number {
    return num(statement.get()?.n, "n") + 1;
  }

  return {
    transaction: (fn) => database.transaction(fn),

    seedTablesIfEmpty(layout) {
      if (num(countTables.get()?.n, "n") > 0) return;
      for (const table of layout) insertTable.run(table.number, table.capacity);
    },

    listTables() {
      return selectTables.all().map(toTable);
    },

    findTable(number) {
      const row = selectTable.get(number);
      return row ? toTable(row) : undefined;
    },

    updateTable(table) {
      updateTableRow.run(table.status, table.waiterId, table.number);
    },

    nextRequestId() {
      return formatId("tr", nextSeq(maxRequestSeq));
    },

    insertRequest(request) {
      const seq = Number(request.tableRequestId.slice("tr-".length));
      insertRequestRow.run(
        seq, request.tableRequestId, request.table, request.kind, request.note,
        request.waiterId, request.createdAt,
      );
    },

    findRequest(id) {
      const row = selectRequest.get(id);
      return row ? toRequest(row) : undefined;
    },

    listPendingRequests(waiterId) {
      return selectPendingRequests.all(waiterId).map(toRequest);
    },

    isRequestClosed(request) {
      return num(selectRequestClosed.get(request.tableRequestId)?.closed, "closed") === 1;
    },

    insertRelease(table, at) {
      insertReleaseRow.run(table, at);
    },

    findAcceptedTask(kind, id) {
      const row = selectAccepted.get(kind, id);
      return row ? toAcceptedTask(kind, row) : undefined;
    },

    listAcceptedTasks(waiterId, kind) {
      return selectAcceptedByWaiter.all(waiterId, kind).map((row) => toAcceptedTask(kind, row));
    },

    insertAcceptedTask(task) {
      insertAcceptedRow.run(task.kind, task.id, task.table, task.waiterId, task.acceptedAt);
    },

    nextBillId() {
      return formatId("b", nextSeq(maxBillSeq));
    },

    findBill(id) {
      const row = selectBill.get(id);
      return row ? toBill(row) : undefined;
    },

    findOpenBillByTable(table) {
      const row = selectOpenBill.get(table);
      return row ? toBill(row) : undefined;
    },

    saveBill(bill, orderIds) {
      const paid = bill.paid ? 1 : 0;
      if (selectBill.get(bill.id)) {
        updateBillRow.run(
          bill.subtotal, bill.tipPercent, bill.tip, bill.total, bill.splitBetween,
          bill.perPerson, paid, bill.method, bill.paidAt, bill.id,
        );
        deleteLines.run(bill.id);
        deleteBillOrders.run(bill.id);
      } else {
        insertBillRow.run(
          Number(bill.id.slice("b-".length)), bill.id, bill.table, bill.subtotal, bill.tipPercent,
          bill.tip, bill.total, bill.splitBetween, bill.perPerson, paid, bill.method,
          bill.createdAt, bill.paidAt,
        );
      }
      bill.lines.forEach((line, position) => {
        insertLine.run(bill.id, position, line.description, line.quantity, line.unitPrice, line.amount);
      });
      for (const orderId of orderIds) insertBillOrder.run(bill.id, orderId);
    },

    findBillOrderIds(billId) {
      return selectBillOrders.all(billId).map((row) => str(row.order_id, "order_id"));
    },

    findClosedOrderIds(table) {
      return new Set(selectClosedOrders.all(table).map((row) => str(row.order_id, "order_id")));
    },

  };
}
