// ===== Orders =====
export type OrderStatus =
  | "pending"
  | "preparing"
  | "ready"
  | "delivered"
  | "cancelled";

export type Priority = "normal" | "high";

export interface OrderItem {
  dishId: string;
  name: string;
  quantity: number;
  notes?: string;
}

export interface Order {
  id: string;
  clientOrderId: string;
  table: number;
  waiterId: string;
  items: OrderItem[];
  priority: Priority;
  status: OrderStatus;
  createdAt: number;
  startedAt: number | null;
  readyAt: number | null;
  deliveredAt: number | null;
  estimatedMinutes: number;
}

// ===== Menu =====
export interface Dish {
  id: string;
  name: string;
  category: string;
  price: number; // cents
  photo: string;
  ingredients: Record<string, number>; // { bun: 1, beef: 1 }
  allergens: string[];
  prepTimeMinutes: number;
  available: boolean;
}

// ===== Tables =====
export type TableStatus = "free" | "occupied" | "awaiting_bill";

export interface Table {
  number: number;
  capacity: number;
  status: TableStatus;
  /** Waiter that serves the table; null while it is free. */
  waiterId: string | null;
}

export type TableRequestKind = "bill" | "waiter" | "cutlery" | "other";

export interface TableRequest {
  tableRequestId: string;
  table: number;
  kind: TableRequestKind;
  note: string;
  /** When the phone sent it (server clock). */
  createdAt: number;
}

// ===== Tasks =====
export type TaskKind = "order" | "request";

/** What phones and the OTHER watches of the waiter receive when a watch accepts a task (task:accepted). */
export interface AcceptedTask {
  kind: TaskKind;
  id: string;
  table: number;
  waiterId: string;
  acceptedAt: number;
}

// ===== Bills =====
export type PaymentMethod = "cash" | "card";

export interface BillLine {
  description: string;
  quantity: number;
  unitPrice: number; // cents
  amount: number; // cents
}

export interface Bill {
  id: string;
  table: number;
  lines: BillLine[];
  subtotal: number; // cents
  tip: number; // cents
  total: number; // cents
  perPerson: number; // cents, rounded UP to the cent
  tipPercent: number;
  splitBetween: number;
  paid: boolean;
  method: PaymentMethod | null;
  createdAt: number;
  paidAt: number | null;
}

// ===== Protocol =====
export type Role = "phone" | "watch" | "tv";

export interface Message<T = unknown> {
  type: string;
  requestId?: string;
  data: T;
}

export interface RegisterData {
  role: Role;
  deviceId: string;
  waiterId?: string;
}

// Error codes from PROTOCOL.md, section 2
export type ErrorCode =
  | "INVALID_MESSAGE"
  | "NOT_REGISTERED"
  | "OUT_OF_STOCK"
  | "INVALID_TRANSITION"
  | "NOT_FOUND"
  | "FORBIDDEN";

/** A registered device, as stored by the WebSocket server. */
export interface Client {
  role: Role;
  deviceId: string;
  waiterId?: string;
}
