import type { Dish } from "@/types";

/**
 * The restaurant catalog. Prices are in cents. `available` is a default:
 * the real availability is computed from the stock (see orders/inventory.ts).
 */
export const MENU: readonly Dish[] = [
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

const BY_ID = new Map<string, Dish>(MENU.map((dish) => [dish.id, dish]));

/** The dish with that id, or undefined if it is not on the menu. */
export function findMenuDish(dishId: string): Dish | undefined {
  return BY_ID.get(dishId);
}
