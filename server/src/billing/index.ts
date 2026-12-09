import { DB_PATH } from "@/config";
import { TABLE_LAYOUT } from "@/billing/model";
import { createBillingRepository } from "@/billing/repository";
import { createBillingService, type BillingService, type OrdersPort } from "@/billing/service";
import { registerBillingHandlers } from "@/billing/handlers";
import { addSyncContributor, broadcast } from "@/ws/server";
import type { Order } from "@/types";

export interface BillingOptions {
  dbPath?: string;
}

/** What billing needs from the orders module: read orders and hear about new ones. */
export interface OrdersSource extends OrdersPort {
  onOrderCreated(listener: (order: Order) => void): void;
}

export interface BillingModule {
  service: BillingService;
  /** Closes the database connection. */
  stop(): void;
}

/** Wires the whole billing block: database, service, handlers, sync and the order listener. */
export function setupBilling(orders: OrdersSource, options: BillingOptions = {}): BillingModule {
  const repo = createBillingRepository(options.dbPath ?? DB_PATH);
  repo.seedTablesIfEmpty(TABLE_LAYOUT);

  const service = createBillingService(repo, orders, {
    onTableChanged: (table) => broadcast("phone", { type: "table:status", data: { table } }),
  });

  registerBillingHandlers(service);
  addSyncContributor("billing", (client) => service.getSyncData(client));
  orders.onOrderCreated((order) => service.handleOrderCreated(order));

  return {
    service,
    stop() {
      repo.close();
    },
  };
}
