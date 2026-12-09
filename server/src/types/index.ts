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
