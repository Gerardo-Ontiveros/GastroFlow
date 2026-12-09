import type { Dish, OrderStatus } from "@/types";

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

export const MENU: Dish[] = [
  {
    id: "tacos_pastor",
    name: "Tacos al pastor (orden de 4)",
    category: "tacos",
    price: 9500,
    photo: "tacos_pastor.jpg",
    ingredients: { tortilla: 4, pastor: 1, pineapple: 1, onion: 1, cilantro: 1 },
    allergens: [],
    prepTimeMinutes: 8,
    available: true,
  },
  {
    id: "enchiladas_verdes",
    name: "Enchiladas verdes de pollo",
    category: "mains",
    price: 13500,
    photo: "enchiladas_verdes.jpg",
    ingredients: { tortilla: 3, chicken: 1, green_salsa: 1, cream: 1, cheese: 1 },
    allergens: ["dairy"],
    prepTimeMinutes: 15,
    available: true,
  },
  {
    id: "chilaquiles_rojos",
    name: "Chilaquiles rojos con huevo",
    category: "mains",
    price: 11000,
    photo: "chilaquiles_rojos.jpg",
    ingredients: { totopos: 1, red_salsa: 1, egg: 2, cream: 1, cheese: 1 },
    allergens: ["dairy", "egg"],
    prepTimeMinutes: 12,
    available: true,
  },
  {
    id: "pozole_rojo",
    name: "Pozole rojo",
    category: "soups",
    price: 14500,
    photo: "pozole_rojo.jpg",
    ingredients: { hominy: 1, pork: 1, lettuce: 1, radish: 1, tostada: 2 },
    allergens: [],
    prepTimeMinutes: 10,
    available: true,
  },
  {
    id: "quesadilla",
    name: "Quesadilla de queso",
    category: "snacks",
    price: 4500,
    photo: "quesadilla.jpg",
    ingredients: { tortilla: 1, cheese: 1 },
    allergens: ["dairy"],
    prepTimeMinutes: 5,
    available: true,
  },
  {
    id: "agua_horchata",
    name: "Agua de horchata (1 L)",
    category: "drinks",
    price: 4000,
    photo: "agua_horchata.jpg",
    ingredients: { horchata: 1 },
    allergens: ["dairy"],
    prepTimeMinutes: 1,
    available: true,
  },
];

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