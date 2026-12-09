import type { OrderStatus } from "@/types";

export const TRANSITIONS: Record<OrderStatus, OrderStatus[]> = {
  "pending": ["preparing", "cancelled"],
  "preparing": ["ready"],
  "ready": ["delivered"],
  "delivered": [],
  "cancelled": []
};

export function canTransition(current: OrderStatus, next: OrderStatus): boolean {
  return TRANSITIONS[current]?.includes(next) || false;
}

// The MENU moved to src/menu/catalog.ts.

export const inventory: Record<string, number> = {
  tortilla: 10,
  cheese: 6,
  cream: 8,

  pork: 2,
  pastor: 4,

  pineapple: 20,
  onion: 30,
  cilantro: 30,
  chicken: 15,
  green_salsa: 20,
  red_salsa: 20,
  totopos: 15,
  egg: 30,
  hominy: 15,
  lettuce: 25,
  radish: 25,
  tostada: 40,
  horchata: 20,
};