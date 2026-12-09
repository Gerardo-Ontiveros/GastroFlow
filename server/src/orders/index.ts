import { LATE_CHECK_INTERVAL_MS, DB_PATH, readTimeScale } from "@/config";
import { inventory as INITIAL_STOCK } from "@/orders/model";
import { createRepository } from "@/orders/repository";
import { createOrderService, type OrderService } from "@/orders/service";
import { registerOrderHandlers } from "@/orders/handlers";
import { startLateWatcher } from "@/orders/timers";
import { addSyncContributor, broadcast } from "@/ws/server";

export interface OrdersOptions {
  dbPath?: string;
  timeScale?: number;
  lateCheckIntervalMs?: number;
}

export interface OrdersModule {
  service: OrderService;
  /** Stops the timer and closes the database. */
  stop(): void;
}

/** Wires the whole orders block: database, service, handlers, sync and timers. */
export function setupOrders(options: OrdersOptions = {}): OrdersModule {
  const repo = createRepository(options.dbPath ?? DB_PATH);
  repo.seedInventoryIfEmpty({ ...INITIAL_STOCK });

  const service = createOrderService(repo, {
    onDepletedChanged: (dishIds) => {
      broadcast("phone", { type: "inventory:depleted", data: { dishIds } });
    },
  });

  registerOrderHandlers(service);
  addSyncContributor("orders", (client) => service.getSyncData(client));

  const stopWatcher = startLateWatcher({
    getPreparing: () => service.getPreparingOrders(),
    onLate: (orderId, minutesLate) => {
      broadcast("tv", { type: "order:late", data: { orderId, minutesLate } });
    },
    timeScale: options.timeScale ?? readTimeScale(),
    intervalMs: options.lateCheckIntervalMs ?? LATE_CHECK_INTERVAL_MS,
  });

  return {
    service,
    stop() {
      stopWatcher();
      repo.close();
    },
  };
}
