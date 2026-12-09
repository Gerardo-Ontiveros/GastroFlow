package com.gastroflow.phone

import com.gastroflow.phone.data.protocol.Dish
import com.gastroflow.phone.data.protocol.Order
import com.gastroflow.phone.data.protocol.OrderItem
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.Priority
import com.gastroflow.phone.data.protocol.Table
import com.gastroflow.phone.data.protocol.TableStatus

fun order(
    id: String,
    status: OrderStatus = OrderStatus.PENDING,
    table: Int = 4,
    waiterId: String = "waiter-1",
    createdAt: Long = 1_000,
) = Order(
    id = id,
    clientOrderId = "phone-1-$id",
    table = table,
    waiterId = waiterId,
    items = listOf(OrderItem("tacos_pastor", "Tacos al pastor (orden de 4)", 2, "sin cebolla")),
    priority = Priority.NORMAL,
    status = status,
    createdAt = createdAt,
    estimatedMinutes = 15,
)

fun table(number: Int, status: TableStatus = TableStatus.OCCUPIED, waiterId: String? = "waiter-1") =
    Table(number, capacity = 4, status = status, waiterId = if (status == TableStatus.FREE) null else waiterId)

/** The menu of `server/src/menu/catalog.ts` (only what the tests need). */
val TACOS = Dish(
    id = "tacos_pastor", name = "Tacos al pastor (orden de 4)", category = "tacos", price = 9500,
    photo = "tacos_pastor.jpg",
    ingredients = mapOf("tortilla" to 4, "pastor" to 1, "pineapple" to 1, "onion" to 1, "cilantro" to 1),
)
val POZOLE = Dish(
    id = "pozole_rojo", name = "Pozole rojo", category = "soups", price = 14500, photo = "pozole_rojo.jpg",
    ingredients = mapOf("hominy" to 1, "pork" to 1, "lettuce" to 1, "radish" to 1, "tostada" to 2),
)
val HORCHATA = Dish(
    id = "agua_horchata", name = "Agua de horchata (1 L)", category = "drinks", price = 4000,
    photo = "agua_horchata.jpg", ingredients = mapOf("horchata" to 1), allergens = listOf("dairy"),
)
val CHILAQUILES = Dish(
    id = "chilaquiles_rojos", name = "Chilaquiles rojos con huevo", category = "mains", price = 11000,
    ingredients = mapOf("totopos" to 1, "red_salsa" to 1, "egg" to 2, "cream" to 1, "cheese" to 1),
    allergens = listOf("dairy", "egg"),
)
val MENU = listOf(TACOS, POZOLE, HORCHATA, CHILAQUILES)
val MENU_BY_ID = MENU.associateBy { it.id }

/** The `Order` example of PROTOCOL.md, section 5. */
const val ORDER_JSON = """{
  "id": "o-0007",
  "clientOrderId": "phone-1-1733700000000-3",
  "table": 4,
  "waiterId": "waiter-1",
  "items": [
    { "dishId": "burger", "name": "Burger", "quantity": 2, "notes": "no onion" }
  ],
  "priority": "normal",
  "status": "pending",
  "createdAt": 1733700000000,
  "startedAt": null,
  "readyAt": null,
  "deliveredAt": null,
  "estimatedMinutes": 15
}"""

/** The `Dish` example of PROTOCOL.md, section 5. */
const val DISH_JSON = """{
  "id": "burger",
  "name": "Burger",
  "category": "mains",
  "price": 12000,
  "photo": "burger.jpg",
  "ingredients": { "bun": 1, "beef": 1, "cheese": 1, "lettuce": 1 },
  "allergens": ["gluten", "dairy"],
  "prepTimeMinutes": 15,
  "available": true
}"""

/** The `Bill` of the `bill:create` example of PROTOCOL.md, section 4. */
const val BILL_JSON = """{
  "id": "b-0003",
  "table": 4,
  "lines": [
    { "description": "Burger (no onion)", "quantity": 2, "unitPrice": 12000, "amount": 24000 },
    { "description": "Lemonade", "quantity": 1, "unitPrice": 4500, "amount": 4500 }
  ],
  "subtotal": 28500,
  "tip": 2850,
  "total": 31350,
  "perPerson": 15675,
  "tipPercent": 10,
  "splitBetween": 2,
  "paid": false,
  "method": null,
  "createdAt": 1733700600000,
  "paidAt": null
}"""
