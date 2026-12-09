import { MENU } from "@/orders/model";
import type { Dish } from "@/types";

export type Stock = Record<string, number>;

export interface Portion {
  dishId: string;
  quantity: number;
}

const DISHES = new Map<string, Dish>(MENU.map((dish) => [dish.id, dish]));

export function findDish(dishId: string): Dish | undefined {
  return DISHES.get(dishId);
}

/** Total ingredients needed for ALL the items (ingredients per portion x quantity). */
export function requiredIngredients(items: readonly Portion[]): Stock {
  const total: Stock = {};
  for (const item of items) {
    const dish = findDish(item.dishId);
    if (!dish) continue;
    for (const [ingredient, perPortion] of Object.entries(dish.ingredients)) {
      total[ingredient] = (total[ingredient] ?? 0) + perPortion * item.quantity;
    }
  }
  return total;
}

/** Ingredients that are not enough, e.g. ["pork (need 3, have 2)"]. Empty if all fine. */
export function findShortages(required: Stock, stock: Stock): string[] {
  const missing: string[] = [];
  for (const [ingredient, needed] of Object.entries(required)) {
    const have = stock[ingredient] ?? 0;
    if (have < needed) missing.push(`${ingredient} (need ${needed}, have ${have})`);
  }
  return missing;
}

/** A dish is available if there is enough for ONE portion. */
export function isDishAvailable(dish: Dish, stock: Stock): boolean {
  return Object.entries(dish.ingredients).every(
    ([ingredient, perPortion]) => (stock[ingredient] ?? 0) >= perPortion,
  );
}

/** Ids of the dishes that cannot be made, sorted so two lists can be compared. */
export function unavailableDishIds(stock: Stock): string[] {
  return MENU.filter((dish) => !isDishAvailable(dish, stock))
    .map((dish) => dish.id)
    .sort();
}

/** The menu with `available` computed from the real stock. */
export function menuWithAvailability(stock: Stock): Dish[] {
  return MENU.map((dish) => ({ ...dish, available: isDishAvailable(dish, stock) }));
}
